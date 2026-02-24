package com.bookmyshow.booking.exception;

import java.util.List;
import java.util.UUID;

public class SeatsUnavailableException extends RuntimeException {
    private final List<UUID> unavailableSeats;

    public SeatsUnavailableException(String message, List<UUID> unavailableSeats) {
        super(message);
        this.unavailableSeats = unavailableSeats;
    }

    public List<UUID> getUnavailableSeats() { return unavailableSeats; }
}
