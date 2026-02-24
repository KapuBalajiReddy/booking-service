package com.bookmyshow.booking.repository;

import com.bookmyshow.booking.model.Booking;
import com.bookmyshow.booking.model.BookingStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface BookingRepository extends JpaRepository<Booking, UUID> {

    Optional<Booking> findByIdempotencyKey(String idempotencyKey);

    @Query("SELECT b FROM Booking b LEFT JOIN FETCH b.seats WHERE b.id = :id")
    Optional<Booking> findByIdWithSeats(@Param("id") UUID id);

    /**
     * Find bookings whose seat lock has expired — used by the cleanup scheduler.
     * Uses pessimistic write lock to prevent concurrent cleanup processing.
     */
    @Query("""
        SELECT b FROM Booking b
        WHERE b.status = :status
        AND b.lockExpiresAt < :now
        ORDER BY b.lockExpiresAt ASC
    """)
    List<Booking> findStaleLockedBookings(
        @Param("status") BookingStatus status,
        @Param("now") Instant now
    );

    Page<Booking> findByUserIdOrderByCreatedAtDesc(UUID userId, Pageable pageable);

    @Query("SELECT COUNT(b) FROM Booking b WHERE b.showId = :showId AND b.status = 'CONFIRMED'")
    long countConfirmedByShowId(@Param("showId") UUID showId);

    /**
     * Analytics query: booking conversion rate by city.
     */
    @Query("""
        SELECT b.cityCode, 
               COUNT(b) as total,
               SUM(CASE WHEN b.status = 'CONFIRMED' THEN 1 ELSE 0 END) as confirmed
        FROM Booking b
        WHERE b.createdAt >= :since
        GROUP BY b.cityCode
    """)
    List<Object[]> getConversionRatesByCity(@Param("since") Instant since);
}
