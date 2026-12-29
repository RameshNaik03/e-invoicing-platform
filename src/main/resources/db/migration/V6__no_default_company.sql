-- From now on nothing is put into the default company silently: a row without a company is refused. Only then may
-- there be a second company.

ALTER TABLE app_user ALTER COLUMN company_id DROP DEFAULT;
ALTER TABLE invoice ALTER COLUMN company_id DROP DEFAULT;
ALTER TABLE invoice_draft ALTER COLUMN company_id DROP DEFAULT;
ALTER TABLE invoice_explanation ALTER COLUMN company_id DROP DEFAULT;
ALTER TABLE audit_event ALTER COLUMN company_id DROP DEFAULT;

-- An event without a company would be invisible to every admin, so only a failed login may have none.
ALTER TABLE audit_event ADD CONSTRAINT audit_event_company_check
    CHECK (company_id IS NOT NULL OR action = 'LOGIN_FAILED');

ALTER TABLE company DROP CONSTRAINT company_only_one_before_v6;
