package com.bookmyshow.booking.exception;
import java.util.UUID;
public class LockExpiredException extends RuntimeException {
    public LockExpiredException(String message, UUID bookingId) {
        super(message + " [bookingId=" + bookingId + "]");
    }
}
