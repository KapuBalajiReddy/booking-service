package com.bookmyshow.booking.exception;
import java.util.UUID;
public class BookingAlreadyCompletedException extends RuntimeException {
    public BookingAlreadyCompletedException(String message, UUID bookingId) {
        super(message + " [bookingId=" + bookingId + "]");
    }
}
