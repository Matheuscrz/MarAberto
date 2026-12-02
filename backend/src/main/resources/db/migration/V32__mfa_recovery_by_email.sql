ALTER TABLE password_reset_tokens
    ADD COLUMN purpose VARCHAR(32) NOT NULL DEFAULT 'PASSWORD_RESET';

DROP INDEX IF EXISTS idx_password_reset_tokens_user_active;

CREATE INDEX idx_password_reset_tokens_user_active
    ON password_reset_tokens (user_id, purpose)
    WHERE used_at IS NULL;
