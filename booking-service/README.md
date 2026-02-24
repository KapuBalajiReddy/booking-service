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

## Quick Start

```bash
# Start all dependencies
docker-compose up -d postgres redis kafka

# Run service
./gradlew bootRun

# Or full stack
docker-compose up -d
```

## API Endpoints

### Lock Seats
```bash
POST /api/v1/bookings/lock-seats
Content-Type: application/json

{
  "userId": "550e8400-e29b-41d4-a716-446655440000",
  "showId": "660e8400-e29b-41d4-a716-446655440001",
  "theatreId": "770e8400-e29b-41d4-a716-446655440002",
  "cityCode": "MUM",
  "idempotencyKey": "client-generated-uuid-here",
  "seats": [
    { "seatId": "...", "seatNumber": "A12", "category": "PREMIUM", "price": 350.00 },
    { "seatId": "...", "seatNumber": "A13", "category": "PREMIUM", "price": 350.00 }
  ]
}
```

**Response:**
```json
{
  "bookingId": "...",
  "status": "SEATS_LOCKED",
  "lockExpiresAt": "2024-01-15T10:10:00Z",
  "totalAmount": 714.00,
  "convenienceFee": 14.00,
  "lockedSeats": ["A12", "A13"],
  "message": "Seats locked successfully. Complete payment within 10 minutes."
}
```

### Confirm Booking
```bash
POST /api/v1/bookings/confirm
Content-Type: application/json

{
  "bookingId": "...",
  "userId": "...",
  "paymentReference": "pay_1234567890",
  "paymentGateway": "RAZORPAY"
}
```

### Get Booking
```bash
GET /api/v1/bookings/{bookingId}
X-User-Id: <userId>
```

### Cancel Booking
```bash
DELETE /api/v1/bookings/{bookingId}?reason=Changed+plans
X-User-Id: <userId>
```

## Key Design Decisions

### 1. Distributed Locking (Redis SETNX)
- Atomic check-and-set via Lua script (prevents TOCTOU race)
- All-or-nothing: if any seat fails → rollback all acquired locks
- TTL = 10 min: auto-expiry if client crashes mid-booking
- DB unique constraint `(show_id, seat_id)` is the final safety net

### 2. Idempotency
- Client-generated `idempotencyKey` (UUID v4)
- Checked before any side effects
- Returns cached response for retries

### 3. Transaction Isolation
- `lockSeats`: `REPEATABLE_READ` — prevents phantom seat availability reads
- `confirmBooking`: `SERIALIZABLE` — prevents concurrent double-confirmation
- `getBooking`: `readOnly = true` — routes to read replica

### 4. Booking State Machine
```
INITIATED → SEATS_LOCKED → PAYMENT_PENDING → CONFIRMED
                        ↘                  ↘
                         LOCK_EXPIRED       PAYMENT_FAILED → CANCELLED
```

### 5. Kafka Events (Outbox Pattern)
- `booking.confirmed` → Notification Service (email/SMS/push)
- `booking.cancelled` → Seat release + potential refund saga
- In production: Debezium CDC reads outbox table → Kafka

## Scaling

| Component | Normal | Peak (IPL Final) |
|-----------|--------|------------------|
| Booking Service pods | 3 | 12 |
| Redis Cluster shards | 6 | 6 (auto-scale memory) |
| PostgreSQL read replicas | 2 | 4 |
| Kafka partitions | 6 | 6 |

## Monitoring

- Metrics: `http://localhost:8080/actuator/prometheus`
- Health: `http://localhost:8080/actuator/health`
- Swagger: `http://localhost:8080/swagger-ui.html`

Key metrics:
- `booking.success.total` — confirmed bookings
- `booking.failure.total` — failed/expired bookings
- `booking.seat.lock.duration` — Redis lock acquisition time
