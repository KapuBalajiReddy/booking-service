package com.bookmyshow.booking.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(
    name = "booking_seats",
    uniqueConstraints = {
        @UniqueConstraint(
            name = "uq_show_seat",
            columnNames = {"show_id", "seat_id"}
        )
    },
    indexes = {
        @Index(name = "idx_bs_booking_id", columnList = "booking_id"),
        @Index(name = "idx_bs_show_seat", columnList = "show_id, seat_id")
    }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BookingSeat {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "booking_id", nullable = false)
    private Booking booking;

    @Column(name = "show_id", nullable = false)
    private UUID showId;

    @Column(name = "seat_id", nullable = false)
    private UUID seatId;

    @Column(name = "seat_number", length = 10, nullable = false)
    private String seatNumber;  // e.g., "A12", "B5"

    @Column(name = "category", length = 20)
    private String category;  // REGULAR, PREMIUM, RECLINER, LUXURY

    @Column(name = "price", precision = 8, scale = 2, nullable = false)
    private BigDecimal price;

    @Column(name = "gst_amount", precision = 8, scale = 2)
    private BigDecimal gstAmount;
}
