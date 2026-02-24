package com.bookmyshow.booking.service;

import com.bookmyshow.booking.dto.BookingDtos.*;
import com.bookmyshow.booking.exception.*;
import com.bookmyshow.booking.lock.SeatLockService;
import com.bookmyshow.booking.lock.SeatLockService.LockResult;
import com.bookmyshow.booking.model.*;
import com.bookmyshow.booking.repository.BookingRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Booking Service — orchestrates the booking saga.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class BookingService {

    private static final String TOPIC_BOOKING_CONFIRMED = "booking.confirmed";
    private static final BigDecimal CONVENIENCE_FEE_RATE = new BigDecimal("0.02"); // 2%
    private static final BigDecimal GST_RATE = new BigDecimal("0.18"); // 18%

    private final BookingRepository bookingRepository;
    private final SeatLockService seatLockService;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final MeterRegistry meterRegistry;

    private Counter bookingSuccessCounter;
    private Counter bookingFailureCounter;
    private Timer bookingLockTimer;

    @PostConstruct
    void initMetrics() {
        bookingSuccessCounter = Counter.builder("booking.success.total")
            .description("Total confirmed bookings")
            .register(meterRegistry);
        bookingFailureCounter = Counter.builder("booking.failure.total")
            .description("Total failed bookings")
            .register(meterRegistry);
        bookingLockTimer = Timer.builder("booking.seat.lock.duration")
            .description("Time to acquire seat locks")
            .register(meterRegistry);
    }

    /**
     * STEP 1: Lock seats and create pending booking.
     *
     * This method:
     * - Validates idempotency (returns existing response if key already used)
     * - Acquires Redis locks for all requested seats
     * - Creates DB booking record in SEATS_LOCKED state
     * - Returns lock expiry time for frontend countdown
     *
     * Transaction isolation: REPEATABLE_READ to prevent phantom reads
     * during seat availability validation.
     */
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public LockSeatsResponse lockSeats(LockSeatsRequest request) {
        log.info("Lock seats request: userId={} showId={} seats={} idempotencyKey={}",
            request.getUserId(), request.getShowId(),
            request.getSeats().size(), request.getIdempotencyKey());

        // Idempotency check: return existing booking if key already processed
        Optional<Booking> existing = bookingRepository
            .findByIdempotencyKey(request.getIdempotencyKey());

        if (existing.isPresent()) {
            Booking b = existing.get();
            log.info("Idempotent request: booking {} already exists for key {}",
                b.getId(), request.getIdempotencyKey());

            if (b.isTerminal()) {
                throw new BookingAlreadyCompletedException(
                    "Booking already in terminal state: " + b.getStatus(), b.getId());
            }
            return buildLockResponse(b);
        }

        List<UUID> seatIds = request.getSeats().stream()
            .map(SeatRequest::getSeatId)
            .toList();

        // Acquire distributed locks (all-or-nothing)
        LockResult lockResult = bookingLockTimer.record(() ->
            seatLockService.lockSeats(request.getShowId(), seatIds, UUID.randomUUID())
        );

        if (!lockResult.success()) {
            bookingFailureCounter.increment();
            log.warn("Seat lock failed for showId={} failedSeats={}",
                request.getShowId(), lockResult.failedSeatIds());
            throw new SeatsUnavailableException(
                "Seats already booked or locked", lockResult.failedSeatIds());
        }

        UUID bookingId = UUID.randomUUID();

        // Re-acquire lock with proper booking ID ownership
        seatLockService.releaseSeats(request.getShowId(), seatIds, UUID.randomUUID());
        LockResult finalLock = seatLockService.lockSeats(request.getShowId(), seatIds, bookingId);

        if (!finalLock.success()) {
            throw new SeatsUnavailableException("Lock race condition — please retry", finalLock.failedSeatIds());
        }

        // Calculate amounts
        BigDecimal subtotal = request.getSeats().stream()
            .map(SeatRequest::getPrice)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal convenienceFee = subtotal.multiply(CONVENIENCE_FEE_RATE)
            .setScale(2, java.math.RoundingMode.HALF_UP);

        BigDecimal totalAmount = subtotal.add(convenienceFee);

        Instant lockExpiresAt = Instant.now().plus(10, ChronoUnit.MINUTES);

        // Build booking aggregate
        Booking booking = Booking.builder()
            .id(bookingId)
            .userId(request.getUserId())
            .showId(request.getShowId())
            .theatreId(request.getTheatreId())
            .idempotencyKey(request.getIdempotencyKey())
            .status(BookingStatus.SEATS_LOCKED)
            .totalAmount(totalAmount)
            .convenienceFee(convenienceFee)
            .currency("INR")
            .cityCode(request.getCityCode())
            .lockExpiresAt(lockExpiresAt)
            .build();

        // Add seats to aggregate
        for (SeatRequest seatReq : request.getSeats()) {
            BigDecimal gst = seatReq.getPrice().multiply(GST_RATE)
                .setScale(2, java.math.RoundingMode.HALF_UP);

            BookingSeat seat = BookingSeat.builder()
                .showId(request.getShowId())
                .seatId(seatReq.getSeatId())
                .seatNumber(seatReq.getSeatNumber())
                .category(seatReq.getCategory())
                .price(seatReq.getPrice())
                .gstAmount(gst)
                .build();

            booking.addSeat(seat);
        }

        // Persist — DB unique constraint on (show_id, seat_id) is the final safety net
        try {
            Booking saved = bookingRepository.save(booking);
            log.info("Booking created: id={} status={} totalAmount={}",
                saved.getId(), saved.getStatus(), saved.getTotalAmount());

            return buildLockResponse(saved);

        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            // Race condition: another transaction committed first
            seatLockService.releaseSeats(request.getShowId(), seatIds, bookingId);
            bookingFailureCounter.increment();
            log.error("DB constraint violation — seats already booked: showId={}", request.getShowId());
            throw new SeatsUnavailableException("Seats already booked (concurrent request)", seatIds);
        }
    }

    /**
     * STEP 2: Confirm booking after successful payment.
     *
     * This method is called by the Payment Service webhook callback.
     * Uses SERIALIZABLE isolation to prevent concurrent confirmation of the same booking.
     */
    @Transactional(isolation = Isolation.SERIALIZABLE)
    public BookingResponse confirmBooking(ConfirmBookingRequest request) {
        log.info("Confirming booking: bookingId={} paymentRef={}",
            request.getBookingId(), request.getPaymentReference());

        Booking booking = bookingRepository.findById(request.getBookingId())
            .orElseThrow(() -> new BookingNotFoundException(request.getBookingId()));

        // Ownership validation
        if (!booking.getUserId().equals(request.getUserId())) {
            throw new BookingAccessDeniedException(request.getBookingId(), request.getUserId());
        }

        // State validation
        if (booking.getStatus() != BookingStatus.SEATS_LOCKED &&
            booking.getStatus() != BookingStatus.PAYMENT_PENDING) {
            throw new InvalidBookingStateException(
                "Cannot confirm booking in state: " + booking.getStatus(), booking.getId());
        }

        // Lock expiry check
        if (!booking.isLockValid()) {
            booking.setStatus(BookingStatus.LOCK_EXPIRED);
            bookingRepository.save(booking);
            bookingFailureCounter.increment();
            throw new LockExpiredException("Seat lock expired. Please restart booking.", request.getBookingId());
        }

        // Transition to confirmed
        booking.setStatus(BookingStatus.CONFIRMED);
        booking.setPaymentReference(request.getPaymentReference());
        booking.setConfirmedAt(Instant.now());
        Booking confirmed = bookingRepository.save(booking);

        // Publish event (transactional outbox pattern would be ideal here)
        publishBookingConfirmedEvent(confirmed, request.getPaymentGateway());

        bookingSuccessCounter.increment();
        log.info("Booking confirmed: id={} paymentRef={}", confirmed.getId(), confirmed.getPaymentReference());

        return buildBookingResponse(confirmed);
    }


    /**
     * Retrieve booking by ID (with ownership validation).
     */
    @Transactional(readOnly = true)
    public BookingResponse getBooking(UUID bookingId, UUID userId) {
        Booking booking = bookingRepository.findByIdWithSeats(bookingId)
            .orElseThrow(() -> new BookingNotFoundException(bookingId));

        if (!booking.getUserId().equals(userId)) {
            throw new BookingAccessDeniedException(bookingId, userId);
        }

        return buildBookingResponse(booking);
    }

    /**
     * Scheduled job: expire stale locked bookings.
     * Runs every minute. Releases Redis locks for expired bookings.
     */
    @Scheduled(fixedDelay = 60_000)
    @Transactional
    public void expireStaleBookings() {
        List<Booking> stale = bookingRepository.findStaleLockedBookings(
            BookingStatus.SEATS_LOCKED, Instant.now());

        log.info("Expiring {} stale bookings", stale.size());

        for (Booking b : stale) {
            b.setStatus(BookingStatus.LOCK_EXPIRED);
            b.setFailureReason("Lock TTL exceeded without payment");

            List<UUID> seatIds = b.getSeats().stream()
                .map(BookingSeat::getSeatId).toList();
            seatLockService.releaseSeats(b.getShowId(), seatIds, b.getId());
        }

        if (!stale.isEmpty()) {
            bookingRepository.saveAll(stale);
        }
    }

    // ============ Private helpers ============

    private LockSeatsResponse buildLockResponse(Booking booking) {
        return LockSeatsResponse.builder()
            .bookingId(booking.getId())
            .status(booking.getStatus().name())
            .lockExpiresAt(booking.getLockExpiresAt())
            .totalAmount(booking.getTotalAmount())
            .convenienceFee(booking.getConvenienceFee())
            .lockedSeats(booking.getSeats().stream()
                .map(BookingSeat::getSeatNumber).toList())
            .message("Seats locked successfully. Complete payment within 10 minutes.")
            .build();
    }

    private BookingResponse buildBookingResponse(Booking booking) {
        return BookingResponse.builder()
            .bookingId(booking.getId())
            .status(booking.getStatus().name())
            .totalAmount(booking.getTotalAmount())
            .currency(booking.getCurrency())
            .paymentReference(booking.getPaymentReference())
            .confirmedAt(booking.getConfirmedAt())
            .failureReason(booking.getFailureReason())
            .seats(booking.getSeats().stream()
                .map(s -> SeatResponse.builder()
                    .seatId(s.getSeatId())
                    .seatNumber(s.getSeatNumber())
                    .category(s.getCategory())
                    .price(s.getPrice())
                    .build())
                .toList())
            .build();
    }

    private void publishBookingConfirmedEvent(Booking booking, String gateway) {
        var event = new BookingConfirmedEvent(
            booking.getId(), booking.getUserId(), booking.getShowId(),
            booking.getTotalAmount(), gateway, booking.getConfirmedAt());
        publishEvent(TOPIC_BOOKING_CONFIRMED, booking.getId().toString(), event);
    }

    private void publishEvent(String topic, String key, Object event) {
        kafkaTemplate.send(topic, key, event)
            .whenComplete((result, ex) -> {
                if (ex != null) {
                    log.error("Failed to publish event to topic: {}", topic, ex);
                    // In production: persist to outbox table for retry
                } else {
                    log.debug("Event published to {}: offset={}", topic,
                        result.getRecordMetadata().offset());
                }
            });
    }

    // Event records (published to Kafka)
    public record BookingConfirmedEvent(
        UUID bookingId, UUID userId, UUID showId,
        BigDecimal amount, String paymentGateway, Instant confirmedAt) {}

    public record BookingCancelledEvent(
        UUID bookingId, UUID userId, String reason) {}
}
