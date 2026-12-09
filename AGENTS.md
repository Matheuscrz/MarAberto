# AGENTS.md — Contexto Operacional do Projeto MarAberto

> **Regra 0 (Higiene de Contexto):** Este arquivo deve permanecer **curto, direto e estritamente operacional**. **Não** registre histórico de entregas passadas, changelogs ou explicações longas aqui — todo histórico vai para `ai-memory`, especificações para `docs/Requirements.md` e `docs/Architecture.md`, e decisões para `docs/adr/`. **Use sempre o `ai-memory` já configurado no ambiente e acessível via cli** para persistir e consultar contexto contínuo de trabalho em vez de inflar este arquivo. Se o código divergir deste documento, **confie no código** e atualize ambos no mesmo PR.

## Visão Geral e Escopo (v1)

- **MarAberto** (`Praias-Seguras`): plataforma open source de segurança balnear multi-instalação (forks por estado). Ferramenta de apoio operacional; **não substitui o 193**.
- **Unidade territorial**: Área de banho (`BEACH`, `RIVER`, `DAM`, `LAGOON`) dividida em `beach_sectors` via importação KML/QGIS (ADR-016, ADR-021). Zero dado regional fixo no código.
- **Fora da v1**: aba `/mares` removida da navegação, do PWA e do app (rota redireciona para o mapa); `features/tides` e o módulo `tides` ficam inativos. RF03/RF31 voltam no **R2**, com provider validado.
- **App Mobile**: Aplicativo nativo em Flutter (`mobile/`) para público (banhista) e guarda-vidas (`LIFEGUARD`), com FCM, alarme nativo de SOS e sessão JWT cifrada no Android KeyStore. Capacitor foi descomissionado; `web/` atua exclusivamente como Web/PWA (inclusive `/gestao` e `/admin`).

## Stack e Arquitetura

- **Backend (`backend/`)**: Java 21, Spring Boot 3.3.13, **Spring Modulith 1.2.13** (ADR-011), Virtual Threads, Gradle, PostgreSQL 16 + PostGIS, Flyway (`ddl-auto: validate`, **próxima migration: `V41`**), Redis (opcional no boot, nunca fonte da verdade), RabbitMQ (opcional), S3 (Garage).
  - **Módulos (`com.maraberto.*`)**: `identity`, `region`, `beaches`, `operations`, `emergency`, `occurrences`, `safety`, `tides` (inativo), `content`, `occupancy`, `media`, `realtime`, `audit`, `analytics`, `shared`.
  - **Fronteira estrita**: Módulos importam apenas pacotes `api/` públicos de outros módulos (`ModularityTests`).
- **Frontend (`web/`)**: Vite 8, React 19, TypeScript 6, Tailwind 4, MapLibre GL + PMTiles, STOMP/WebSocket.
  - **Feature-Based (ADR-015)**: `app/`, `shared/`, `features/`. Importação cross-feature apenas via `index.ts` conforme regras do ESLint.

## Regras de Domínio e Telas (Estado Alvo)

- **Operacional (`/operador`)**:
  - **SOS**: Listas (fila aberta e em atendimento) ordenadas **do mais recente para o mais antigo** (`created_at DESC` / `acknowledged_at DESC`, empate por `id`) no backend **e reaplicadas no cliente** web/mobile (fila, atendimento e alerta). Permitir **encerrar atendimento no próprio card do SOS** com formulário enxuto (desfecho + relato), usando o mesmo `close` da ocorrência (`SosCallCloser`, ADR-013); a ficha completa continua para CIOSP/vítima.
  - **Plantão e Bases Móveis (ADR-028, substitui a ADR-025)**: O plantão pode ser aberto **sem estrutura** (posição do aparelho obrigatória, raio padrão no SOS) ou vinculado a um posto fixo/base móvel **ativa**. A base móvel é estrutura própria, cadastrada com nome e fotos, aparece no mapa enquanto ativa e **não é desativada ao encerrar o turno**. Base ativa **sem nenhum plantão aberto** além de `maraberto.operations.mobile-bases.idle-timeout` (padrão `PT24H`) é desativada automaticamente com motivo/auditoria e pode ser reativada (ADR-033). Lease renovado a cada 60 s (`PT15M` timeout), só com a aba visível.
  - **Ocorrências**: Paginação por cursor (`occurred_at DESC, number DESC`) e filtros de situação, CIOSP e período (`from`/`to`) aplicados no servidor; encerramento (`V20`) fecha o SOS na mesma transação.
- **Coordenação (`/gestao`)**:
  - **Home (Mapa de Situação - ADR-026)**: Mapa de tela cheia com camadas alternáveis **em memória** (`useState`, sem storage): guarda-vidas em plantão, postos/bases ativos, sinalizações vigentes, **áreas não mapeadas** (alertas de sinalização em triagem, ADR-029) e ocorrências ativas/CIOSP pendente. Todo pin e cada item da lista lateral são clicáveis (`flyTo` + ficha `StationSheet`/`SignalSheet`/`UnmappedSignalSheet`/`OccurrenceSheet`). Equipe consultada a cada 15 s; posição do plantão (ponto único, sem histórico) a cada 60 s. Se `beaches` estiver vazia, exibir convite para `/gestao/importar`.
  - **Equipe (`/gestao/equipe`)**: dados reais de `GET /api/v1/management/team` (`COORDINATOR`/`ADMIN`, `Cache-Control: no-store`), com posição/`stale`, lease e contadores do dia. Encerrar o plantão remove o guarda-vidas da lista e do mapa.
  - **Abas**: Analytics (`/gestao/analytics` — cobertura vs. demanda, mapas de calor em grade RF16, tempo de resposta SOS, ocorrências, histórico de bandeiras e curva de lotação via `/api/v1/management/analytics/**`), Importar mapa (`/gestao/importar`), Equipe, Postos (`/gestao/postos` — leitura e ativação/desativação de estruturas via `/api/v1/operations/stations`, com abas Ativos/Inativos/Todos, tipo, busca e paginação por cursor), CMS Aprender (`/gestao/aprender` — CRUD de vídeos YouTube e materiais de divulgação), Ocorrências e Triagem (`unmapped_signals`, com link para o ponto exato no Google Maps).
- **Administração (`/admin`)**:
  - **Usuários (ADR-027)**: CRUD sem exclusão física, ativação/desativação e reset gerando **senha temporária** com troca obrigatória (`must_change_password = true`) no primeiro login.
  - **Logs e Auditoria**: Tela pesquisável (`traceId`, ator, ação, período) sobre `audit_log` append-only.
- **Público (`/`)**:
  - **Ocupação (`occupancy`)**: Envio anônimo da posição do banhista após consentimento explícito na UI (1 amostra por janela de 15 min em memória, `k >= 5` para exibir nível).
  - **Mapa dinâmico**: Novas sinalizações e postos atualizam o mapa público já aberto sem reload.
  - **Aprender (`/aprender`)**: Exibe vídeos (facade `youtube-nocookie.com` sem iframe antes do clique) e informações cadastradas pela Coordenação.

## Convenções de Engenharia, Segurança e Qualidade

- **Consistência e Idempotência**: Zero _dual write_ — publicações assíncronas usam Transactional Outbox (`AFTER_COMMIT` + sweeper). Idempotência obrigatória via constraints `UNIQUE` / `client_request_id`.
- **Banco e Virtual Threads**: `FOR UPDATE SKIP LOCKED` em filas/jobs; `VIEW`s para leituras operacionais e `MATERIALIZED VIEW` (`REFRESH CONCURRENTLY`) para agregações de mapa; distâncias sempre em metros via `geography`. Evitar `synchronized` em I/O (preferir `ReentrantLock`).
- **Segurança & LGPD (ADR-012)**:
  - `@Sanitized` obrigatório em todo campo texto de DTO de request.
  - PII (CPF, dados de vítima) cifrado com AES-256-GCM + HMAC (`BlindIndexer`). **Nunca** gravar PII ou coordenadas de operador em logs, outbox, métricas ou `localStorage`/`sessionStorage`.
  - Access token só em memória; refresh em cookie `HttpOnly; Secure; SameSite=Strict`; errors em RFC 9457 (`application/problem+json`).
- **Observabilidade**: Logs estruturados com `traceId` (MDC/Micrometer). `/actuator/health` e `/actuator/info` públicos; demais `/actuator/**` exigem `ADMIN`; Swagger desligado em `prod`.
- **Frontend/MapLibre**: Nunca aplicar `transform`, `scale` ou `transition` no elemento raiz do marcador MapLibre (usar elemento filho). Overlays acessíveis via `useOverlay` (`<dialog open>`, `<output>`).
- **Git & Qualidade**: Commits em **pt-BR** (Conventional Commits); classes em inglês; **nunca commitar ou mesclar sem aval explícito**. Manter `./gradlew check`, `npm run lint` e `npm run build` verdes e zero issues críticas no SonarQube.

## Fluxo de Pull Requests (obrigatório)

- Trabalhe sempre em uma branch própria da issue/fatia; nunca direto na `developer` ou `main`.
- Abra PR da branch da issue para **`developer`** e acompanhe o CI.
- A PR **`developer` → `main`** é única e permanente: **não mesclar na `main` até o backlog estar concluído**. Sempre que houver entrega nova na `developer`, atualizar o título e a descrição dessa PR com tudo o que entrou (issues, ADRs, migrations, correções) e usar `Closes #<issue>` para as issues que serão fechadas na release.
- Nunca mesclar uma PR sem aval explícito do usuário.

## Economia de Memória nos Builds

- O desktop tem 16 GB compartilhados com o WSL: **não rodar builds pesados em paralelo**.
- Preferir validações focadas: `./gradlew compileJava compileTestJava`, `test --tests "Classe"`, `npm run lint`, `npm run build`, `flutter test test/arquivo_test.dart` e `dart analyze arquivo.dart`.
- No Gradle usar `--no-daemon --max-workers=1` (heap já limitado em `gradle.properties`/`org.gradle.jvmargs`); evitar `clean check` e builds Android completos sem necessidade.
- Rodar backend, web e mobile em sequência, nunca ao mesmo tempo.

## Backlog Ativo (Release v1 Concluída)

| Fatia  | Escopo                                                                                                                                               | Migrations               |
| :----- | :--------------------------------------------------------------------------------------------------------------------------------------------------- | :----------------------- |
| **12** | ✅ Atualização dinâmica de bandeiras/postos no mapa público + módulo `content` (CMS Aprender na gestão + tela `/aprender`)                           | `V26`                    |
| **13** | ✅ Usuários reais (senha temporária obrigatória), trilha de auditoria (ADR-027), bootstrap `admin`/`admin`, blacklist JWT + revalidação de `active`, AAD por coluna e MFA TOTP opcional | `V24`, `V25`, `V28`      |
| **14** | ✅ Coleta anônima de amostras de ocupação no mapa público + perfil RabbitMQ e Web Push (VAPID/FCM)                                                   | `V27`                    |
| **15** | ✅ Containers endurecidos (`nginx-unprivileged`, `HEALTHCHECK`, `limit_req`, HSTS), CI frontend, RNF18, ADR-030 (JWT HS256), testes k6 (`perf/k6/`) e docs (`backend/ARCHITECTURE.md`, `web/ARCHITECTURE.md`) | — |
| **v1.1.0** | ✅ App Flutter nativo (`mobile/`, ADR-031), descomissionamento do Capacitor, auditoria de segurança/performance pós-v1.1.0 (Boot 3.3.13, `V34`/`V35`, idempotência HTTP) | `V30`–`V35` |
| **v1.2.0** | 🚧 SOS rápido (<= 3 s) + feedback/refinamento via `clientRequestId` (ADR-001), precisão GPS na seleção, Foreground Service de plantão Android + iOS background, recalibração de ocupação com observação de campo (`V36`), pausa de polling em background e `FLAG_SECURE` | `V36` |

## Observabilidade (plano ativo)

- **Plano:** ai-memory (`notes/plano-observabilidade-sos-48.md`); **decisão:** ADR-032 (`docs/adr/032-observabilidade-sos-metricas-logs-correlacao.md`).
- `traceId` identifica cada requisição/job; `correlationId` identifica a operação do SOS e é propagado da abertura até o ACK (outbox → RabbitMQ → STOMP/Push).
- Logs JSON em canais `app`, `audit`, `security` e `sos`; métricas Micrometer/Prometheus. Retenção: **14 dias** para app/SOS e **30 dias** para auditoria/segurança.
- `/actuator/prometheus` é liberado sem JWT, mas o Nginx nunca projeta `/actuator`; a exposição é apenas pela rede interna. Porta de management separada é endurecimento futuro, não padrão.

## Onde Consultar Detalhes

- `docs/Requirements.md` e `docs/Architecture.md` — requisitos e arquitetura detalhada.
- `docs/adr/001`–`031` — decisões arquiteturais.
- `CHANGELOG.md` e `docs/security-audit/relatorio-auditoria-v1.1.0.md` — histórico de entregas e auditoria.
