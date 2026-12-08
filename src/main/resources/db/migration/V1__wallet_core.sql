-- V1 — wallet core: users, wallets, ledger.
-- Owned by the wallet module. There are no balance columns anywhere: balances are
-- derived from ledger_entries, so a balance can never drift from its history.
-- Money is NUMERIC(19,2) EGP everywhere. Never float, never double.

CREATE TABLE users (
    id                 UUID PRIMARY KEY,
    user_type          TEXT NOT NULL
                       CHECK (user_type IN ('CUSTOMER','AGENT','SUPPORT','ADMIN','SYSTEM')),
    full_name          TEXT NOT NULL,
    phone              TEXT UNIQUE,
    email              TEXT UNIQUE,
    verification_level TEXT CHECK (verification_level IN ('BASIC','VERIFIED')),
    status             TEXT NOT NULL DEFAULT 'ACTIVE'
                       CHECK (status IN ('ACTIVE','BLOCKED')),
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),

    -- Only customers carry a verification level; it drives the 5,000 / 30,000 daily limit.
    -- Both directions are needed: a customer must have one, nobody else may.
    CONSTRAINT ck_users_customer_has_level
        CHECK (user_type <> 'CUSTOMER' OR verification_level IS NOT NULL),
    CONSTRAINT ck_users_level_only_customers
        CHECK (user_type =  'CUSTOMER' OR verification_level IS NULL),

    -- FK target for subtype-restricted references (wallets now, account_blocks in V6).
    -- user_type is immutable after insert, which is what keeps this target valid forever.
    CONSTRAINT ux_users_id_type UNIQUE (id, user_type)
);

COMMENT ON TABLE users IS
  'Customers, agents, support/admin staff and the PayLink system user. One identity space so every actor can be referenced from audit_log and ledger_entries.';
COMMENT ON COLUMN users.user_type IS
  'Discriminator. Immutable after insert: there is no promote/demote operation in the brief.';

CREATE TABLE wallets (
    id         UUID PRIMARY KEY,
    user_id    UUID NOT NULL,
    user_type  TEXT NOT NULL CHECK (user_type IN ('CUSTOMER','AGENT')),
    currency   CHAR(3) NOT NULL DEFAULT 'EGP' CHECK (currency = 'EGP'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    -- 0..1 wallet per user: staff have none.
    CONSTRAINT ux_wallets_user UNIQUE (user_id),

    -- Enforces "only customers and agents may own a wallet" declaratively.
    -- user_type is denormalised but cannot drift: it is part of the foreign key.
    CONSTRAINT fk_wallets_user
        FOREIGN KEY (user_id, user_type) REFERENCES users (id, user_type) ON DELETE RESTRICT
);

COMMENT ON TABLE wallets IS
  'One wallet per user (0..1). No balance column by design — balances are SUMs over ledger_entries.';

CREATE TABLE ledger_entries (
    id              BIGSERIAL PRIMARY KEY,
    wallet_id       UUID NOT NULL REFERENCES wallets(id) ON DELETE RESTRICT,
    entry_type      TEXT NOT NULL CHECK (entry_type IN (
                        'TOP_UP','HOLD','CAPTURE','RELEASE',
                        'REFUND_CREDIT','COMMISSION_CREDIT','COMMISSION_REVERSAL',
                        'COMMISSION_PAYOUT','FEE_INCOME')),
    amount          NUMERIC(19,2) NOT NULL CHECK (amount > 0),
    available_after NUMERIC(19,2) NOT NULL CHECK (available_after >= 0),
    held_after      NUMERIC(19,2) NOT NULL CHECK (held_after >= 0),
    payment_id      UUID,          -- FK added in V2, when payments exists
    refund_id       UUID,          -- FK added in V3, when refunds exists
    reference       TEXT,          -- client reference; makes TOP_UP idempotent
    reason          TEXT NOT NULL,
    created_by      UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),

    -- A hold/settle row without a payment id would escape the unique indexes below.
    CONSTRAINT ck_ledger_payment_required
        CHECK (entry_type NOT IN ('HOLD','CAPTURE','RELEASE') OR payment_id IS NOT NULL)
);

COMMENT ON TABLE ledger_entries IS
  'Append-only. amount is always positive; entry_type decides the sign. Balances are computed from these rows.';

-- Idempotency at the database level (docs/design/ledger-rules.md L3/L4).
CREATE UNIQUE INDEX ux_ledger_one_hold
    ON ledger_entries (payment_id) WHERE entry_type = 'HOLD';
CREATE UNIQUE INDEX ux_ledger_one_settlement
    ON ledger_entries (payment_id) WHERE entry_type IN ('CAPTURE','RELEASE');
CREATE UNIQUE INDEX ux_ledger_reference
    ON ledger_entries (reference) WHERE reference IS NOT NULL;

-- Read paths: wallet history (newest first) and per-payment trace.
CREATE INDEX ix_ledger_wallet_time ON ledger_entries (wallet_id, created_at DESC);
CREATE INDEX ix_ledger_payment     ON ledger_entries (payment_id) WHERE payment_id IS NOT NULL;

-- Rule L2: a ledger row is never updated or deleted. A mistake is a new compensating entry.
CREATE OR REPLACE FUNCTION ledger_entries_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'ledger_entries is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_ledger_append_only
    BEFORE UPDATE OR DELETE ON ledger_entries
    FOR EACH ROW EXECUTE FUNCTION ledger_entries_append_only();
