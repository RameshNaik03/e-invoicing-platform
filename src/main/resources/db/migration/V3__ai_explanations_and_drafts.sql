-- Phase 5: AI explanations of findings, and plain PDFs read by AI and confirmed by a person.

-- Where the invoice data came from. Existing invoices are XML or a PDF with the XML attached.
ALTER TABLE invoice ADD COLUMN source TEXT NOT NULL DEFAULT 'XML'
    CHECK (source IN ('XML', 'PDF_ATTACHMENT', 'AI_CONFIRMED'));
UPDATE invoice SET source = 'PDF_ATTACHMENT' WHERE substring(original_file FROM 1 FOR 5) = '\x255044462d'::bytea;

-- A plain PDF after the AI read it, before a person confirmed the values. It becomes an invoice only on
-- confirmation; until then it is not an invoice and never reaches an approver.
CREATE TABLE invoice_draft (
    id            UUID        PRIMARY KEY,
    status        TEXT        NOT NULL CHECK (status IN ('OPEN', 'CONFIRMED', 'DISCARDED')),
    file_sha256   TEXT        NOT NULL,
    original_file BYTEA       NOT NULL,
    -- Exactly what the AI returned, as JSON, so the audit can show what the person changed.
    extracted     TEXT        NOT NULL,
    model         TEXT        NOT NULL,
    created_by    TEXT        NOT NULL REFERENCES app_user (username),
    created_at    TIMESTAMPTZ NOT NULL,
    closed_at     TIMESTAMPTZ,
    invoice_id    UUID        REFERENCES invoice (id) ON DELETE SET NULL,
    CONSTRAINT invoice_draft_closed_check CHECK ((status = 'OPEN') = (closed_at IS NULL))
);

CREATE INDEX invoice_draft_open_by_file ON invoice_draft (created_by, file_sha256) WHERE status = 'OPEN';

-- One AI explanation per invoice, written once and kept, so it is paid for only once.
CREATE TABLE invoice_explanation (
    invoice_id    UUID        PRIMARY KEY REFERENCES invoice (id) ON DELETE CASCADE,
    what_is_wrong TEXT        NOT NULL,
    likely_cause  TEXT        NOT NULL,
    what_to_do    TEXT        NOT NULL,
    model         TEXT        NOT NULL,
    created_by    TEXT        NOT NULL REFERENCES app_user (username),
    created_at    TIMESTAMPTZ NOT NULL
);

-- New audit actions. Checking the constraint only reads the existing rows, so the append-only trigger allows it.
ALTER TABLE audit_event DROP CONSTRAINT audit_event_action_check;
ALTER TABLE audit_event ADD CONSTRAINT audit_event_action_check CHECK (action IN (
    'INVOICE_UPLOADED', 'INVOICE_APPROVED', 'INVOICE_REJECTED', 'USER_CREATED', 'USER_DISABLED', 'LOGIN_FAILED',
    'INVOICE_EXPLAINED_BY_AI', 'PDF_READ_BY_AI', 'DRAFT_DISCARDED'));
