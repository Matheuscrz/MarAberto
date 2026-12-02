CREATE TABLE identity_outbox_events (
    id           UUID         PRIMARY KEY,
    event_type   VARCHAR(120) NOT NULL,
    payload      TEXT         NOT NULL,
    status       VARCHAR(20)  NOT NULL,
    attempts     INTEGER      NOT NULL DEFAULT 0,
    last_error   VARCHAR(200),
    claimed_at   TIMESTAMPTZ,
    occurred_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ
);

CREATE INDEX idx_identity_outbox_pending
    ON identity_outbox_events (occurred_at)
    WHERE status = 'PENDING';
