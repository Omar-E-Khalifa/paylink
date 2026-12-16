-- V2.4 — fees and commissions (Member 1, Sprint 1).
-- Owner: Fees & Commissions (ADR-0003: fee_rules, fee_promotions).
--
-- A fee is data, not code: the row names its strategy and carries that strategy's parameters.
-- The service resolves the strategy by name, so a new pricing model is a class, not a branch here.

CREATE TABLE fee_rules (
    id              UUID PRIMARY KEY,
    service_code    TEXT NOT NULL UNIQUE,
    strategy        TEXT NOT NULL CHECK (strategy IN ('FIXED','PERCENTAGE','TIERED')),
    fixed_amount    NUMERIC(19,2),
    percentage      NUMERIC(9,4),
    min_fee         NUMERIC(19,2),
    threshold_amount NUMERIC(19,2),
    at_or_below_fee NUMERIC(19,2),
    above_fee       NUMERIC(19,2),

    -- Only the parameters of the chosen strategy may be set; the rest stay NULL.
    CONSTRAINT ck_fee_rule_shape CHECK (
        (strategy = 'FIXED'
             AND fixed_amount IS NOT NULL AND fixed_amount > 0
             AND percentage IS NULL AND min_fee IS NULL
             AND threshold_amount IS NULL AND at_or_below_fee IS NULL AND above_fee IS NULL)
        OR (strategy = 'PERCENTAGE'
             AND percentage IS NOT NULL AND percentage > 0
             AND min_fee IS NOT NULL AND min_fee >= 0
             AND fixed_amount IS NULL
             AND threshold_amount IS NULL AND at_or_below_fee IS NULL AND above_fee IS NULL)
        OR (strategy = 'TIERED'
             AND threshold_amount IS NOT NULL AND threshold_amount >= 0
             AND at_or_below_fee IS NOT NULL AND at_or_below_fee >= 0
             AND above_fee IS NOT NULL AND above_fee >= 0
             AND fixed_amount IS NULL AND percentage IS NULL AND min_fee IS NULL)
    )
);

COMMENT ON TABLE fee_rules IS
  'Fee of one biller service. Service codes match Biller Catalog service codes; no FK because the catalog owns those rows.';

CREATE TABLE fee_promotions (
    id            UUID PRIMARY KEY,
    service_code  TEXT NOT NULL,
    starts_at     TIMESTAMPTZ NOT NULL,
    ends_at       TIMESTAMPTZ NOT NULL,
    fee_override  NUMERIC(19,2) NOT NULL DEFAULT 0 CHECK (fee_override >= 0),
    CONSTRAINT ck_fee_promotion_window CHECK (ends_at > starts_at)
);

CREATE INDEX ix_fee_promotion_window ON fee_promotions (service_code, starts_at, ends_at);

COMMENT ON TABLE fee_promotions IS
  'A campaign window that overrides the fee of one service (0.00 in the brief). Empty table = no campaign.';

-- The fee table of the Sprint 1 brief. Values are the brief's, not invented.
INSERT INTO fee_rules (id, service_code, strategy, fixed_amount) VALUES
    ('20000000-0000-0000-0000-000000000001', 'ELECTRICITY', 'FIXED', 2.50),
    ('20000000-0000-0000-0000-000000000002', 'WATER',       'FIXED', 2.50);

INSERT INTO fee_rules (id, service_code, strategy, percentage, min_fee) VALUES
    ('20000000-0000-0000-0000-000000000003', 'MOBILE', 'PERCENTAGE', 1.5000, 1.00);

INSERT INTO fee_rules (id, service_code, strategy, threshold_amount, at_or_below_fee, above_fee) VALUES
    ('20000000-0000-0000-0000-000000000004', 'INTERNET', 'TIERED', 200.00, 2.00, 4.00);
