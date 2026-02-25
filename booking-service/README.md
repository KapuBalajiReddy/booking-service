# BookMyShow — Booking Microservice

Spring Boot microservice implementing distributed seat locking and ACID booking transactions.

## Architecture Overview

```
Client → API Gateway → BookingController
                            │
                    ┌───────┴────────┐
              SeatLockService    BookingService
              (Redis SETNX)    (PostgreSQL ACID)
                    │                │
                 Redis           PostgreSQL
               Cluster          (geo-sharded)
                                     │
                                  Kafka
                              (booking.confirmed)
```
### 2. Booking State Machine
```
INITIATED → SEATS_LOCKED → PAYMENT_PENDING → CONFIRMED
                        ↘                  ↘
                         LOCK_EXPIRED       PAYMENT_FAILED → CANCELLED
```