-- V2_8 - fraud checks: account blocks.
-- Owner: fraud. The daily limit values live in fees.limit_rules (ADR-0003), and the
-- velocity/daily windows are computed by Payment Processing from its own payments rows, so
-- this file adds only the table Fraud Checks owns.

CREATE TABLE account_blocks (
    id            UUID PRIMARY KEY,
    user_id       UUID NOT NULL,
    -- A block applies to customer accounts only (V1 ux_users_id_type is the FK target).
    user_type     TEXT NOT NULL DEFAULT 'CUSTOMER' CHECK (user_type = 'CUSTOMER'),
    rule          TEXT NOT NULL,
    reason        TEXT NOT NULL,
    blocked_at    TIMESTAMPTZ NOT NULL,
    -- NULL means the block lasts until support unblocks it (US-27).
    blocked_until TIMESTAMPTZ,
    -- NULL for an automatic velocity block; support/admin user for a manual block.
    blocked_by    UUID REFERENCES users (id) ON DELETE RESTRICT,
    lifted_at     TIMESTAMPTZ,
    lifted_by     UUID REFERENCES users (id) ON DELETE RESTRICT,

    CONSTRAINT fk_account_blocks_customer
        FOREIGN KEY (user_id, user_type) REFERENCES users (id, user_type) ON DELETE RESTRICT,
    -- A block must either expire automatically or say who placed it. A row with neither
    -- could never be explained or ended.
    CONSTRAINT ck_account_blocks_source
        CHECK (blocked_until IS NOT NULL OR blocked_by IS NOT NULL),
    CONSTRAINT ck_account_blocks_until_after
        CHECK (blocked_until IS NULL OR blocked_until > blocked_at),
    CONSTRAINT ck_account_blocks_lift_after
        CHECK (lifted_at IS NULL OR lifted_at >= blocked_at)
);

-- The fraud chain reads the customer's active rows by user id.
CREATE INDEX ix_account_blocks_active
    ON account_blocks (user_id) WHERE lifted_at IS NULL;
-- Support/history reads all blocks of one account newest first.
CREATE INDEX ix_account_blocks_user_at
    ON account_blocks (user_id, blocked_at DESC);

COMMENT ON TABLE account_blocks IS
    'Temporary velocity blocks (FR-19) and support blocks (US-27) of customer accounts.';
COMMENT ON COLUMN account_blocks.blocked_until IS
    'End of a temporary block; NULL means until support unblocks the account.';
COMMENT ON COLUMN account_blocks.lifted_at IS
    'When the block stopped applying; NULL while active or simply expired.';
