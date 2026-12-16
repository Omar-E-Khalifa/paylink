-- V2.1 — accounts and wallet (Member 1, Sprint 1).
-- Owners: Accounts (users), Wallet (wallets, ledger_entries).
--
-- Saga of the decisions frozen in Sprint 0:
--   * A-13 also has an auditor role; V1 did not allow it.
--   * One wallet of the SYSTEM user books the fee income, so wallets must allow SYSTEM.
--   * V1 made ledger_entries.reference globally unique; the agreed rule is
--     one reference per wallet for TOP_UP only (docs/design/ledger-rules.md).
--   * Accounts needs a password hash to authenticate (Sprint 1).

-- 1. Accounts: credentials and the auditor role -------------------------------------------
ALTER TABLE users ADD COLUMN password_hash TEXT;

ALTER TABLE users DROP CONSTRAINT users_user_type_check;
ALTER TABLE users ADD CONSTRAINT ck_users_user_type
    CHECK (user_type IN ('CUSTOMER','AGENT','SUPPORT','ADMIN','AUDITOR','SYSTEM'));

-- Every real account logs in with a password. The SYSTEM identity is not a person.
ALTER TABLE users ADD CONSTRAINT ck_users_password
    CHECK (user_type = 'SYSTEM' OR password_hash IS NOT NULL);

-- 2. Wallet: the SYSTEM income wallet ------------------------------------------------------
ALTER TABLE wallets DROP CONSTRAINT wallets_user_type_check;
ALTER TABLE wallets ADD CONSTRAINT ck_wallets_user_type
    CHECK (user_type IN ('CUSTOMER','AGENT','SYSTEM'));

-- 3. Ledger: one TOP_UP reference per wallet, not one per database -------------------------
DROP INDEX ux_ledger_reference;
CREATE UNIQUE INDEX ux_ledger_topup_reference
    ON ledger_entries (wallet_id, reference) WHERE entry_type = 'TOP_UP';

-- 4. The SYSTEM user and its income wallet -------------------------------------------------
-- Two different rows, so two different ids: the user is the actor recorded in
-- ledger_entries.created_by, the wallet is where FEE_INCOME and COMMISSION_PAYOUT are booked.
-- 00000000-0000-0000-0000-000000000001 is WalletService.SYSTEM_ACTOR_ID and must stay in sync.
INSERT INTO users (id, user_type, full_name)
    VALUES ('00000000-0000-0000-0000-000000000001', 'SYSTEM', 'PayLink System');

INSERT INTO wallets (id, user_id, user_type)
    VALUES ('00000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000001', 'SYSTEM');
