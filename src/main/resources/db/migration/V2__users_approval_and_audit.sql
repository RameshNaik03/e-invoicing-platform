-- Phase 3: login, roles, approval flow and audit log.

CREATE TABLE app_user (
    username      TEXT PRIMARY KEY CHECK (username ~ '^[a-z0-9._-]{3,50}$'),
    password_hash TEXT        NOT NULL,
    enabled       BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ NOT NULL
);

CREATE TABLE app_user_role (
    username TEXT NOT NULL REFERENCES app_user (username),
    role     TEXT NOT NULL CHECK (role IN ('UPLOADER', 'APPROVER', 'ADMIN')),
    PRIMARY KEY (username, role)
);

-- Invoices uploaded before phase 3 have no uploader (uploaded_by stays NULL).
ALTER TABLE invoice
    ADD COLUMN uploaded_by      TEXT REFERENCES app_user (username),
    ADD COLUMN decided_by       TEXT REFERENCES app_user (username),
    ADD COLUMN decided_at       TIMESTAMPTZ,
    ADD COLUMN decision_comment TEXT;

ALTER TABLE invoice DROP CONSTRAINT invoice_status_check;
ALTER TABLE invoice ADD CONSTRAINT invoice_status_check
    CHECK (status IN ('READY_FOR_APPROVAL', 'NEEDS_REVIEW', 'APPROVED', 'REJECTED'));

-- A decided invoice always says who decided and when; an open one never does.
ALTER TABLE invoice ADD CONSTRAINT invoice_decision_check
    CHECK ((status IN ('APPROVED', 'REJECTED')) = (decided_by IS NOT NULL AND decided_at IS NOT NULL));

-- Four-eyes rule, also enforced by the database: nobody decides on an invoice they uploaded.
ALTER TABLE invoice ADD CONSTRAINT invoice_four_eyes_check
    CHECK (uploaded_by IS NULL OR decided_by IS NULL OR decided_by <> uploaded_by);

-- invoice_id has no foreign key on purpose: the history must survive even if an invoice row is removed.
-- actor has no foreign key either: a failed login records the name that was typed, which may not exist.
CREATE TABLE audit_event (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    occurred_at TIMESTAMPTZ NOT NULL,
    actor       TEXT        NOT NULL,
    action      TEXT        NOT NULL CHECK (action IN ('INVOICE_UPLOADED', 'INVOICE_APPROVED', 'INVOICE_REJECTED',
                                                       'USER_CREATED', 'USER_DISABLED', 'LOGIN_FAILED')),
    invoice_id  UUID,
    details     TEXT
);

CREATE INDEX audit_event_invoice_idx ON audit_event (invoice_id);
CREATE INDEX audit_event_occurred_at_idx ON audit_event (occurred_at DESC);

-- The audit log is append-only. Even a bug in the app cannot change or remove history.
CREATE FUNCTION audit_event_is_append_only() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'audit_event is append-only: % is not allowed', TG_OP;
END;
$$;

CREATE TRIGGER audit_event_no_update_or_delete
    BEFORE UPDATE OR DELETE ON audit_event
    FOR EACH ROW EXECUTE FUNCTION audit_event_is_append_only();

CREATE TRIGGER audit_event_no_truncate
    BEFORE TRUNCATE ON audit_event
    FOR EACH STATEMENT EXECUTE FUNCTION audit_event_is_append_only();
