# Relatório Complementar — DAST (Burp Suite) e Análise de Dependências (CVE) — MarAberto v1.1.0

- **Data:** 2026-12-05
- **Versão auditada:** 1.1.0 (commit base `01b96f3`, branch `91-chore-refatoração-pós-v110-auditoria-de-segurança-performance-e-documentação`)
- **Escopo:** instância local em containers (`maraberto-web` :80 → nginx :8080, `maraberto-backend` :8080, PostgreSQL/PostGIS 16, Redis 7, RabbitMQ 3.13, Garage), código-fonte do backend (`backend/`), PWA (`web/`) e app Flutter (`mobile/`).
- **Natureza dos testes:** DAST manual assistido por **Burp Suite MCP** (`send_http1_request`) contra `127.0.0.1:80` (borda) e `127.0.0.1:8080` (backend), mais SAST dirigido e consulta à base **OSV** para as dependências reais empacotadas no fat jar.
- **Limites de escopo respeitados:** somente alvos locais; nenhum teste destrutivo (sem `DROP`, sem apagar dados de negócio, sem varredura de terceiros); contas de demonstração do seed de desenvolvimento.
- **Relação com o relatório anterior:** este documento é **complementar** a `relatorio-auditoria-v1.1.0.md`. Não substitui os achados já corrigidos; registra o que foi **revalidado em runtime**, o que é **novo** e a **dívida de dependências** identificada por CVE.

---

## 1. Sumário executivo

| Métrica | Resultado |
| :--- | :--- |
| Falhas críticas exploráveis na aplicação | **0** |
| Achados novos de severidade média | **4** (A-01, A-02, A-09, A-10) |
| Achados novos de severidade baixa | **4** (A-03, A-04, A-05, A-11) |
| Observações informativas | **3** (A-06, A-07, A-08) |
| Vetores do relatório anterior revalidados em runtime | **13 de 13 sem regressão** |
| Dependências com advisories (backend, 181 coordenadas) | **42 pacotes / 205 advisories** |
| Vulnerabilidades de produção no frontend | **1** (`dompurify`, alta) |

**Leitura de risco.** A superfície de aplicação está madura: RBAC, anti-IDOR, anti-SQLi, anti-XSS, CSRF/CORS, STOMP, upload, SSRF de push, XXE e PII resistiram a todos os testes. O risco residual está concentrado em dois eixos:

1. **Dívida de dependências** — o runtime embarca versões com advisories conhecidos e correções disponíveis (Tomcat 10.1.30, Spring 6.1.13, Spring Security 6.3.3, Jackson 2.17.2, Netty 4.1.113, async-http-client 2.10.4, BouncyCastle 1.78.1). A exploração depende de configuração/uso, mas a correção é de baixo custo e alto retorno.
2. **Controles de borda dependentes de topologia** — o limite de taxa por IP só funciona quando o Nginx enxerga o IP real do cliente; atrás de proxy TLS (ou no perfil de túnel) ele degrada para um balde global ou se torna contornável por cabeçalho.

---

## 2. Ambiente observado (runtime)

| Componente | Versão em execução |
| :--- | :--- |
| Java | Temurin 21.0.13.1+2 LTS |
| Nginx (não-root) | 1.29.8 |
| PostgreSQL / PostGIS | 16.4 / 3.4 |
| Redis | 7.4.12 |
| RabbitMQ | 3.13.7 |
| Garage (S3) | v2.4.1 |
| Imagens base declaradas | `eclipse-temurin:21-jre`, `nginxinc/nginx-unprivileged:1.29-alpine`, `postgis/postgis:16-3.4`, `redis:7`, `rabbitmq:3-management`, `dxflrs/garage:v2.4.1` |

Contas de teste (seed `IDENTITY_DEV_SEED=true`): `admin@maraberto.dev`, `coordenador@maraberto.dev`, `operador@maraberto.dev` / `demo1234`. A conta `admin/admin` (bootstrap) **não** autentica no ambiente atual.

---

## 3. Achados novos

### [MÉDIO] A-01 — Rate limit por IP depende da topologia de borda e é contornável por `X-Forwarded-For`/`CF-Connecting-IP`

**Evidência:**
- `web/nginx.conf` define `limit_req_zone $binary_remote_addr` e **não** configura `set_real_ip_from`/`real_ip_header`. Logo, `$binary_remote_addr` é o peer TCP imediato.
- `docker-compose.prod.yml` publica o `web` em `${WEB_PORT:-8080}:8080` e o HSTS é derivado de `X-Forwarded-Proto`, o que pressupõe um proxy TLS à frente. Nesse cenário **todos os clientes compartilham o IP do proxy**: a zona `api_auth` (10 r/m, burst 10) passa a ser um **balde global de ~10 req/min para a instalação inteira** — o login pode ficar indisponível sob uso legítimo, e o limite "por IP" deixa de existir.
- `web/nginx.tunnel.conf` usa `real_ip_header CF-Connecting-IP` com `set_real_ip_from` cobrindo `10/8`, `172.16/12`, `192.168/16`. Como o `web` continua publicado no host no perfil de túnel (`docker-compose.yml`), um cliente que alcance a porta publicada chega pelo gateway Docker (faixa privada, portanto confiável) e pode **rotacionar `CF-Connecting-IP`** para escapar do `api_auth`.
- Backend: `server.forward-headers-strategy=native` (Tomcat `RemoteIpValve`) confia em `X-Forwarded-For` de qualquer peer em faixa privada. Prova dinâmica em `:8080`:
  - 35 logins com **XFF fixo** → `30×401 + 5×429` (limite de 30/5 min por IP atuante).
  - 35 logins com **XFF variado** → `35×401` (limite por IP **integralmente contornado**).

**Impacto:** enfraquecimento de defesa em profundidade contra brute force/lockout e risco de indisponibilidade acidental de login em produção com proxy TLS. Não há bypass de autenticação por si só (lockout por conta e hash dummy continuam ativos).

**Recomendação:**
1. Em `nginx.conf`, declarar explicitamente a confiança: `set_real_ip_from <subnet do proxy/túnel>; real_ip_header X-Forwarded-For; real_ip_recursive on;` (ou `CF-Connecting-IP` no perfil de túnel) **e** restringir as faixas ao proxy real, não a toda faixa privada.
2. Em produção, **não publicar** a porta do `web` em todas as interfaces (usar `127.0.0.1:8080:8080` ou rede interna do compose), deixando apenas o proxy TLS exposto.
3. Estreitar `server.tomcat.remoteip.internal-proxies` para a sub-rede do Nginx, em vez do default (todas as faixas privadas).
4. Manter a nota documental de que `X-Forwarded-Proto` forjado só altera a emissão de HSTS (inócua sobre HTTP); o backend não deriva esquema/URL absoluta do header.

**Status:** recomendação de hardening (não explorável como bypass de autenticação na configuração atual de borda).

---

### [MÉDIO] A-02 — Indicador de ocupação pode ser manipulado e o limiar de anonimato (k ≥ 5) é contornável por rotação de token

**Evidência:**
- `OccupancyService.record` grava uma amostra por `blindIndexer.index(token)` e conta **tokens distintos**; não existe limite por IP específico para `/api/v1/occupancy/samples` (borda aplica apenas `api_general` 30 r/s).
- `maraberto.occupancy.minimum-sample=5`, `window=PT15M`, `retention=PT24H`.
- PoC em praia sem amostras na janela (`2cba80bd-…`, setor "Prainha"):
  - **Antes:** `{"status":"INSUFFICIENT","level":null}`
  - 6 requisições do **mesmo IP** com **tokens distintos** → `6×200`
  - **Depois:** `{"status":"ESTIMATE","level":"LOW"}` (setor também virou `ESTIMATE/LOW`)
- Na borda, 12 amostras com tokens distintos e `X-Forwarded-For` variado → `12×200`, sem `429`.

**Impacto:** integridade do indicador público (um atacante pode elevar/rebaixar a faixa e o público pode desistir de frequentar a praia) e enfraquecimento da garantia de privacidade: o "mínimo de 5 pessoas" vira "mínimo de 5 tokens", que são fabricáveis. Não há exposição de PII nem de coordenadas (a coordenada é descartada).

**Recomendação:**
1. Limite por IP dedicado ao endpoint de amostras (ex.: 1–2 amostras/min por IP) e/ou teto de tokens por IP por janela.
2. Contabilizar no máximo 1 amostra por token por setor/janela já existe; adicionar limite de contribuição por IP por setor.
3. Opcional: prova de trabalho leve ou atestação de dispositivo; no cliente, o `occupancy-sampler` já deduplica em memória.
4. Considerar exigir uma amostra "real" (ex.: token assinado de sessão anônima emitido pelo servidor) para o indicador.

**Status:** recomendação (business logic).

---

### [BAIXO] A-03 — Criação de ocorrência não exige plantão aberto nem escopo territorial efetivo

**Evidência:**
- `OccurrenceCommandService.create` valida apenas `isBeachInScope` quando a praia é resolvida.
- `V29__user_beach_scopes.sql`: usuário **sem linhas** na tabela tem visão irrestrita (por design, instalações de comando único). O seed atual tem `0` linhas de escopo.
- `grep` no módulo `occurrences`: **não há** verificação de `shift_sessions`.
- Teste dinâmico: `LIFEGUARD` criou ocorrência (`201`) nas **10 praias** conhecidas, sem plantão aberto. Contraste: mutações de zona de risco passaram a exigir plantão/escopo após a correção anterior.
- Sem vazamento: reutilizar `clientRequestId` de outro usuário retorna `404` (`occurrence-not-found`), sem ecoar dados.

**Impacto:** registro de ocorrência em praia alheia ou fora de serviço por conta autenticada; ruído operacional e possível confusão de indicadores. Não há disclosure nem escalada de privilégio.

**Recomendação:** para `LIFEGUARD` + `origin=FIELD_ATTENDED`, exigir plantão aberto (ou escopo explícito); manter `CBM_193`/`EXTERNAL_OTHER` por coordenação. Registrar no evento de auditoria a origem do escopo aplicado.

**Status:** recomendação (consistência do modelo de autorização).

---

### [BAIXO] A-04 — Parâmetro de query inválido retorna página HTML do Tomcat em vez de RFC 9457

**Evidência:**
- `GET /api/v1/admin/audit?entityType=' OR '1'='1` → `400` com `text/html` ("HTTP Status 400 – Bad Request", página do container).
- `GET /api/v1/admin/audit?q=' UNION SELECT 1--` → idem.
- `GET /api/v1/admin/audit?actorId='--` → `400` JSON `about:blank` (não o `ApiProblem` com `type` do domínio).
- Nenhum erro SQL é ecoado e não há injeção — a parametrização está correta.

**Impacto:** contrato de erro inconsistente (clientes que esperam `application/problem+json` quebram), fingerprint do container e vazamento de stack trace em cenários correlatos.

**Recomendação:** `@ControllerAdvice` para `MethodArgumentTypeMismatchException`/`ConversionFailedException`/`HttpMessageNotReadableException` produzindo `ApiProblem`; desabilitar a página de erro padrão do Tomcat / padronizar `/error`.

**Status:** recomendação.

---

### [BAIXO] A-05 — Respostas `429` sem `Retry-After` (nem headers de quota)

**Evidência:** `429` da borda (`api_auth`) e do backend chegam sem `Retry-After`; a borda não envia `X-RateLimit-*`.

**Impacto:** clientes legítimos não sabem quando tentar novamente; retry agressivo piora a contenção. Baixo impacto de segurança, relevante para operação e acessibilidade.

**Recomendação:** mapear `limit_req_status 429` para uma resposta com `Retry-After` (ou usar `error_page 429` com `add_header`) e incluir `Retry-After` nos `ProblemDetail` de rate limit do backend.

**Status:** recomendação.

---

### [INFORMATIVO] A-06 — `externalUrl` do CMS aceita URLs internas/privadas

**Evidência:** `http://127.0.0.1:8080/actuator/env` e `http://169.254.169.254/latest/meta-data/` são aceitos (`201`) no cadastro de conteúdo. O link é apenas renderizado ao usuário; **não há fetch server-side** (sem SSRF hoje). O padrão atual exige `^https?://`.

**Recomendação:** bloquear loopback/link-local/faixas privadas e nomes internos no backend (defesa em profundidade), pois qualquer funcionalidade futura de preview/metadados transformaria o campo em SSRF.

**Status:** informativo.

---

### [INFORMATIVO] A-07 — `DELETE /api/v1/auth/sessions/{id}` responde `204` para sessão de outro usuário

**Evidência:** `LIFEGUARD` enviando `DELETE` sobre ID de sessão do `ADMIN` recebe `204`, e a sessão permanece na lista (a operação é escopada por `userId`). **Não é IDOR** — é no-op silencioso.

**Recomendação:** retornar `404` para sessão inexistente/de outro usuário, para que o cliente detecte erro em vez de sucesso falso.

**Status:** informativo (semântica de API).

---

### [INFORMATIVO] A-08 — Compose de desenvolvimento publica o backend em `8080` e habilita seeds demo

**Evidência:** `docker-compose.yml` publica `8080:8080` e `IDENTITY_DEV_SEED`/`OPERATIONS_DEV_SEED` ficam ligados no dev. Produção possui guardas efetivas (`SecuritySettingsConfiguration.rejectDefaultCredentials` rejeita `DB_PASSWORD=maraberto`, `RABBITMQ_PASSWORD` `guest/maraberto` e `ADMIN_BOOTSTRAP_PASSWORD=admin` quando o bootstrap está ativo), e o perfil de túnel desliga os seeds por padrão.

**Recomendação:** documentar em `docker-compose.yml` que a porta `8080` é **apenas para desenvolvimento local** e nunca deve ser exposta; considerar bind em `127.0.0.1` por padrão.

**Status:** informativo.

---

### [MÉDIO] A-09 — `LIFEGUARD` sem plantão cadastra posto fixo em qualquer praia, e não consegue removê-lo

**Evidência:**
- `OperationStationController.create` → `StationService.createStation`: para `FIXED`, valida `isBeachInScope` (default aberto com `user_beach_scopes` vazio) e `requireActiveBeach`, mas **não** chama `authorizeStationMutation`/`ownedByOpenShift`.
- Em contrapartida, `PATCH /operations/stations/{kind}/{id}` e `PATCH .../position` chamam `authorizeStationMutation`, que para não privilegiados exige `ownedByOpenShift(...)`.
- Teste dinâmico (LIFEGUARD **sem plantão aberto**):
  - `POST /api/v1/operations/stations` (`kind=FIXED`, `beachId` de outra praia) → **201**;
  - `GET /api/v1/stations` (público) passa a listar "Audit Post" (19 itens);
  - `PATCH` de status no próprio posto → **403** `station-outside-shift`;
  - `PATCH .../position` em posto alheio → **403** `station-outside-shift`.
- Nome com `<script>` → `400` (sanitização OK, não é XSS).

**Impacto:** um operador autenticado (conta comprometida ou uso indevido) insere postos falsos no mapa público e não consegue desfazê-los pela API; a coordenação precisa intervir. Integridade do mapa operacional, sem disclosure.

**Recomendação:** aplicar a mesma autorização de mutação na criação de `FIXED` (exigir `ownedByOpenShift`/plantão aberto na praia) ou restringir a criação de `FIXED` a `COORDINATOR`/`ADMIN`, deixando `LIFEGUARD` criar apenas `MOBILE` da própria base.

**Status:** recomendação (inconsistência create × update).

---

### [MÉDIO] A-10 — `LIFEGUARD` sem plantão lança bandeira em qualquer praia

**Evidência:**
- `FlagService.launch`: para não privilegiados, rejeita apenas quando há **plantão aberto em outra praia** (`hasOpenShiftOutsideBeach`). Sem plantão algum, a condição não dispara.
- Teste dinâmico (LIFEGUARD sem plantão): `POST /operations/flags` com `beachId` de outra praia → **201** `PLACED`; `GET /api/v1/flags` (público) passa a exibir a bandeira; o próprio autor encerra com **200**. Com plantão aberto, a segunda abertura de turno retorna **409** (correto).
- Enum inválido/XSS → `400`; praia inexistente → `400`.

**Impacto:** informação de segurança pública (cor da bandeira) pode ser alterada por qualquer conta `LIFEGUARD` fora de serviço e em praia alheia — cenário de integridade operacional, não de confidencialidade. É o mesmo padrão do A-03/A-09, agora em dado exibido ao banhista.

**Recomendação:** para `LIFEGUARD`, exigir plantão aberto na praia-alvo (ou, no modo localização, que a posição esteja dentro do raio do plantão); manter `COORDINATOR`/`ADMIN` irrestritos. Registrar no evento de auditoria qual plantão autorizou o lançamento.

**Status:** recomendação (controle de plantão incompleto).

---

### [BAIXO] A-11 — Praia inexistente em `/api/v1/occupancy/beaches/{id}` gera `500` com JSON padrão do Spring

**Evidência:** `GET /api/v1/occupancy/beaches/<uuid aleatório>` → `500` `application/json` (`{"timestamp","status":500,"error":"Internal Server Error","path":...}`) e `ERROR` no log com `EmptyResultDataAccessException: Incorrect result size: expected 1, actual 0`. UUID malformado → `400` com o mesmo JSON padrão. Sem stack trace na resposta.

**Impacto:** exceção não tratada em endpoint anônimo (ruído de log/alerta, contrato quebrado, 500 em vez de 404). Não há vazamento nem DoS relevante.

**Recomendação:** trocar a consulta por `Optional`/`orElseThrow(BeachNotFound)`, mapear para `404` RFC 9457 e cobrir erros de conversão no handler global (junto com A-04).

**Status:** recomendação.

---

## 4. Dependências do backend — CVEs (OSV, 181 coordenadas)

Consulta por `groupId:artifactId:version` extraídos de `BOOT-INF/lib` do fat jar, com detalhamento por ID. **42 pacotes** retornaram findings (**205** advisories no total). A tabela prioriza o que é alcançável na aplicação.

| Pacote | Versão | Advisories (C/H/M/L) | Relevância no app | Correção sugerida |
| :--- | :--- | :--- | :--- | :--- |
| `tomcat-embed-core` | 10.1.30 | 8 / 16 / 8 / 5 | Alto (servidor HTTP). `CVE-2026-24880` (request smuggling) e `CVE-2025-53506` (DoS HTTP/2) dependem do caminho de proxy/HTTP2. `CVE-2025-24813` (partial PUT) exige DefaultServlet de escrita — **não habilitado** no embedded. | `10.1.62` (última da linha) |
| `spring-webmvc` / `spring-web` / `spring-core` | 6.1.13 | 1C / 3H / 11M / 2L | `CVE-2025-41249` (detecção de anotação → autorização indevida) é o mais relevante por uso de `@PreAuthorize`; `CVE-2026-47884` (XsltView) e `CVE-2026-41845` (JavaScriptUtils) **não se aplicam** (não usados). | Spring Framework ≥ 6.1.21 ou Boot 3.5.16 |
| `spring-security-web` | 6.3.3 | 2C / 0H / 2M | `CVE-2026-22732` (headers não escritos sob certas condições) e `CVE-2026-41706` (open redirect via `CookieRequestCache`) — **`CookieRequestCache` não é usado** no projeto; `CVE-2024-38821` é **WebFlux-only** (não aplicável). | 6.3.10 (ou 7.x) |
| `jackson-databind` | 2.17.2 | 0C / 5H / 7M | Bypasses de `PolymorphicTypeValidator` **não se aplicam** (sem default typing / `@JsonTypeInfo`, verificado). `CVE-2026-91777` (quadrático) e `CVE-2026-68497` (Duration/XMLGregorianCalendar) são DoS por payload — mitigados por limites de corpo, mas vale corrigir. | 2.17.3+ / 2.18+ |
| `netty-codec-http` / `netty-handler` | 4.1.113 | 1C / 10H / 12M / 1L | Usado por `async-http-client` (Web Push) e Lettuce (Redis). Destaques: `CVE-2026-42587` (bypass de `maxAllocation` no decompressor), `CVE-2026-75595` (SNI routing bypass). | `4.1.141.Final` |
| `async-http-client` | 2.10.4 | 2C / 5H / 7M | Via `web-push`. `CVE-2026-107282` (replay para outro host com credenciais) e `CVE-2026-45300` (cookie em redirect) são **mitigados** pelo `disableRedirectHandling()` já aplicado em `WebPushSender`. | `2.12.4` |
| `postgresql` (pgjdbc) | 42.7.4 | 0C / 3H / 0M | `CVE-2025-49146`/`CVE-2026-54291` (downgrade de channel binding) e `CVE-2026-42198` (SCRAM/PBKDF2 DoS). | `42.7.15` |
| `bcprov-jdk18on` | 1.78.1 | 2C / 2H / 1M | `CVE-2026-8763` (Name Constraints bypass) só importa se BC validar cadeias — o app usa primitivas (AES-GCM/HMAC), não validação de certificados; GOST não é usado. | `1.87` |
| `amqp-client` | 5.21.0 | 0C / 4H / 5M | `CVE-2026-63337` (Class.forName em JSON-RPC) e OOM/StackOverflow de frames — exigem broker/hostilidade ou payloads grandes; app publica eventos internos. | `5.38.0` |
| `spring-data-commons` | 3.3.4 | 0C / 1H / 2M | `CVE-2026-41716` (heap exhaustion por cache de property lookup) exige `Sort`/propriedades controladas pelo usuário; o app usa `Sort.by` com constantes. | 3.3.13 (via Boot) |
| `spring-data-keyvalue` | 3.3.4 | 0C / 0H / 1M | `CVE-2026-41719` (SpEL RCE em consultas de repositório com `Sort`) — **não aplicável**: Redis é usado via `RedisTemplate`, sem `@EnableRedisRepositories`. | via Boot |
| `logback-core` | 1.5.8 | 0C / 0H / 2M / 4L | Injeção de EL/JNDI exige controle da configuração de log — não é o caso. | `1.5.38` |
| `spring-boot` | 3.3.4 | — | Linha **3.3.x sem suporte OSS** (última: 3.3.13). | Planejar 3.5.16 (ou 4.x) |

**Plano mínimo sugerido (uma PR de dependências):** subir Boot para `3.3.13` imediatamente (patch da linha) e abrir épico para `3.5.16`; sobrepor `tomcat-embed-*` → `10.1.62`, `netty-*` → `4.1.141.Final`, `postgresql` → `42.7.15`, `bcprov-jdk18on` → `1.87`, `logback-*` → `1.5.38`, `jackson-*` → `2.17.3+`. Reexecutar `./gradlew clean check`, `ModularityTests` e a suíte k6.

**Não aplicáveis (verificado em código):** `spring-security` WebFlux (`CVE-2024-38821`), XsltView, JavaScriptUtils, Jackson default typing, `CookieRequestCache`, Spring Data Redis repositories, DefaultServlet PUT do Tomcat.

---

## 5. Dependências do frontend e mobile

| Item | Resultado |
| :--- | :--- |
| `dompurify` 3.4.17 | **Alta** (`GHSA`, bypass de `SAFE_FOR_TEMPLATES`). Correção `<3.4.18`. **Aplicabilidade baixa**: `sanitizeHtml` não configura `SAFE_FOR_TEMPLATES` e a função não é usada na renderização (não há `dangerouslySetInnerHTML`); o backend sanitiza. Ainda assim, atualizar. |
| `cross-spawn` 7.0.6 (crítica), `minimatch`, `tar`, `eslint`/`typescript-eslint` | **Apenas desenvolvimento** (`npm audit --omit=dev` retorna só `dompurify`). `cross-spawn` afeta Windows. |
| Flutter (`mobile/`, 104 dependências pub) | **0 findings** no OSV. |
| Configuração mobile | `allowBackup="false"`, `network_security_config.xml` com `cleartextTrafficPermitted="false"`, `API_BASE_URL` obrigatoriamente `https://` em release, JWT cifrado no Android KeyStore — **conforme**. |

---

## 6. Revalidação em runtime dos achados anteriores

| Vetor | Resultado observado | Status |
| :--- | :--- | :--- |
| JWT `alg: none`/`None`, payload alterado, `sub`→admin, expirado | `401` em todos | ✅ |
| RBAC `LIFEGUARD` → `/admin`, `/management`, `/actuator/metrics` | `403` | ✅ |
| CORS/CSRF: preflight e `Origin` maliciosa em `/refresh` e logout | `403` / sem ACAO | ✅ |
| IDOR de ocorrência entre `LIFEGUARD`s e `reveal` cross-scope | `404` | ✅ |
| Reuso de `clientRequestId` entre usuários | `404`, sem eco de dados | ✅ |
| `DELETE /operations/risk-zones/{id}` (correção anterior) | anon `401`, LIFE `403`, COORD `204` | ✅ |
| SQLi em filtros (`beforeNumber`, `status`, `q`, `action`, `lat/long`) | `400`/`200` vazio, sem erro SQL | ✅ |
| XSS/CMS: `<script>`, `javascript:`, `data:`, `file:` | `400` ou sanitizado | ✅ |
| XXE em import KML (`DOCTYPE`/entidades externas) | bloqueado (`400`) | ✅ |
| Upload: SVG/HTML/lixo base64, path traversal | `400`; PNG aceito e servido como `image/jpeg` + `nosniff` | ✅ |
| SSRF de push (`127.0.0.1`, `169.254.169.254`, `::1`, `metadata.google.internal`, portas) | `400` em todos | ✅ |
| STOMP: `CONNECT` sem JWT, `Origin` maliciosa, `SEND` a broker | handshake `101` (por design), `Origin` `403`, auth/allowlist efetivas | ✅ |
| Cache de respostas sensíveis | `no-store`/`no-cache` em `/me`, ocorrências, equipe, sessões, auditoria | ✅ |
| Headers/CSP (borda) | CSP completa, `nosniff`, `DENY`, COOP/CORP, HSTS sob HTTPS | ✅ |
| Service Worker / `localStorage` | sem cache de `/api/**` e áreas privadas; apenas preferências não sensíveis | ✅ |
| Guardas de produção (credenciais default, bootstrap) | rejeição de `maraberto`/`guest`/`admin` em `prod` | ✅ |
| SPA fallback (`/.env`, `/.git/config`, `/actuator/env`, `/v3/api-docs`) | devolve o shell HTML (não proxya), sem vazamento | ✅ |
| Rotação de refresh token | reuso dentro da janela de graça `PT10S` (`wasRotatedWithin`), por design | ✅ |
| Auditoria de revelação de PII | `PERSON_REVEALED` registrado (`actorId`, `entityId`, `traceId`); edição grava apenas nomes de campos | ✅ |

---

## 7. Matriz consolidada de testes DAST executados (Burp MCP)

| # | Cenário | Alvo | Resultado |
| :-- | :--- | :--- | :--- |
| 1 | Recon de borda e SPA fallback | `:80` | shell HTML; nenhum path sensível proxya |
| 2 | Actuator/Swagger direto no backend | `:8080` | `401` (exceto `health`/`info`) |
| 3 | Login com `identifier`/senha demo e `admin/admin` | `:80`/`:8080` | `200` demo; `401` bootstrap |
| 4 | Matriz RBAC 3 papéis × 6 famílias de rota | `:8080` | consistente com `SecurityConfig` |
| 5 | Forja de JWT (`alg`, payload, `sub`, exp) | `:8080` | `401` |
| 6 | MFA challenge inválido | `:8080` | `401` |
| 7 | CORS/CSRF em refresh, logout, `me` | `:8080` | `403`/sem ACAO |
| 8 | IDOR/BOLA em ocorrências, vítima, sessões, dispatch | `:8080` | `404`/`403`/no-op escopado |
| 9 | Rate limit borda (login e SOS) | `:80` | `429` após burst |
| 10 | Bypass de rate limit por `X-Forwarded-For` | `:8080` | **contornado** (A-01) |
| 11 | SQLi em 8 parâmetros | `:8080` | sem injeção |
| 12 | XSS/URL schemes no CMS | `:8080` | `400`/sanitizado |
| 13 | XXE e traversal em import KML | `:8080` | bloqueado |
| 14 | Upload malicioso e traversal de mídia | `:8080` | `400` |
| 15 | SSRF de Web Push | `:8080` | `400` |
| 16 | Host header forjado | `:80` | `200` default server, sem redirect absoluto |
| 17 | WebSocket/STOMP | `:80` | auth + allowlist |
| 18 | Reuso de refresh token | `:8080` | graça `PT10S` por design |
| 19 | Vazamento de conteúdo em rascunho | `:8080` | `404` |
| 20 | Mass assignment de PII / `responderId` | `:8080` | ignorado; PII mascarada |
| 21 | Invariante `SOS_CITIZEN` via `PATCH` | `:8080` | `400` |
| 22 | Poisoning de ocupação (tokens distintos) | `:80`/`:8080` | **INSUFFICIENT→ESTIMATE** (A-02) |
| 23 | Erro de tipo em query de auditoria | `:8080` | HTML do Tomcat (A-04) |
| 24 | `429` sem `Retry-After` | `:80` | ausente (A-05) |
| 25 | SOS anônimo: reuso de `clientRequestId` por outro cliente/IP | `:8080` | `201`, sem eco de coordenadas (sem vazamento) |
| 26 | Mídia: upload, leitura anônima, `ETag`/304, id aleatório | `:8080` | `201` / `200 nosniff immutable` / `304` / `404` |
| 27 | Upload com nome/XSS e enum inválido (flag/posto) | `:8080` | `400` |
| 28 | Posto fixo criado sem plantão e visível no mapa público | `:8080`/`/stations` | **`201` + público** (A-09) |
| 29 | Desativar/mover posto sem plantão | `:8080` | `403 station-outside-shift` (correto) |
| 30 | Bandeira lançada sem plantão em praia alheia | `:8080` | **`201` + pública** (A-10) |
| 31 | Turno: abrir, duplicar, posição/heartbeat, encerrar | `:8080` | `201`, `409`, `200`, `POST /current/close` |
| 32 | Dispensa/despacho por papel | `:8080` | COORD vê 10; LIFE/ADMIN 0 (escopo/atribuição, sem vazamento) |
| 33 | JWT com `jku` e assinatura vazia | `:8080` | `401` |
| 34 | Praia inexistente em ocupação / UUID malformado | `:8080` | `500` / `400` JSON padrão (A-11) |

---

## 8. Pendências e próximos passos

1. **Dependências:** PR de patch (Boot 3.3.13 + overrides da tabela da seção 4) e épico para 3.5.x; validar com `./gradlew clean check` e testes de contrato.
2. **Borda:** implementar `real_ip` restrito ao proxy, deixar de publicar `web` em todas as interfaces e estreitar `internal-proxies` do Tomcat (A-01). Validar em homologação com o proxy TLS real.
3. **Ocupação:** rate limit por IP e limite de contribuição por setor (A-02); adicionar caso k6 de abuso.
4. **Contrato de erro:** `@ControllerAdvice` para erros de conversão de parâmetros e `Retry-After` em 429 (A-04/A-05).
5. **Escopo de ocorrências:** decidir e implementar a exigência de plantão/escopo para `LIFEGUARD` (A-03), alinhando com a regra de zonas de risco. O mesmo ajuste cobre A-09 (criação de posto `FIXED`) e A-10 (lançamento de bandeira) — hoje o `LIFEGUARD` sem plantão passa em ambos.
6. **Contrato de erro (complemento):** `GET /api/v1/occupancy/beaches/{id}` inexistente deve retornar `404` RFC 9457 em vez de `500` (A-11).
7. **Não executado nesta rodada:** crawl autenticado com o scanner ativo do Burp, fuzzing extensivo de upload e teste de carga com o novo perfil. Recomendados para o próximo ciclo.
8. **Mobile (R2):** certificate pinning, `FLAG_SECURE` em telas de segredo MFA/PII e pausa de polling em background (já listados no relatório anterior).

---

## 9. Conclusão

A aplicação **não apresentou falha crítica explorável** nos testes dinâmicos realizados. As barreiras de autorização, validação de entrada, criptografia de PII e proteção de sessão se mantiveram íntegras, e as correções do ciclo anterior foram confirmadas em runtime. O risco residual é predominantemente de **manutenção** (CVEs com correção disponível), de **configuração de borda** (IP real/rate limit) e de **consistência do modelo de autorização** (plantão obrigatório aplicado a zonas de risco, mas ainda ausente em ocorrências, bandeiras e criação de postos), todos endereçáveis sem mudança de arquitetura.
