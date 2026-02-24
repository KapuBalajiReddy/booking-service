package com.bookmyshow.booking.exception;
import java.util.UUID;
public class BookingAccessDeniedException extends RuntimeException {
    public BookingAccessDeniedException(UUID bookingId, UUID userId) {
        super("User " + userId + " does not own booking " + bookingId);
    }
}
