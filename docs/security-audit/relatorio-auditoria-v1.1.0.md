# Relatório de Auditoria de Segurança e Performance — MarAberto v1.1.0

- **Escopo:** Backend Spring Boot (`backend/`), App Mobile Flutter (`mobile/`), borda Nginx (`web/nginx.conf`), Docker Compose (`docker-compose.prod.yml`), banco PostgreSQL/PostGIS e suíte de carga (`perf/k6/`).
- **Commit base auditado:** `01b96f3` (branch `91-chore-refatoração-pós-v110-auditoria-de-segurança-performance-e-documentação`).
- **Modelo de ameaças:**
  - **Ativos:** Credenciais/sessões JWT/MFA, PII cifrado de vítimas/operadores, integridade operacional (SOS, plantões, bandeiras, zonas de risco), disponibilidade do despacho em tempo real e armazenamento S3.
  - **Atores:** Cidadão anônimo, `LIFEGUARD` autenticado, `COORDINATOR` com escopo territorial (`user_beach_scopes`), `ADMIN`, atacante de rede/HTTP.
  - **Pontos de entrada:** REST API (`/api/v1/**`), WebSocket STOMP (`/ws`), upload de mídia (`/api/v1/media`), push FCM/Web Push, cliente mobile Android/Flutter.

---

## 1. Achados Confirmados e Corrigidos

### [ALTO] Bypass de desativação/sequestro de MFA via `POST /api/v1/auth/mfa/setup`
- **Evidência:** `MfaService.java`, `AuthController.java`, `OperationalUser.java`.
- **Causa raiz:** `MfaService.setup` aceitava qualquer operador autenticado sem verificar `user.isTotpEnabled()`, sobrescrevendo `totpSecret` e definindo `totpEnabled = false` sem exigir senha atual, código TOTP ou auditoria.
- **Correção aplicada:** `MfaService.setup` agora rejeita contas com MFA já ativo lançando `MfaAlreadyEnabledException` (`409 Conflict` em RFC 9457). `AuthController.disableMfa` também passou a revogar explicitamente o `jti` do bearer atual e limpar o cookie de dispositivo confiável.
- **Teste de regressão:** `MfaServiceSecurityTests.setupRejectsUserWhoAlreadyHasMfaEnabledWithoutDisablingIt`.

### [ALTO] Bomba de descompressão / OOM DoS em `ImageNormalizer`
- **Evidência:** `backend/src/main/java/com/maraberto/media/application/ImageNormalizer.java`.
- **Causa raiz:** `ImageIO.read(...)` decodificava toda a imagem na heap antes da validação de `MAX_SOURCE_PIXELS` (`40_000_000`).
- **Correção aplicada:** Leitura de dimensões do cabeçalho via `ImageIO.createImageInputStream` + `ImageReader.getWidth(0)` / `getHeight(0)` antes de `reader.read(0)`.
- **Teste de regressão:** `ImageNormalizerTests.rejectsDecompressionBombBeforeDecodingPixels`.

### [ALTO] IDOR / BOLA e falta de auditoria em `RiskZoneManagementController`
- **Evidência:** `RiskZoneManagementController.java`, `RiskZoneManagementService.java`, `RiskZoneManagementRepository.java`.
- **Causa raiz:** Qualquer `LIFEGUARD` (mesmo sem plantão) ou `COORDINATOR` fora de escopo podia alterar ou excluir (`DELETE /{id}`) zonas de risco de qualquer praia, sem auditoria.
- **Correção aplicada:** `DELETE /{id}` restrito a `COORDINATOR`/`ADMIN` (`@PreAuthorize`); mutações validam `user_beach_scopes` para `COORDINATOR` e plantão aberto (`shift_sessions`) para `LIFEGUARD`, com registro completo em `audit_log` (`RISK_ZONE_*`).
- **Teste de regressão:** `RiskZoneManagementServiceTests`.

### [ALTO — Mobile] `showWhenLocked="true"` global, ausência de `network_security_config.xml` e fallback HTTP em release
- **Evidência:** `mobile/android/app/src/main/AndroidManifest.xml`, `MainActivity.kt`, `mobile/lib/app/config.dart`, `api_client.dart`, `mobile/android/app/build.gradle.kts`.
- **Correção aplicada:**
  - Removidos `android:showWhenLocked="true"` e `android:turnScreenOn="true"` estáticos da `MainActivity`; visibilidade sobre tela de bloqueio agora é ativada dinamicamente apenas durante o alarme SOS (`alert`/`stop`).
  - Adicionado `mobile/android/app/src/main/res/xml/network_security_config.xml` (`cleartextTrafficPermitted="false"`, trust apenas em CAs do sistema).
  - `AppConfig.apiBaseUrl` e `ApiClient.resolveUri` agora exigem `https://` em `kReleaseMode`.
  - `build.gradle.kts` preparado para assinatura release via `android/key.properties` / variáveis de ambiente (`ANDROID_KEYSTORE_*`) e arquivos de keystore adicionados ao `mobile/.gitignore`.

### [MÉDIO] SSRF residual por redirecionamento HTTP em `WebPushSender` e ausência de timeouts / thread pinning
- **Evidência:** `WebPushSender.java`, `FcmAccessTokenProvider.java`, `FcmPushSender.java`, `S3StorageConfiguration.java`.
- **Correção aplicada:**
  - `WebPushSender` passou a executar o POST via Apache `CloseableHttpClient` com `disableRedirectHandling()`, bloqueando `3xx` e definindo timeouts (`5s` connect / `10s` socket).
  - `FcmAccessTokenProvider` trocou `synchronized` por `ReentrantLock` (eliminando carrier thread pinning em Virtual Threads) com timeouts HTTP explícitos (`5s` / `10s`).
  - `FcmPushSender` e `S3StorageConfiguration` receberam timeouts explícitos de conexão, leitura e chamada.

### [MÉDIO] SOS Cidadão: coordenadas `0.0` implícitas e rate limit dependente exclusivamente de Redis
- **Evidência:** `EmergencyCallController.java`, `SosRateLimiter.java`.
- **Correção aplicada:** `latitude` e `longitude` alterados para `@NotNull Double` (impedindo omissão virando `0.0`); `SosRateLimiter` recebeu balde local (`LocalTokenBucketRateLimiter`) em defesa em profundidade com o Redis.

### [MÉDIO] Recuperação de senha/MFA sem rate limit por IP e sem lock pessimista no token
- **Evidência:** `PasswordResetService.java`, `PasswordResetTokenRepository.java`.
- **Correção aplicada:** Adicionado `LoginIpRateLimiter` nos 4 fluxos públicos (`requestReset`, `confirmReset`, `requestMfaRecovery`, `confirmMfaRecovery`) e `@Lock(LockModeType.PESSIMISTIC_WRITE)` em `findByTokenHash`.

### [MÉDIO — Borda & Mobile] `X-Forwarded-Proto` sobrescrito em `web/nginx.conf`, validação de esquema em `launchUrl` e vazamentos no Flutter
- **Correção aplicada:**
  - `web/nginx.conf`: preservado `X-Forwarded-Proto` via `map $http_x_forwarded_proto $forwarded_proto` e adicionado `limit_req` em `/ws`.
  - `docker-compose.prod.yml`: adicionadas variáveis `RABBITMQ_HOST`/`USER`/`PASSWORD` no serviço `backend`.
  - `mobile/lib/features/learn/learn_page.dart`: validado esquema `http`/`https` em `_openExternal` e regex `^[a-zA-Z0-9_-]{11}$` para `youtubeId`.
  - `mobile/lib/core/notifications/push_service.dart`, `map_page.dart`, `sos_sheet.dart`, `sheets.dart`, `operator_api.dart`, `analysis_options.yaml`: corrigido vazamento de `StreamSubscription` em `onTokenRefresh`, adicionado `_mapController.dispose()`, checagens de `mounted`, `cacheWidth`/`cacheHeight` em `Image.network`, substituído `_base64` manual por `base64Encode` nativo e habilitadas regras `cancel_subscriptions` / `close_sinks`.

- **Endurecimentos complementares (A-01, A-02, A-04, A-05 e OSV):**
  - **A-01 (`real_ip` / XFF / túnel):** `web/nginx.conf` e `web/nginx.tunnel.conf` configurados com `set_real_ip_from` + `proxy_set_header X-Forwarded-For $remote_addr` (evitando repasse de XFF forjado); `docker-compose.tunnel.yml` remove a publicação externa da porta do `web` (`ports: !reset []`) impedindo spoof de `CF-Connecting-IP`; `application-prod.yml` restringe `server.tomcat.remoteip.internal-proxies` via `${TRUSTED_PROXY_REGEX:127\\.0\\.0\\.1|::1}`.
  - **A-02 (Rate limit em `/api/v1/occupancy/samples`):** criado `OccupancyRateLimiter` (balde local + Redis, padrão `3` amostras/IP a cada 15 min, abaixo do quórum `k >= 5`) + `OccupancyApiExceptionHandler` (`429` RFC 9457 com `Retry-After`) + `OccupancyRateLimiterTests`.
  - **A-04 (Erros de conversão em RFC 9457):** adicionado `GlobalParameterExceptionHandler` (`@Order(LOWEST_PRECEDENCE)`) e overrides de `handleTypeMismatch` / `handleMissingServletRequestParameter` em `AuditApiExceptionHandler`, eliminando respostas HTML do Tomcat.
  - **A-05 (`Retry-After` em `429`):** configurado `error_page 429 = @rate_limited` em `web/nginx.conf` e `web/nginx.tunnel.conf` devolvendo `application/problem+json` + `Retry-After: 60` + `Cache-Control: no-store`.
  - **A-03 / A-09 / A-10 (Plantão obrigatório para `LIFEGUARD`):** `StationService.createStation` (`FIXED`), `FlagService.launch` (praia mapeada e triagem) e `OccurrenceCommandService.createManual` agora exigem plantão aberto na praia-alvo para `LIFEGUARD` (`403 Forbidden` fora de plantão). Coberto por `SecurityAuditFixesIntegrationTests.a03a09a10a11BlocksLifeguardWithoutOpenShiftAndReturnsRfc9457ForOccupancy`.
  - **A-11 (Ocupação RFC 9457 para praia inexistente / UUID malformado):** `OccupancyRepository.findAreaSquareMeters` evita `EmptyResultDataAccessException`, `OccupancyService.occupancy` lança `OccupancyBeachNotFoundException` (`404` `application/problem+json`) e `OccupancyApiExceptionHandler` trata `TypeMismatchException` (`400` `application/problem+json`).
  - **Dependências OSV (`backend/build.gradle` + `gradle.lockfile`):** Spring Boot `3.3.4` → `3.3.13`, Spring Framework `6.1.21` (CVE-2025-41249), Spring Security `6.3.10` (CVE-2026-22732), Tomcat `10.1.62`, Netty `4.1.141.Final`, PostgreSQL `42.7.15`, BouncyCastle `1.87`, Logback `1.5.38`, Jackson `2.17.3`.

---

## 2. Melhorias de Performance & Estabilidade Aplicadas

- **Migration `V34__performance_indexes.sql`:**
  - `idx_flag_updates_set_by_created` em `flag_updates (set_by, created_at DESC)` — elimina seq scan repetido no polling de 15 s do `/gestao/equipe`.
  - `idx_shift_open_last_position` (GiST parcial) em `shift_sessions (last_position) WHERE ended_at IS NULL AND last_position IS NOT NULL` — acelera `ST_DWithin` para plantões livres (ADR-028).
- **`ManagementTeamService.TEAM_SQL`:** curto-circuito no `LEFT JOIN LATERAL` de `ST_Contains(ab.boundary, ...)` quando `p.beach_id` ou `sector.beach_id` já foi resolvido.
- **HikariCP, Scheduling Pool e Outbox:** configurados `hikari.maximum-pool-size=25`, `connection-timeout=5000ms`, `spring.task.scheduling.pool.size=4`, `concurrency`/`prefetch` no RabbitMQ e `Semaphore(16)` no dispatch imediato do `EmergencyOutboxPublisher`.
- **Redis & Memória:** `TokenRevocationService.isRevoked` consolidado em 1 chamada `multiGet` (metade dos round-trips Redis por requisição); `LocalTokenBucketRateLimiter` protegido com `volatile` e teto rígido anti-OOM; `WebSocketConfig` com heartbeat (`15s`) e limites de buffer/payload.
- **Suíte k6 expandida:** novos scripts `perf/k6/sos-spike-ws.js` e `perf/k6/geospatial-gist.js`.

---

## 3. Fronteiras Revisadas Sem Achados (Evidência)

- **RBAC `/api/v1/management/**` e `/api/v1/admin/**`:** dupla barreira (`SecurityConfig` + `@PreAuthorize` em todos os controllers). `LIFEGUARD` não alcança rotas administrativas ou de gestão.
- **STOMP (`StompAuthenticationInterceptor` + `JwtAccessTokenVerifier`):** exige JWT válido no `CONNECT`, consulta revogação/papel ativo/`mustChangePassword`, impõe allowlist em `SUBSCRIBE` e bloqueia `SEND` para `/topic`, `/queue`, `/user`.
- **Pendências pré-v1 verificadas e confirmadas como corrigidas:** `OperationStationController.move` IDOR, `FlagService.close` IDOR, `/api/v1/tides/**` removido de `permitAll`, XXE desabilitado em `KmlFeatureReader`, cookies `__Secure-` com `SameSite=Strict` e rotação com revogação de família.
- **Armazenamento local Flutter:** sessão cifrada com AES-256-GCM no Android KeyStore (`SecureSessionStore`), `allowBackup="false"`, zero `print`/`debugPrint` com tokens/PII, `google-services.json` fora do Git.
- **WebSocket/STOMP no app Flutter:** não aplicável à stack atual do `mobile/` (o app utiliza REST polling + FCM apenas como gatilho de reload autenticado).

---

## 4. Evidências DAST Executadas ao Vivo (Burp Suite MCP)

Testes dinâmicos controlados executados via **Burp Suite MCP** (`send_http1_request`) contra a instância local (`127.0.0.1:8080` e borda Nginx `127.0.0.1:80`):

| Cenário de Ataque Simulado | Alvo | Resultado Observado | Status |
| :--- | :--- | :--- | :--- |
| Exposição Swagger / OpenAPI sem auth | `GET /v3/api-docs` | `401 Unauthorized` (RFC 9457) | ✅ Bloqueado |
| Exposição Actuator sensível sem auth | `GET /actuator/env` | `401 Unauthorized` (RFC 9457) | ✅ Bloqueado |
| WebSocket Hijacking (Origin forjada) | `GET /ws` (`Origin: https://evil.example`) | `403 Forbidden` | ✅ Bloqueado |
| JWT `alg: none` com `role: ADMIN` forjado | `GET /api/v1/auth/me` | `401 Unauthorized` | ✅ Bloqueado |
| Enumeração de usuário no login | `POST /api/v1/auth/login` (inexistente vs existente) | `401` idêntico (`invalid-credentials`), `no-store` | ✅ Protegido |
| Brute Force na borda Nginx (`api_auth`) | 12x `POST /api/v1/auth/login` em `:80` | Req 1–11 `401`, Req 12 `429 Too Many Requests` | ✅ Bloqueado |
| Escalação de privilégio `LIFEGUARD` -> Gestão | `GET /api/v1/management/team` | `403 Forbidden` (`forbidden`) | ✅ Bloqueado |
| Escalação de privilégio `LIFEGUARD` -> Admin | `GET /api/v1/admin/users` | `403 Forbidden` (`forbidden`) | ✅ Bloqueado |
| Escalação de privilégio `LIFEGUARD` -> Actuator | `GET /actuator/metrics` | `403 Forbidden` (`forbidden`) | ✅ Bloqueado |
| CSRF em Refresh Token (`Origin` externa) | `POST /api/v1/auth/refresh` (`Origin: evil.example`) | `403 Forbidden` (`origin-not-allowed`) | ✅ Bloqueado |
| Replay de JWT após `POST /api/v1/auth/logout` | `GET /api/v1/auth/me` com mesmo Bearer | `401 Unauthorized` (blacklist `jti`) | ✅ Bloqueado |
| Replay de Refresh Token após logout | `POST /api/v1/auth/refresh` com cookie revogado | `401 Unauthorized` (`invalid-refresh-token`) | ✅ Bloqueado |
| SQLi / XSS em SOS (`clientRequestId`) | `POST /api/v1/emergency-calls` (`' OR 1=1--`) | `400 Bad Request` (`@Pattern` + `@Sanitized`) | ✅ Bloqueado |
| Upload de mídia maliciosa (SVG XSS) | `POST /api/v1/media` (sem auth e com `LIFEGUARD`) | `401` sem auth; `400` com payload SVG | ✅ Bloqueado |
| Headers de borda (sem duplicidade) | Nginx `:80` -> `/api/v1/...` | `nosniff`, `DENY`, `no-referrer`, `COOP`, `CORP`, `CSP` | ✅ Conforme |

---

## 5. Itens Pendentes para Próximo Ciclo (`needs-validation`)

1. **Revalidação após rebuild dos contêineres com o novo código desta branch (`prod,rabbit`):**
   - Confirmar em runtime `POST /api/v1/auth/mfa/setup` retornando `409 Conflict` em conta com MFA ativo (já coberto por teste automatizado `MfaServiceSecurityTests`).
   - Confirmar `DELETE /api/v1/operations/risk-zones/{id}` retornando `403` para `LIFEGUARD` e `COORDINATOR` fora de escopo (já coberto por `RiskZoneManagementServiceTests`).
2. **Execução dos novos scripts k6 e `EXPLAIN ANALYZE` em base volumosa:**
   - Rodar `perf/k6/sos-spike-ws.js` e `perf/k6/geospatial-gist.js` contra homologação com `prod,rabbit` e validar métricas via `/actuator/metrics`.
3. **Endurecimentos futuros de mobile (R2 / pré-Play Store):**
   - Certificate Pinning (SPKI) específico do domínio de produção no `network_security_config.xml`.
   - `FLAG_SECURE` em telas de exibição de segredo MFA e revelação de PII de vítima, e `EXTRA_IS_SENSITIVE` ao copiar códigos MFA para a área de transferência.
   - Pausar polling de `PublicMapController` e `OccurrencesPage` quando em background (`WidgetsBindingObserver`) ou aba inativa.
