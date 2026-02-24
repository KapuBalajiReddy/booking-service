-- BookMyShow Booking Service Schema
-- V1: Initial schema creation
-- Geo-sharded: this schema is deployed per city shard

-- Enable UUID extension
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

-- ============ BOOKINGS TABLE ============
CREATE TABLE bookings (
    id                UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    user_id           UUID NOT NULL,
    show_id           UUID NOT NULL,
    theatre_id        UUID NOT NULL,
    idempotency_key   VARCHAR(64) UNIQUE NOT NULL,
    status            VARCHAR(30) NOT NULL,
    total_amount      NUMERIC(10, 2),
    convenience_fee   NUMERIC(10, 2),
    discount_amount   NUMERIC(10, 2) DEFAULT 0,
    currency          CHAR(3) DEFAULT 'INR',
    payment_reference VARCHAR(128),
    failure_reason    VARCHAR(500),
    city_code         VARCHAR(10) NOT NULL,
    lock_expires_at   TIMESTAMPTZ,
    confirmed_at      TIMESTAMPTZ,
    cancelled_at      TIMESTAMPTZ,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version           BIGINT DEFAULT 0,

    CONSTRAINT chk_booking_status CHECK (
        status IN (
            'INITIATED', 'SEATS_LOCKED', 'PAYMENT_PENDING',
            'CONFIRMED', 'LOCK_EXPIRED', 'PAYMENT_FAILED',
            'CANCELLED', 'REFUNDED'
        )
    ),
    CONSTRAINT chk_total_amount CHECK (total_amount >= 0)
);

-- ============ BOOKING SEATS TABLE ============
-- Unique constraint on (show_id, seat_id) is the DB-level safety net
-- against double-booking even if Redis lock fails.
CREATE TABLE booking_seats (
    id            UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    booking_id    UUID NOT NULL REFERENCES bookings(id) ON DELETE CASCADE,
    show_id       UUID NOT NULL,
    seat_id       UUID NOT NULL,
    seat_number   VARCHAR(10) NOT NULL,
    category      VARCHAR(20),
    price         NUMERIC(8, 2) NOT NULL,
    gst_amount    NUMERIC(8, 2),

    -- This is the critical constraint: one seat per show
    CONSTRAINT uq_show_seat UNIQUE (show_id, seat_id)
);

-- ============ OUTBOX TABLE (Transactional Messaging Pattern) ============
-- Events are written here in the same transaction as booking changes.
-- Debezium CDC reads this table and publishes to Kafka.
-- Guarantees at-least-once delivery without distributed transactions.
CREATE TABLE booking_outbox (
    id            UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    booking_id    UUID NOT NULL,
    event_type    VARCHAR(50) NOT NULL,
    payload       JSONB NOT NULL,
    published     BOOLEAN DEFAULT FALSE,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    published_at  TIMESTAMPTZ
);

-- ============ INDEXES ============
CREATE INDEX idx_bookings_user_id      ON bookings(user_id);
CREATE INDEX idx_bookings_show_id      ON bookings(show_id);
CREATE INDEX idx_bookings_status       ON bookings(status);
CREATE INDEX idx_bookings_city_code    ON bookings(city_code);
CREATE INDEX idx_bookings_created_at   ON bookings(created_at DESC);
CREATE INDEX idx_bookings_lock_expires ON bookings(lock_expires_at)
    WHERE status = 'SEATS_LOCKED';  -- Partial index for expiry job

CREATE INDEX idx_booking_seats_booking_id ON booking_seats(booking_id);
CREATE INDEX idx_booking_seats_show_seat  ON booking_seats(show_id, seat_id);

CREATE INDEX idx_outbox_unpublished ON booking_outbox(created_at)
    WHERE published = FALSE;

-- ============ AUTO-UPDATE TRIGGER ============
CREATE OR REPLACE FUNCTION update_updated_at()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = NOW();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER bookings_updated_at
    BEFORE UPDATE ON bookings
    FOR EACH ROW
    EXECUTE FUNCTION update_updated_at();
