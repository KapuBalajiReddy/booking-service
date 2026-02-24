package com.bookmyshow.booking.model;

public enum BookingStatus {
    INITIATED,
    SEATS_LOCKED,
    PAYMENT_PENDING,
    CONFIRMED,
    LOCK_EXPIRED,
    PAYMENT_FAILED,
    CANCELLED,
    REFUNDED
}
