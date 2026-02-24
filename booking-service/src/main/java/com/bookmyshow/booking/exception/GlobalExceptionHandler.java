package com.bookmyshow.booking.exception;

import com.bookmyshow.booking.dto.BookingDtos.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.Map;
import java.util.stream.Collectors;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    @ExceptionHandler(SeatsUnavailableException.class)
    public ResponseEntity<ErrorResponse> handleSeatsUnavailable(
        SeatsUnavailableException ex, HttpServletRequest req) {
        log.warn("Seats unavailable: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
            .body(errorResponse("SEATS_UNAVAILABLE", ex.getMessage(), req));
    }

    @ExceptionHandler(BookingNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(
        BookingNotFoundException ex, HttpServletRequest req) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(errorResponse("BOOKING_NOT_FOUND", ex.getMessage(), req));
    }

    @ExceptionHandler(BookingAccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(
        BookingAccessDeniedException ex, HttpServletRequest req) {
        log.warn("Unauthorized booking access: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .body(errorResponse("ACCESS_DENIED", ex.getMessage(), req));
    }

    @ExceptionHandler(LockExpiredException.class)
    public ResponseEntity<ErrorResponse> handleLockExpired(
        LockExpiredException ex, HttpServletRequest req) {
        return ResponseEntity.status(HttpStatus.GONE)
            .body(errorResponse("LOCK_EXPIRED", ex.getMessage(), req));
    }

    @ExceptionHandler(InvalidBookingStateException.class)
    public ResponseEntity<ErrorResponse> handleInvalidState(
        InvalidBookingStateException ex, HttpServletRequest req) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
            .body(errorResponse("INVALID_STATE", ex.getMessage(), req));
    }

    @ExceptionHandler(BookingAlreadyCompletedException.class)
    public ResponseEntity<ErrorResponse> handleAlreadyCompleted(
        BookingAlreadyCompletedException ex, HttpServletRequest req) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
            .body(errorResponse("BOOKING_COMPLETED", ex.getMessage(), req));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, String>> handleValidation(
        MethodArgumentNotValidException ex) {
        Map<String, String> errors = ex.getBindingResult().getFieldErrors().stream()
            .collect(Collectors.toMap(
                FieldError::getField,
                fe -> fe.getDefaultMessage() != null ? fe.getDefaultMessage() : "Invalid value",
                (e1, e2) -> e1
            ));
        return ResponseEntity.badRequest().body(errors);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleGeneral(Exception ex, HttpServletRequest req) {
        log.error("Unhandled exception", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
            .body(errorResponse("INTERNAL_ERROR", "An unexpected error occurred", req));
    }

    private ErrorResponse errorResponse(String code, String message, HttpServletRequest req) {
        return ErrorResponse.builder()
            .errorCode(code)
            .message(message)
            .timestamp(Instant.now())
            .traceId(req.getHeader("X-Trace-Id"))
            .build();
    }
}
