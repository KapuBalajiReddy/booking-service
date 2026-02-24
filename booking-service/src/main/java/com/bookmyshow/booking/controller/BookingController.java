package com.bookmyshow.booking.controller;

import com.bookmyshow.booking.dto.BookingDtos.*;
import com.bookmyshow.booking.service.BookingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * Booking REST API Controller
 */
@RestController
@RequestMapping("/api/v1/bookings")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Booking API", description = "Manages seat booking lifecycle")
public class BookingController {

    private final BookingService bookingService;

    /**
     * Step 1: Lock seats and initiate booking.
     */
    @PostMapping("/lock-seats")
    @Operation(
        summary = "Lock seats for a show",
        description = "Acquires distributed locks on selected seats. Valid for 10 minutes."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Seats locked successfully"),
        @ApiResponse(responseCode = "409", description = "One or more seats unavailable"),
        @ApiResponse(responseCode = "400", description = "Invalid request"),
        @ApiResponse(responseCode = "429", description = "Rate limit exceeded")
    })
    public ResponseEntity<LockSeatsResponse> lockSeats(
        @Valid @RequestBody LockSeatsRequest request
    ) {
        log.info("Lock seats: userId={} showId={} seats={}",
            request.getUserId(), request.getShowId(), request.getSeats().size());

        LockSeatsResponse response = bookingService.lockSeats(request);
        return ResponseEntity.ok(response);
    }

    /**
     * Step 2: Confirm booking after payment success.
     *
     * Called by:
     * a) Payment gateway webhook (via internal Payment Service)
     * b) Client-side after payment SDK callback (with payment reference)
     */
    @PostMapping("/confirm")
    @Operation(
        summary = "Confirm booking after payment",
        description = "Transitions booking from SEATS_LOCKED to CONFIRMED state."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Booking confirmed"),
        @ApiResponse(responseCode = "410", description = "Lock expired — retry from seat selection"),
        @ApiResponse(responseCode = "404", description = "Booking not found"),
        @ApiResponse(responseCode = "409", description = "Booking in invalid state for confirmation")
    })
    public ResponseEntity<BookingResponse> confirmBooking(
        @Valid @RequestBody ConfirmBookingRequest request
    ) {
        log.info("Confirm booking: bookingId={} paymentRef={}",
            request.getBookingId(), request.getPaymentReference());

        BookingResponse response = bookingService.confirmBooking(request);
        return ResponseEntity.ok(response);
    }

    /**
     * Get booking details (user must own the booking).
     */
    @GetMapping("/{bookingId}")
    @Operation(summary = "Get booking by ID")
    public ResponseEntity<BookingResponse> getBooking(
        @PathVariable UUID bookingId,
        @Parameter(description = "Authenticated user ID (from JWT in prod)")
        @RequestHeader("X-User-Id") UUID userId
    ) {
        return ResponseEntity.ok(bookingService.getBooking(bookingId, userId));
    }

}
