package com.bookmyshow.booking;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * BookMyShow Booking Microservice
 *
 * Responsibilities:
 * - Distributed seat locking via Redis SETNX with TTL
 * - ACID booking transactions via PostgreSQL
 * - Saga orchestration for booking → payment → confirmation
 * - Event publishing to Kafka for downstream services
 */
@SpringBootApplication
@EnableTransactionManagement
@EnableAsync
@EnableScheduling
public class BookingServiceApplication {
    static void main(String[] args) {
        SpringApplication.run(BookingServiceApplication.class, args);
    }
}
