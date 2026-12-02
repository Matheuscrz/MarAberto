CREATE TABLE mfa_trusted_devices (
    id                 UUID         PRIMARY KEY,
    user_id            UUID         NOT NULL REFERENCES operational_users(id) ON DELETE CASCADE,
    token_hash         VARCHAR(64)  NOT NULL UNIQUE,
    user_agent_summary VARCHAR(160),
    expires_at         TIMESTAMPTZ  NOT NULL,
    revoked_at         TIMESTAMPTZ,
    last_used_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_mfa_trusted_devices_user_active
    ON mfa_trusted_devices (user_id)
    WHERE revoked_at IS NULL;
