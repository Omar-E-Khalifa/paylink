-- V2.9 — Notifications table (FR-22, FR-23, HC-05, Member 3, Sprint 2).
-- Owner: Notifications (notification).
--
-- Stores rendered SMS, Email, and Push notifications triggered by payment events,
-- along with retry tracking (retry_count, next_retry_at, last_error) so transient
-- gateway failures retry up to the configured maximum before marking UNDELIVERED.
-- Idempotency across at-least-once event delivery is enforced by
-- ux_notifications_idempotent on (payment_id, event_type, channel).

CREATE TABLE notifications (
    id            UUID PRIMARY KEY,
    payment_id    UUID NOT NULL,
    customer_id   UUID NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    event_type    VARCHAR(32) NOT NULL,
    channel       VARCHAR(16) NOT NULL CHECK (channel IN ('SMS', 'EMAIL', 'PUSH')),
    recipient     VARCHAR(255) NOT NULL,
    subject       VARCHAR(255),
    body          TEXT NOT NULL,
    status        VARCHAR(20) NOT NULL CHECK (status IN ('PENDING', 'SENT', 'FAILED', 'UNDELIVERED')),
    retry_count   INT NOT NULL DEFAULT 0 CHECK (retry_count >= 0),
    last_error    TEXT,
    next_retry_at TIMESTAMPTZ,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    sent_at       TIMESTAMPTZ,
    CONSTRAINT ux_notifications_idempotent UNIQUE (payment_id, event_type, channel)
);

CREATE INDEX ix_notifications_customer ON notifications (customer_id, created_at DESC);
CREATE INDEX ix_notifications_payment  ON notifications (payment_id, created_at DESC);
CREATE INDEX ix_notifications_retry    ON notifications (status, next_retry_at);
