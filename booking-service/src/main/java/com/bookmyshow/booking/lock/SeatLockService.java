package com.bookmyshow.booking.lock;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * Distributed seat locking using Redis.
 *
 * Algorithm:
 * 1. For each seat, attempt SETNX with TTL via Lua script (atomic)
 * 2. If ANY seat fails to lock → release all acquired locks (rollback)
 * 3. Lock key: "seat:lock:{showId}:{seatId}" → value: bookingId
 * 4. TTL = 10 minutes (configurable)
 *
 * Lua script ensures atomicity of check-and-set — critical to prevent
 * race conditions between concurrent booking requests.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SeatLockService {

    private final RedisTemplate<String, String> redisTemplate;

    @Value("${booking.seat-lock.ttl-minutes:10}")
    private long ttlMinutes;

    @Value("${booking.seat-lock.prefix:seat:lock:}")
    private String lockPrefix;

    /**
     * Lua script for atomic SETNX + EXPIRE
     * Returns 1 if lock acquired, 0 if seat already locked
     */
    private static final DefaultRedisScript<Long> LOCK_SCRIPT = new DefaultRedisScript<>(
        """
        if redis.call('EXISTS', KEYS[1]) == 0 then
            redis.call('SET', KEYS[1], ARGV[1], 'EX', ARGV[2])
            return 1
        else
            return 0
        end
        """,
        Long.class
    );

    /**
     * Lua script to release lock only if owned by this booking (prevent accidental release)
     */
    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>(
        """
        if redis.call('GET', KEYS[1]) == ARGV[1] then
            return redis.call('DEL', KEYS[1])
        else
            return 0
        end
        """,
        Long.class
    );

    /**
     * Attempts to lock all requested seats atomically (all-or-nothing).
     *
     * @param showId    The show identifier
     * @param seatIds   List of seats to lock
     * @param bookingId The booking that owns the lock
     * @return LockResult containing success status and any failed seats
     */
    public LockResult lockSeats(UUID showId, List<UUID> seatIds, UUID bookingId) {
        List<String> acquiredKeys = new ArrayList<>();
        List<UUID> failedSeats = new ArrayList<>();
        String bookingIdStr = bookingId.toString();
        long ttlSeconds = ttlMinutes * 60;

        for (UUID seatId : seatIds) {
            String lockKey = buildLockKey(showId, seatId);
            try {
                Long result = redisTemplate.execute(
                    LOCK_SCRIPT,
                    Collections.singletonList(lockKey),
                    bookingIdStr,
                    String.valueOf(ttlSeconds)
                );

                if (result != null && result == 1L) {
                    acquiredKeys.add(lockKey);
                    log.debug("Acquired lock: {} for booking: {}", lockKey, bookingId);
                } else {
                    log.warn("Seat already locked: {} showId: {}", seatId, showId);
                    failedSeats.add(seatId);
                }
            } catch (Exception e) {
                log.error("Redis error while locking seat: {} showId: {}", seatId, showId, e);
                failedSeats.add(seatId);
            }
        }

        // All-or-nothing: if any seat failed, release all acquired locks
        if (!failedSeats.isEmpty()) {
            log.warn("Partial lock failure for booking: {}. Rolling back {} acquired locks. Failed seats: {}",
                bookingId, acquiredKeys.size(), failedSeats);
            releaseByKeys(acquiredKeys, bookingIdStr);
            return LockResult.failure(failedSeats);
        }

        return LockResult.success(acquiredKeys, ttlMinutes);
    }

    /**
     * Releases all locks held by a booking.
     * Safe to call multiple times (idempotent).
     */
    public void releaseSeats(UUID showId, List<UUID> seatIds, UUID bookingId) {
        String bookingIdStr = bookingId.toString();
        List<String> keys = seatIds.stream()
            .map(seatId -> buildLockKey(showId, seatId))
            .toList();
        releaseByKeys(keys, bookingIdStr);
    }

    /**
     * Extends lock TTL (called when user is in payment flow but taking longer).
     */
    public boolean extendLock(UUID showId, UUID seatId, UUID bookingId, long additionalMinutes) {
        String lockKey = buildLockKey(showId, seatId);
        String currentOwner = redisTemplate.opsForValue().get(lockKey);

        if (bookingId.toString().equals(currentOwner)) {
            redisTemplate.expire(lockKey, additionalMinutes, TimeUnit.MINUTES);
            log.debug("Extended lock: {} by {} minutes", lockKey, additionalMinutes);
            return true;
        }
        return false;
    }

    /**
     * Check if specific seats are currently locked by this booking.
     */
    public boolean isLockedByBooking(UUID showId, List<UUID> seatIds, UUID bookingId) {
        return seatIds.stream().allMatch(seatId -> {
            String key = buildLockKey(showId, seatId);
            String owner = redisTemplate.opsForValue().get(key);
            return bookingId.toString().equals(owner);
        });
    }

    /**
     * Returns remaining TTL in seconds for a seat lock.
     */
    public long getLockTtl(UUID showId, UUID seatId) {
        String lockKey = buildLockKey(showId, seatId);
        Long ttl = redisTemplate.getExpire(lockKey, TimeUnit.SECONDS);
        return ttl != null ? ttl : -1;
    }

    private void releaseByKeys(List<String> keys, String bookingId) {
        for (String key : keys) {
            try {
                redisTemplate.execute(UNLOCK_SCRIPT, Collections.singletonList(key), bookingId);
                log.debug("Released lock: {}", key);
            } catch (Exception e) {
                log.error("Failed to release lock: {} — lock will expire via TTL", key, e);
                // TTL-based expiry is the safety net; do not propagate
            }
        }
    }

    private String buildLockKey(UUID showId, UUID seatId) {
        return lockPrefix + showId + ":" + seatId;
    }

    // ============ Result types ============

    public record LockResult(
        boolean success,
        List<String> acquiredKeys,
        List<UUID> failedSeatIds,
        long ttlMinutes
    ) {
        static LockResult success(List<String> keys, long ttl) {
            return new LockResult(true, keys, Collections.emptyList(), ttl);
        }
        static LockResult failure(List<UUID> failedSeats) {
            return new LockResult(false, Collections.emptyList(), failedSeats, 0);
        }
    }
}
