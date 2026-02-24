package com.bookmyshow.booking.exception;
import java.util.UUID;
public class InvalidBookingStateException extends RuntimeException {
    public InvalidBookingStateException(String message, UUID bookingId) {
        super(message + " [bookingId=" + bookingId + "]");
    }
}
