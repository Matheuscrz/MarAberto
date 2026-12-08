# Runbook — Rotação de Segredos

Nunca commite segredos no repositório. Todos os valores são injetados via `.env` fora do controle de versão ou cofre do ambiente.

## 1. Rotação de `CRYPTO_MASTER_KEY` (PII AES-256-GCM)

1. Gere uma nova chave de 32 bytes em Base64:
   ```bash
   openssl rand -base64 32
   ```
2. Atualize o ambiente mantendo a chave anterior em `previous-keys` para leitura retroativa:
   - `CRYPTO_KEY_ID=k2`
   - `CRYPTO_MASTER_KEY=<nova-chave>`
   - `MARABERTO_SECURITY_CRYPTO_PREVIOUS_KEYS_K1=<chave-antiga-k1>`
3. Reinicie o backend e valide o login e a leitura de registros existentes antes de remover a chave antiga após re-cifragem.

## 2. Rotação de `JWT_SECRET`

1. Gere novo segredo (`>= 32` bytes):
   ```bash
   openssl rand -base64 48
   ```
2. Atualize `JWT_SECRET` e reinicie o backend. Access tokens anteriores expiram imediatamente (TTL padrão 15 min) e operadores renovam via refresh token ou novo login.

## 3. Senhas de infraestrutura (`POSTGRES_PASSWORD`, `REDIS_PASSWORD`, `GARAGE_SECRET_KEY`, `RABBITMQ_PASSWORD`)

1. Atualize a senha no serviço alvo (`ALTER USER`, `redis.conf`/compose, Garage CLI).
2. Atualize o `.env` e reinicie `backend` via `docker compose -f docker-compose.prod.yml up -d`.
3. Confirme que nenhuma senha padrão de desenvolvimento foi reintroduzida (`SecuritySettingsConfiguration` bloqueia o boot em `prod` caso ocorra).
