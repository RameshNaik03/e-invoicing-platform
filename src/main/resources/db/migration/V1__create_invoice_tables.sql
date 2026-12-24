CREATE TABLE invoice (
    id             UUID PRIMARY KEY,
    invoice_number TEXT,
    seller_name    TEXT,
    seller_tax_id  TEXT,
    buyer_name     TEXT,
    issue_date     DATE,
    due_date       DATE,
    currency       TEXT,
    net_total      NUMERIC,
    vat_total      NUMERIC,
    gross_total    NUMERIC,
    status         TEXT        NOT NULL CHECK (status IN ('READY_FOR_APPROVAL', 'NEEDS_REVIEW')),
    file_sha256    TEXT        NOT NULL UNIQUE,
    original_file  BYTEA       NOT NULL,
    uploaded_at    TIMESTAMPTZ NOT NULL
);

CREATE INDEX invoice_number_idx ON invoice (invoice_number);
CREATE INDEX invoice_uploaded_at_idx ON invoice (uploaded_at DESC);

CREATE TABLE finding (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    invoice_id UUID NOT NULL REFERENCES invoice (id) ON DELETE CASCADE,
    code       TEXT NOT NULL,
    severity   TEXT NOT NULL CHECK (severity IN ('ERROR', 'WARNING')),
    message    TEXT NOT NULL
);

CREATE INDEX finding_invoice_idx ON finding (invoice_id);
