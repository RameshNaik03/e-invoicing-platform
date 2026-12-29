-- Several companies on one server. Every user, invoice, draft, explanation and audit event belongs to exactly one.
-- Findings belong to a company through their invoice.

CREATE TABLE company (
    id         UUID        PRIMARY KEY,
    name       TEXT        NOT NULL CHECK (name = btrim(name) AND length(name) BETWEEN 1 AND 200),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- V6 removes this. Until then the columns below still have a default company, so anything that forgets the
    -- company would be stored with the wrong one if there were two.
    CONSTRAINT company_only_one_before_v6 CHECK (id = '00000000-0000-0000-0000-000000000001')
);

CREATE UNIQUE INDEX company_name_idx ON company (lower(name));

INSERT INTO company (id, name) VALUES ('00000000-0000-0000-0000-000000000001', 'Default Company');

-- Everything that exists so far goes to the default company, through the default value of the new column.
ALTER TABLE app_user
    ADD COLUMN company_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-000000000001' REFERENCES company (id),
    ADD CONSTRAINT app_user_company_key UNIQUE (company_id, username);

-- The keys with two columns make the database refuse an uploader or approver from another company. Old invoices
-- without an uploader stay as they are: a key with an empty column is not checked.
ALTER TABLE invoice
    ADD COLUMN company_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-000000000001' REFERENCES company (id),
    ADD CONSTRAINT invoice_company_key UNIQUE (company_id, id),
    ADD CONSTRAINT invoice_uploader_company_fkey
        FOREIGN KEY (company_id, uploaded_by) REFERENCES app_user (company_id, username),
    ADD CONSTRAINT invoice_decider_company_fkey
        FOREIGN KEY (company_id, decided_by) REFERENCES app_user (company_id, username);

-- The same file may be uploaded once in each company. Before, the refusal told one company what another one has.
ALTER TABLE invoice DROP CONSTRAINT invoice_file_sha256_key;
ALTER TABLE invoice ADD CONSTRAINT invoice_company_file_key UNIQUE (company_id, file_sha256);

CREATE INDEX invoice_company_uploaded_at_idx ON invoice (company_id, uploaded_at DESC);

ALTER TABLE invoice_draft
    ADD COLUMN company_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-000000000001' REFERENCES company (id),
    ADD CONSTRAINT invoice_draft_creator_company_fkey
        FOREIGN KEY (company_id, created_by) REFERENCES app_user (company_id, username),
    ADD CONSTRAINT invoice_draft_invoice_company_fkey
        FOREIGN KEY (company_id, invoice_id) REFERENCES invoice (company_id, id) ON DELETE SET NULL (invoice_id);

ALTER TABLE invoice_explanation
    ADD COLUMN company_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-000000000001' REFERENCES company (id),
    ADD CONSTRAINT invoice_explanation_creator_company_fkey
        FOREIGN KEY (company_id, created_by) REFERENCES app_user (company_id, username),
    ADD CONSTRAINT invoice_explanation_invoice_company_fkey
        FOREIGN KEY (company_id, invoice_id) REFERENCES invoice (company_id, id) ON DELETE CASCADE;

-- The append-only trigger refuses an UPDATE of old events, and it stays on. A default value fills them without one.
-- NULL is allowed: a failed login with a username that does not exist belongs to no company.
ALTER TABLE audit_event
    ADD COLUMN company_id UUID DEFAULT '00000000-0000-0000-0000-000000000001' REFERENCES company (id);

CREATE INDEX audit_event_company_idx ON audit_event (company_id, id DESC);
