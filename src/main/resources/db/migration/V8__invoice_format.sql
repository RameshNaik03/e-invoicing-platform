ALTER TABLE invoice
    ADD COLUMN invoice_format TEXT NOT NULL DEFAULT 'UNKNOWN'
        CHECK (invoice_format IN ('XRECHNUNG', 'ZUGFERD', 'OTHER', 'UNKNOWN'));

ALTER TABLE invoice ALTER COLUMN invoice_format DROP DEFAULT;
