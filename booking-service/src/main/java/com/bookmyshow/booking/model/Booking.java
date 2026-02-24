package com.bookmyshow.booking.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Core booking aggregate root.
 *
 * State machine:
 *   INITIATED → SEATS_LOCKED → PAYMENT_PENDING → CONFIRMED
 *                           ↘                  ↘
 *                            LOCK_EXPIRED        PAYMENT_FAILED → CANCELLED
 */
@Entity
@Table(
    name = "bookings",
    indexes = {
        @Index(name = "idx_booking_user_id", columnList = "user_id"),
        @Index(name = "idx_booking_show_id", columnList = "show_id"),
        @Index(name = "idx_booking_status", columnList = "status"),
        @Index(name = "idx_booking_created_at", columnList = "created_at")
    }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString(exclude = "seats")
public class Booking {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "show_id", nullable = false)
    private UUID showId;

    @Column(name = "theatre_id", nullable = false)
    private UUID theatreId;

    @Column(name = "idempotency_key", unique = true, nullable = false, length = 64)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private BookingStatus status;

    @Column(name = "total_amount", precision = 10, scale = 2)
    private BigDecimal totalAmount;

    @Column(name = "convenience_fee", precision = 10, scale = 2)
    private BigDecimal convenienceFee;

    @Column(name = "discount_amount", precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal discountAmount = BigDecimal.ZERO;

    @Column(name = "currency", length = 3)
    @Builder.Default
    private String currency = "INR";

    @Column(name = "payment_reference", length = 128)
    private String paymentReference;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(name = "city_code", length = 10, nullable = false)
    private String cityCode;  // Used for geo-shard routing

    @Column(name = "lock_expires_at")
    private Instant lockExpiresAt;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private Instant updatedAt;

    @Version
    @Column(name = "version")
    private Long version; // Optimistic locking

    @OneToMany(mappedBy = "booking", cascade = CascadeType.ALL, fetch = FetchType.EAGER, orphanRemoval = true)
    @Builder.Default
    private List<BookingSeat> seats = new ArrayList<>();

    public void addSeat(BookingSeat seat) {
        seats.add(seat);
        seat.setBooking(this);
    }

    public boolean isLockValid() {
        return lockExpiresAt != null && Instant.now().isBefore(lockExpiresAt);
    }

    public boolean isTerminal() {
        return status == BookingStatus.CONFIRMED
            || status == BookingStatus.CANCELLED
            || status == BookingStatus.LOCK_EXPIRED;
    }
}
