-- V2.6 — the platform audit log (FR-25, US-26, Member 3, Sprint 1).
-- Owner: Platform (audit_log).
--
-- Every admin action writes one row: who (actor_id), when (created_at), what (action,
-- entity_type, entity_id, details) and why (reason). Money movements already have their audit
-- trail in ledger_entries; this table covers the actions that do not move money.
--
-- Append-only: the trigger rejects UPDATE and DELETE, so US-26's "audit records cannot be
-- edited or deleted" is a database rule, not a convention.

CREATE TABLE audit_log (
    id          UUID PRIMARY KEY,
    actor_id    UUID NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    action      TEXT NOT NULL,
    entity_type TEXT NOT NULL,
    entity_id   TEXT,
    details     TEXT,
    reason      TEXT NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ix_audit_log_entity ON audit_log (entity_type, entity_id, created_at DESC);
CREATE INDEX ix_audit_log_actor  ON audit_log (actor_id, created_at DESC);

COMMENT ON TABLE audit_log IS
  'Append-only audit trail (FR-25/US-26). details is a JSON snapshot in TEXT, like the fee change history.';

CREATE OR REPLACE FUNCTION audit_log_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'audit_log is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_audit_log_append_only
    BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION audit_log_append_only();
