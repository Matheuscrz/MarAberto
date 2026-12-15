-- Configuração de integração climática gerenciada pela TI (/admin) e cache por área de banho (RF30).
CREATE TABLE weather_integration_config (
    id                 SMALLINT PRIMARY KEY DEFAULT 1 CHECK (id = 1),
    enabled            BOOLEAN NOT NULL DEFAULT FALSE,
    provider           VARCHAR(32) NOT NULL DEFAULT 'OPENWEATHER'
                           CHECK (provider IN ('OPENWEATHER', 'GOOGLE_WEATHER')),
    encrypted_api_key  TEXT,
    cache_ttl_minutes  INTEGER NOT NULL DEFAULT 60 CHECK (cache_ttl_minutes BETWEEN 15 AND 720),
    daily_limit        INTEGER NOT NULL DEFAULT 900 CHECK (daily_limit BETWEEN 10 AND 10000),
    daily_calls_count  INTEGER NOT NULL DEFAULT 0 CHECK (daily_calls_count >= 0),
    quota_date         DATE NOT NULL DEFAULT CURRENT_DATE,
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_by         UUID
);

INSERT INTO weather_integration_config (id, enabled, provider, cache_ttl_minutes, daily_limit)
VALUES (1, FALSE, 'OPENWEATHER', 60, 900);

CREATE TABLE weather_cache (
    beach_id      UUID PRIMARY KEY REFERENCES beaches (id) ON DELETE CASCADE,
    provider      VARCHAR(32) NOT NULL,
    payload_json  JSONB NOT NULL,
    fetched_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at    TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_weather_cache_expires ON weather_cache (expires_at);
