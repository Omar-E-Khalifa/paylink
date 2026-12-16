-- V2.5 — audited changes of fees and limits (US-21, Member 1, Sprint 1).
--
-- US-21: "when I change a fee or limit value ... a record of the change is saved". The rule tables
-- stay the current value; these tables are the append-only history, so an update is never silent
-- and finance can answer "who changed this, when, and from what".
--
-- Fee snapshots are JSON in TEXT because each strategy has its own parameter set; a new pricing
-- model must not require a schema change here. Limits are a single number, so they get their own
-- before/after columns.

CREATE TABLE fee_rule_changes (
    id           UUID PRIMARY KEY,
    fee_rule_id  UUID NOT NULL REFERENCES fee_rules (id) ON DELETE RESTRICT,
    service_code TEXT NOT NULL,
    action       TEXT NOT NULL CHECK (action IN ('CREATED','UPDATED')),
    old_values   TEXT,
    new_values   TEXT NOT NULL,
    changed_by   UUID NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    changed_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ix_fee_rule_changes_rule ON fee_rule_changes (fee_rule_id, changed_at DESC);

COMMENT ON TABLE fee_rule_changes IS
  'Append-only history of fee_rules changes (US-21). old_values is NULL for a new rule; new_values is the full rule as JSON.';

CREATE TABLE limit_rules (
    verification_level TEXT PRIMARY KEY
                       CHECK (verification_level IN ('BASIC','VERIFIED')),
    daily_limit        NUMERIC(19,2) NOT NULL CHECK (daily_limit > 0),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by         UUID NOT NULL REFERENCES users (id) ON DELETE RESTRICT
);

COMMENT ON TABLE limit_rules IS
  'Daily payment limit per verification level (US-05, US-21). Payment Processing reads it; the admin screen changes it.';

CREATE TABLE limit_rule_changes (
    id                 UUID PRIMARY KEY,
    verification_level TEXT NOT NULL,
    old_daily_limit    NUMERIC(19,2),
    new_daily_limit    NUMERIC(19,2) NOT NULL CHECK (new_daily_limit > 0),
    changed_by         UUID NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    changed_at         TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ix_limit_rule_changes_level ON limit_rule_changes (verification_level, changed_at DESC);

COMMENT ON TABLE limit_rule_changes IS
  'Append-only history of limit_rules changes (US-21); old_daily_limit is NULL for the seeded baseline.';

-- The brief's values: 5,000 EGP for a Basic account, 30,000 EGP once Verified.
INSERT INTO limit_rules (verification_level, daily_limit, updated_by) VALUES
    ('BASIC',    5000.00, '00000000-0000-0000-0000-000000000001'),
    ('VERIFIED', 30000.00, '00000000-0000-0000-0000-000000000001');
