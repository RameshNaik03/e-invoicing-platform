-- What an amount should be and what the invoice says, for findings that compare two amounts. Older findings keep
-- NULL: the amounts are never read out of the message text.
ALTER TABLE finding
    ADD COLUMN expected_amount NUMERIC,
    ADD COLUMN actual_amount   NUMERIC,
    ADD CONSTRAINT finding_amounts_check CHECK ((expected_amount IS NULL) = (actual_amount IS NULL));
