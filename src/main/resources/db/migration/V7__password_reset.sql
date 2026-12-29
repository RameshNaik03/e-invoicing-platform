-- When the password was last reset; NULL if never. A session remembers the value from its login, so a reset ends it.
ALTER TABLE app_user ADD COLUMN password_changed_at TIMESTAMPTZ;

-- One new audit action. Checking the constraint only reads the existing rows, so the append-only trigger allows it.
ALTER TABLE audit_event DROP CONSTRAINT audit_event_action_check;
ALTER TABLE audit_event ADD CONSTRAINT audit_event_action_check CHECK (action IN (
    'INVOICE_UPLOADED', 'INVOICE_APPROVED', 'INVOICE_REJECTED', 'USER_CREATED', 'USER_DISABLED', 'LOGIN_FAILED',
    'INVOICE_EXPLAINED_BY_AI', 'PDF_READ_BY_AI', 'DRAFT_DISCARDED', 'PASSWORD_RESET'));
