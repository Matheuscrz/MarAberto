-- Fallback compartilhado para blacklist JWT (jti e corte por usuário) quando o Redis está indisponível.
CREATE TABLE IF NOT EXISTS identity_revoked_tokens (
    jti VARCHAR(64) PRIMARY KEY,
    expires_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_identity_revoked_tokens_expires
    ON identity_revoked_tokens (expires_at);

CREATE TABLE IF NOT EXISTS identity_user_token_cutoffs (
    user_id UUID PRIMARY KEY,
    revoked_before TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_identity_user_token_cutoffs_expires
    ON identity_user_token_cutoffs (expires_at);
