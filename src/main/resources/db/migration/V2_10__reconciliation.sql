-- V2_10 - reconciliation: settlement comparisons and their discrepancies (FR-26, US-25, HC-07).
-- Owner: reconciliation (ADR-0003). The three tables belong to this module only.
--
-- payment_id is stored as a plain UUID, not a foreign key to payments: reconciliation compares
-- another module's records through Payment Processing's published service (ADR-0002/0003), and
-- a settlement line may name a payment PayLink never stored at all.

CREATE TABLE reconciliation_runs (
    id                UUID PRIMARY KEY,
    biller_code       TEXT NOT NULL CHECK (biller_code ~ '^[A-Z][A-Z0-9_]{1,29}$'),
    status            TEXT NOT NULL CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED')),
    started_at        TIMESTAMPTZ NOT NULL,
    finished_at       TIMESTAMPTZ,
    settlement_records INT NOT NULL DEFAULT 0 CHECK (settlement_records >= 0),
    matched           INT NOT NULL DEFAULT 0 CHECK (matched >= 0),
    discrepancies     INT NOT NULL DEFAULT 0 CHECK (discrepancies >= 0),
    captured_unknown  INT NOT NULL DEFAULT 0 CHECK (captured_unknown >= 0),
    refunded_unknown  INT NOT NULL DEFAULT 0 CHECK (refunded_unknown >= 0),
    error             TEXT,

    CONSTRAINT ck_reconciliation_runs_finished
        CHECK (status = 'RUNNING' OR finished_at IS NOT NULL)
);

CREATE TABLE settlement_records (
    id                 UUID PRIMARY KEY,
    run_id             UUID NOT NULL REFERENCES reconciliation_runs (id) ON DELETE RESTRICT,
    biller_code        TEXT NOT NULL CHECK (biller_code ~ '^[A-Z][A-Z0-9_]{1,29}$'),
    payment_reference  TEXT NOT NULL,
    biller_reference   TEXT,
    account_identifier TEXT NOT NULL,
    amount             NUMERIC(19,2) NOT NULL CHECK (amount > 0),
    paid_at            TIMESTAMPTZ NOT NULL,
    match_result       TEXT NOT NULL CHECK (match_result IN (
                           'MATCHED', 'CAPTURED_UNKNOWN', 'DISCREPANCY')),
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT ux_settlement_records_run_reference UNIQUE (run_id, payment_reference)
);

CREATE TABLE reconciliation_diffs (
    id                   UUID PRIMARY KEY,
    run_id               UUID NOT NULL REFERENCES reconciliation_runs (id) ON DELETE RESTRICT,
    settlement_record_id UUID REFERENCES settlement_records (id) ON DELETE RESTRICT,
    payment_id           UUID,
    payment_reference    TEXT,
    payment_status       TEXT,
    diff_type            TEXT NOT NULL CHECK (diff_type IN (
                             'SETTLED_BUT_FAILED', 'SETTLED_BUT_REJECTED',
                             'SETTLED_BUT_IN_FLIGHT', 'AMOUNT_MISMATCH',
                             'BILLER_MISMATCH', 'PAYMENT_NOT_FOUND',
                             'PROCESSING_ERROR')),
    payment_amount       NUMERIC(19,2),
    settled_amount       NUMERIC(19,2),
    details              TEXT NOT NULL,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ix_reconciliation_runs_started
    ON reconciliation_runs (started_at DESC);
CREATE INDEX ix_settlement_records_run
    ON settlement_records (run_id, created_at);
CREATE INDEX ix_reconciliation_diffs_run
    ON reconciliation_diffs (run_id, created_at);

COMMENT ON TABLE reconciliation_runs IS
    'One daily or manual comparison of a biller settlement file with PayLink payments (US-25).';
COMMENT ON TABLE settlement_records IS
    'Each parsed line of the settlement file, kept with the outcome of matching it.';
COMMENT ON TABLE reconciliation_diffs IS
    'Differences and failed processing steps for support to review (HC-07).';
