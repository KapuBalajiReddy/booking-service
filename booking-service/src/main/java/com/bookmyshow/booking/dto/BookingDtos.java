package com.bookmyshow.booking.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;


public class BookingDtos {

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LockSeatsRequest {

        @NotNull(message = "userId is required")
        private UUID userId;

        @NotNull(message = "showId is required")
        private UUID showId;

        @NotNull(message = "theatreId is required")
        private UUID theatreId;

        @NotNull(message = "cityCode is required")
        @Pattern(regexp = "^[A-Z]{3,10}$", message = "Invalid city code")
        private String cityCode;

        @NotEmpty(message = "At least one seat must be selected")
        @Size(max = 10, message = "Maximum 10 seats per booking")
        @Valid
        private List<SeatRequest> seats;

        /**
         * Client-generated idempotency key.
         * Format: UUID-v4 string. Enables safe retries without double-booking.
         */
        @NotBlank(message = "idempotencyKey is required")
        @Size(min = 36, max = 64)
        private String idempotencyKey;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SeatRequest {

        @NotNull
        private UUID seatId;

        @NotBlank
        @Size(max = 10)
        private String seatNumber;

        @NotBlank
        private String category;

        @NotNull
        @DecimalMin(value = "1.00", message = "Price must be positive")
        private BigDecimal price;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ConfirmBookingRequest {

        @NotNull
        private UUID bookingId;

        @NotNull
        private UUID userId;

        @NotBlank
        private String paymentReference;

        @NotBlank
        @Pattern(regexp = "^(RAZORPAY|STRIPE|UPI|NETBANKING|WALLET)$")
        private String paymentGateway;
    }

    // ===================== RESPONSES =====================

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LockSeatsResponse {
        private UUID bookingId;
        private String status;
        private Instant lockExpiresAt;
        private BigDecimal totalAmount;
        private BigDecimal convenienceFee;
        private List<String> lockedSeats;
        private String message;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BookingResponse {
        private UUID bookingId;
        private String status;
        private BigDecimal totalAmount;
        private String currency;
        private String paymentReference;
        private Instant confirmedAt;
        private List<SeatResponse> seats;
        private String failureReason;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SeatResponse {
        private UUID seatId;
        private String seatNumber;
        private String category;
        private BigDecimal price;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ErrorResponse {
        private String errorCode;
        private String message;
        private Instant timestamp;
        private String traceId;
    }
}
