-- V2_11 - reconciliation payment-event journal (FR-26, ADR-0004).
-- Owner: reconciliation. A durable, idempotent projection of payment outcomes consumed from
-- the shared paylink.payment.events RabbitMQ exchange. It records what reconciliation observed
-- without reading another module's tables; redelivery is absorbed by the unique
-- (payment_id, event_type) constraint.

CREATE TABLE reconciliation_payment_events (
    id                UUID PRIMARY KEY,
    payment_id        UUID NOT NULL,
    event_type        TEXT NOT NULL CHECK (event_type IN ('PAYMENT_COMPLETED', 'PAYMENT_FAILED')),
    payment_reference TEXT NOT NULL,
    biller_code       TEXT NOT NULL CHECK (biller_code ~ '^[A-Z][A-Z0-9_]{1,29}$'),
    bill_amount       NUMERIC(19,2) NOT NULL CHECK (bill_amount > 0),
    failure_code      TEXT,
    occurred_at       TIMESTAMPTZ NOT NULL,
    received_at       TIMESTAMPTZ NOT NULL,

    CONSTRAINT ux_reconciliation_payment_events_payment_type UNIQUE (payment_id, event_type)
);

CREATE INDEX ix_reconciliation_payment_events_biller
    ON reconciliation_payment_events (biller_code, occurred_at DESC);
CREATE INDEX ix_reconciliation_payment_events_occurred
    ON reconciliation_payment_events (occurred_at DESC);

COMMENT ON TABLE reconciliation_payment_events IS
  'Payment outcomes consumed by reconciliation from RabbitMQ (ADR-0004), idempotent per payment and event type.';
