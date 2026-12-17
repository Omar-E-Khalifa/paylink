-- V2_7 — biller catalog and payments.
-- Owners: catalog (billers, biller_services, biller_fields) and payment (payments,
-- payment_status_history). One file because payments.biller_id/service_id reference the
-- catalog (ADR-0003). Money is NUMERIC(19,2) EGP, never float, as in V1.
--
-- Not here on purpose: the ledger_entries.payment_id FK that V1 promises. The wallet's own
-- tests hold money against payment ids that have no payments row yet; the FK lands in a later
-- file once those tests create real payments (ADR-0003, migration table).

-- ---------------------------------------------------------------- catalog

CREATE TABLE billers (
    id         UUID PRIMARY KEY,
    -- The adapter's BillerCode (ELECTROCO, AQUACO, TOPUPNET, ...). No CHECK on purpose:
    -- adding a biller must need only a new adapter and configuration (HC-08, NFR-04).
    code       TEXT NOT NULL UNIQUE CHECK (code ~ '^[A-Z][A-Z0-9_]{1,29}$'),
    name       TEXT NOT NULL,
    active     BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX ux_billers_name ON billers (lower(name));

COMMENT ON TABLE billers IS
  'Billers PayLink can pay. Never deleted: disabling hides a biller from customers while its old payments stay visible (US-08).';

CREATE TABLE biller_services (
    id         UUID PRIMARY KEY,
    biller_id  UUID NOT NULL REFERENCES billers (id) ON DELETE RESTRICT,
    -- The service code fees are priced by (fee_rules.service_code, V2_4): ELECTRICITY, WATER,
    -- MOBILE, INTERNET. No FK to fee_rules: the two tables have different owners (ADR-0003).
    code       TEXT NOT NULL CHECK (code ~ '^[A-Z][A-Z0-9_]{1,29}$'),
    name       TEXT NOT NULL,
    min_amount NUMERIC(19,2) NOT NULL CHECK (min_amount > 0),
    max_amount NUMERIC(19,2) NOT NULL,
    active     BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT ck_biller_services_amount_range CHECK (max_amount >= min_amount),
    CONSTRAINT ux_biller_services_code UNIQUE (biller_id, code),
    -- Target for the composite FK from payments: a service can only be paid with its own biller.
    CONSTRAINT ux_biller_services_id_biller UNIQUE (id, biller_id)
);

CREATE TABLE biller_fields (
    id         UUID PRIMARY KEY,
    service_id UUID NOT NULL REFERENCES biller_services (id) ON DELETE RESTRICT,
    -- The name the customer's request uses, e.g. meterNumber. Each adapter maps it to the
    -- biller's own field name (AquaCo calls it AccountNo).
    name       TEXT NOT NULL CHECK (name ~ '^[a-z][A-Za-z0-9]{0,49}$'),
    label      TEXT NOT NULL,
    required   BOOLEAN NOT NULL DEFAULT TRUE,
    -- Optional regular expression the value must match (US-07: fields and their validation).
    pattern    TEXT,
    position   INT NOT NULL DEFAULT 0,

    CONSTRAINT ux_biller_fields_name UNIQUE (service_id, name)
);

-- The three live billers of brief 2.4 (FR-15). NetCo is optional and added through the admin
-- API when it is built. Fixed ids so tests, the mocks and the demo can refer to them.
INSERT INTO billers (id, code, name) VALUES
    ('10000000-0000-0000-0000-000000000001', 'ELECTROCO', 'ElectroCo'),
    ('10000000-0000-0000-0000-000000000002', 'AQUACO',    'AquaCo'),
    ('10000000-0000-0000-0000-000000000003', 'TOPUPNET',  'TopUpNet');

INSERT INTO biller_services (id, biller_id, code, name, min_amount, max_amount) VALUES
    ('11000000-0000-0000-0000-000000000001', '10000000-0000-0000-0000-000000000001', 'ELECTRICITY', 'Electricity bill', 5.00, 10000.00),
    ('11000000-0000-0000-0000-000000000002', '10000000-0000-0000-0000-000000000002', 'WATER',       'Water bill',       5.00, 10000.00),
    ('11000000-0000-0000-0000-000000000003', '10000000-0000-0000-0000-000000000003', 'MOBILE',      'Mobile top-up',    5.00, 10000.00);

INSERT INTO biller_fields (id, service_id, name, label, required, pattern, position) VALUES
    ('12000000-0000-0000-0000-000000000001', '11000000-0000-0000-0000-000000000001', 'meterNumber',   'Meter number',   TRUE, '^[0-9]{6,20}$',        1),
    ('12000000-0000-0000-0000-000000000002', '11000000-0000-0000-0000-000000000002', 'accountNumber', 'Account number', TRUE, '^[0-9]{3,20}$',        1),
    ('12000000-0000-0000-0000-000000000003', '11000000-0000-0000-0000-000000000003', 'phoneNumber',   'Phone number',   TRUE, '^01[0125][0-9]{8}$',   1);

-- ---------------------------------------------------------------- payments

CREATE TABLE payments (
    id                 UUID PRIMARY KEY,
    reference          TEXT NOT NULL UNIQUE,
    idempotency_key    TEXT NOT NULL,
    customer_id        UUID NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    wallet_id          UUID NOT NULL REFERENCES wallets (id) ON DELETE RESTRICT,
    agent_id           UUID REFERENCES users (id) ON DELETE RESTRICT,
    biller_id          UUID NOT NULL REFERENCES billers (id) ON DELETE RESTRICT,
    service_id         UUID NOT NULL,
    account_identifier TEXT NOT NULL,
    bill_amount        NUMERIC(19,2) NOT NULL CHECK (bill_amount > 0),
    fee                NUMERIC(19,2) NOT NULL CHECK (fee >= 0),
    total_amount       NUMERIC(19,2) NOT NULL,
    status             TEXT NOT NULL CHECK (status IN (
                           'INITIATED','FUNDS_HELD','SENT_TO_BILLER','COMPLETED',
                           'FAILED','UNKNOWN','REJECTED','REFUNDED')),
    biller_reference   TEXT,
    failure_code       TEXT,
    failure_message    TEXT,
    sent_at            TIMESTAMPTZ,
    completed_at       TIMESTAMPTZ,
    next_retry_at      TIMESTAMPTZ,
    retry_count        INT NOT NULL DEFAULT 0 CHECK (retry_count >= 0),
    retry_of           UUID REFERENCES payments (id) ON DELETE RESTRICT,
    created_at         TIMESTAMPTZ NOT NULL,
    updated_at         TIMESTAMPTZ NOT NULL,
    -- Optimistic lock: two writers (a duplicate callback, or a callback racing the re-query)
    -- cannot both move the same payment (design doc section 2).
    version            BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT ux_payments_customer_idempotency UNIQUE (customer_id, idempotency_key),
    CONSTRAINT fk_payments_service_of_biller
        FOREIGN KEY (service_id, biller_id) REFERENCES biller_services (id, biller_id) ON DELETE RESTRICT,
    CONSTRAINT ck_payments_total CHECK (total_amount = bill_amount + fee),
    CONSTRAINT ck_payments_failure_code
        CHECK (status NOT IN ('FAILED','REJECTED','REFUNDED') OR failure_code IS NOT NULL)
);

-- At most one payment in flight per bill, whoever pays it (ADR-0003). FAILED is not in the
-- list: it still moves to REFUNDED, and its hold is already released, so the bill may be retried.
CREATE UNIQUE INDEX ux_payments_one_inflight_bill
    ON payments (biller_id, service_id, account_identifier)
    WHERE status IN ('INITIATED','FUNDS_HELD','SENT_TO_BILLER','UNKNOWN');

-- Daily limit and velocity (FR-18, FR-19) sum and count a customer's recent payments.
CREATE INDEX ix_payments_customer_created ON payments (customer_id, created_at);
-- The Unknown re-query job reads the payments whose next attempt is due (FR-13).
CREATE INDEX ix_payments_retry_due ON payments (next_retry_at) WHERE status = 'UNKNOWN';
-- Support search by account (FR-20) and reconciliation.
CREATE INDEX ix_payments_account ON payments (biller_id, service_id, account_identifier);

COMMENT ON TABLE payments IS
  'One row per payment attempt; the row is also the stored result an idempotent retry returns (US-11).';

CREATE TABLE payment_status_history (
    id          UUID PRIMARY KEY,
    payment_id  UUID NOT NULL REFERENCES payments (id) ON DELETE RESTRICT,
    from_status TEXT,
    to_status   TEXT NOT NULL,
    source      TEXT NOT NULL CHECK (source IN (
                    'USER','FRAUD_CHECK','WALLET','BILLER_RESPONSE','TIMEOUT','CALLBACK',
                    'RETRY','RECONCILIATION','SYSTEM')),
    reason      TEXT,
    created_at  TIMESTAMPTZ NOT NULL
);

CREATE INDEX ix_payment_status_history_payment ON payment_status_history (payment_id, created_at);

-- Append-only, like the ledger and the audit log: history is evidence (US-15, FR-20).
CREATE FUNCTION payment_status_history_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'payment_status_history is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_payment_status_history_append_only
    BEFORE UPDATE OR DELETE ON payment_status_history
    FOR EACH ROW EXECUTE FUNCTION payment_status_history_append_only();
