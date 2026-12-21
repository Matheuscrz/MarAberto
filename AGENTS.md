# AGENTS.md — Contexto Operacional do Projeto MarAberto

> **Regra 0 (Higiene de Contexto):** Este arquivo deve permanecer **curto, direto e estritamente operacional**. **Não** registre histórico de entregas passadas, changelogs ou `.md` auxiliares (`PLAN.md`, `TODO.md`, `NOTES.md`). Todo histórico vai para `ai-memory` ou `CHANGELOG.md`, especificações para `docs/Requirements.md` e `docs/Architecture.md`, e decisões para `docs/adr/`. Se o código divergir deste documento, **confie no código** e atualize ambos no mesmo PR.

---

## 1. Memória, Grafo, Economia de Tokens & Ferramentas

1. **Memória Persistente (`ai-memory`):** Fonte única de verdade entre sessões e agentes (Claude, Codex, OpenCode, AGY).
   - **Início da sessão:** Consulte o `ai-memory` antes de agir para recuperar contexto, issue ativa, mini plano e decisões recentes (ex.: `notes/plano-observabilidade-sos-48.md`).
   - **Antes de codar:** Registre um **mini plano enxuto** (objetivo, arquivos afetados, critérios de aceite) no `ai-memory` vinculado à issue.
   - **Checkpoint / Pausa / Decisão:** Atualize o `ai-memory` ao concluir etapas, tomar decisões ou pausar (feito, pendente, próximos passos).
   - Nunca use `context-mode` ou `graphify` como substituto do `ai-memory`.
2. **Grafo de Código (`graphify` em `graphify-out/`):**
   - Já existe grafo AST local em `graphify-out/` (`graph.json`, `GRAPH_REPORT.md`). Consulte `graphify-out/GRAPH_REPORT.md` ou use `graphify path "A" "B"` **antes de refatorações grandes, mudanças cross-module ou exploração de código desconhecido**.
   - Se precisar atualizar após grandes mudanças estruturais, rode **sempre com `--code-only`** (`graphify . --code-only`) para indexar localmente via tree-sitter sem chave de API nem processos em background.
3. **Economia de Contexto (`context-mode`):**
   - Nunca despeje logs completos no chat (`grep`, `tail -n 30`, `ERROR`/`WARN`). Leia arquivos seletivamente (`offset`/`limit`, `grep`).
   - Quando a saída de um comando/log/build ultrapassar **~10 KB**, roteie pelo MCP **`context-mode`** (sandbox + SQLite FTS5) em vez de jogar o texto bruto na janela de contexto.
4. **Minimalismo e Disciplina de Fluxo:**
   - Em features não triviais, clarifique requisitos ambíguos e valide o mini plano antes de implementar.
   - Reaproveite helpers, DTOs e padrões existentes do repositório; evite abstrações especulativas e novas dependências desnecessárias.
5. **Auditoria de Segurança (`security-audit` + `pentest-assistant`):**
   - Em PRs ou alterações que toquem autenticação, RBAC, upload, validação de entrada, criptografia ou endpoints públicos, acione a skill **`security-audit`** em modo **focused review** (SAST orientado por LLM).
   - Quando houver teste dinâmico (DAST), combine os achados com **`pentest-assistant`** + Burp Suite MCP.
   - **Nunca** dispare auditoria completa multifase do repositório inteiro sem pedido explícito do usuário.

---

## 2. Visão Geral, Stack e Arquitetura

- **MarAberto** (`Praias-Seguras`): plataforma open source de segurança balnear multi-instalação (forks por estado). Ferramenta de apoio operacional; **não substitui o 193**.
- **Unidade territorial:** Área de banho (`BEACH`, `RIVER`, `DAM`, `LAGOON`) dividida em `beach_sectors` via importação KML/QGIS (ADR-016, ADR-021). Zero dado regional fixo no código.
- **Fora da v1:** Rota `/mares` redireciona para o mapa; `features/tides` e módulo `tides` permanecem inativos até o **R2** (RF03/RF31).
- **Backend (`backend/`):** Java 21, Spring Boot 3.3.13, **Spring Modulith 1.2.13** (ADR-011), Virtual Threads, Gradle, PostgreSQL 16 + PostGIS, Flyway (`ddl-auto: validate`, **próxima migration: `V41`**), Redis (opcional no boot, nunca fonte da verdade), RabbitMQ (opcional), S3 (Garage).
  - **Módulos (`com.maraberto.*`):** `identity`, `region`, `beaches`, `operations`, `emergency`, `occurrences`, `safety`, `tides` (inativo), `content`, `occupancy`, `media`, `realtime`, `audit`, `analytics`, `shared`.
  - **Fronteira estrita:** Módulos importam apenas pacotes `api/` públicos de outros módulos (`ModularityTests`).
- **Frontend (`web/`):** Vite 8, React 19, TypeScript 6, Tailwind 4, MapLibre GL + PMTiles, STOMP/WebSocket. Web/PWA exclusivo (inclui `/gestao` e `/admin`). Feature-Based (ADR-015): `app/`, `shared/`, `features/` (cross-feature apenas via `index.ts`).
- **Mobile (`mobile/`):** App nativo Flutter (ADR-031; Capacitor descomissionado) para público e `LIFEGUARD`, com FCM, alarme nativo de SOS e sessão JWT cifrada no Android KeyStore.

---

## 3. Regras de Domínio e Telas (Estado Alvo)

- **Operacional (`/operador`):**
  - **SOS:** Filas (aberta e em atendimento) ordenadas do mais recente para o mais antigo (`created_at DESC` / `acknowledged_at DESC`, empate por `id`) no backend **e reaplicadas no cliente** web/mobile (fila, atendimento e alerta). Permitir encerrar atendimento no próprio card do SOS com formulário enxuto (desfecho + relato) via `SosCallCloser` (ADR-013); ficha completa continua para CIOSP/vítima.
  - **Plantão e Bases Móveis (ADR-028, substitui ADR-025):** Plantão abre **sem estrutura** (posição do aparelho obrigatória, raio padrão no SOS) ou vinculado a posto fixo/base móvel **ativa**. Base móvel é estrutura própria (nome e fotos), aparece no mapa enquanto ativa e **não desativa ao encerrar o turno**. Base ativa sem plantão aberto além de `maraberto.operations.mobile-bases.idle-timeout` (padrão `PT24H`) desativa automaticamente com auditoria e pode ser reativada (ADR-033). Lease renovado a cada 60 s (`PT15M` timeout), só com aba visível.
  - **Ocorrências:** Paginação por cursor (`occurred_at DESC, number DESC`) e filtros (situação, CIOSP, `from`/`to`) no servidor; encerramento (`V20`) fecha o SOS na mesma transação.
- **Coordenação (`/gestao`):**
  - **Home (Mapa de Situação - ADR-026):** Tela cheia com camadas alternáveis **em memória** (`useState`, sem storage): guarda-vidas em plantão, postos/bases ativos, sinalizações vigentes, **áreas não mapeadas** (ADR-029) e ocorrências ativas/CIOSP pendente. Pins e lista lateral clicáveis (`flyTo` + `StationSheet`/`SignalSheet`/`UnmappedSignalSheet`/`OccurrenceSheet`). Equipe a cada 15 s; posição do plantão (ponto único, sem histórico) a cada 60 s. Se `beaches` vazia, exibir convite para `/gestao/importar`.
  - **Equipe (`/gestao/equipe`):** Dados reais de `GET /api/v1/management/team` (`COORDINATOR`/`ADMIN`, `Cache-Control: no-store`), com posição/`stale`, lease e contadores do dia. Encerrar plantão remove o guarda-vidas da lista e do mapa.
  - **Abas:** Analytics (`/gestao/analytics` — cobertura vs. demanda, mapas de calor RF16, tempo de resposta SOS, ocorrências, histórico de bandeiras e curva de lotação via `/api/v1/management/analytics/**`), Importar mapa (`/gestao/importar`), Equipe, Postos (`/gestao/postos` — `/api/v1/operations/stations`, abas Ativos/Inativos/Todos, tipo, busca e cursor), CMS Aprender (`/gestao/aprender` — CRUD YouTube e materiais), Ocorrências e Triagem (`unmapped_signals` + link Google Maps).
- **Administração (`/admin`):**
  - **Usuários (ADR-027):** CRUD sem exclusão física, ativação/desativação e reset gerando **senha temporária** com troca obrigatória (`must_change_password = true`) no primeiro login.
  - **Logs e Auditoria:** Tela pesquisável (`traceId`, ator, ação, período) sobre `audit_log` append-only.
- **Público (`/`):**
  - **Ocupação (`occupancy`):** Envio anônimo após consentimento explícito na UI (1 amostra/15 min em memória, `k >= 5` para exibir nível).
  - **Mapa dinâmico & Aprender (`/aprender`):** Bandeiras e postos atualizam sem reload; vídeos via facade `youtube-nocookie.com` (sem iframe antes do clique).
- **Escopo Ativo (`v1.2.0`):** SOS rápido (`<= 3 s`) + feedback/refinamento via `clientRequestId` (ADR-001), precisão GPS na seleção, Foreground Service de plantão Android + iOS background, recalibração de ocupação com observação de campo (`V36`), pausa de polling em background e `FLAG_SECURE`.

---

## 4. Convenções de Engenharia, Segurança e Observabilidade

- **Consistência e Banco:** Zero _dual write_ — eventos assíncronos usam Transactional Outbox (`AFTER_COMMIT` + sweeper). Idempotência via `UNIQUE` / `client_request_id`. Filas/jobs com `FOR UPDATE SKIP LOCKED`; `VIEW`s para leituras operacionais e `MATERIALIZED VIEW` (`REFRESH CONCURRENTLY`) para agregações de mapa; distâncias em metros via `geography`. Evitar `synchronized` em I/O (usar `ReentrantLock`).
- **Segurança & LGPD (ADR-012 / ADR-030):**
  - `@Sanitized` obrigatório em todo campo texto de DTO de request.
  - PII (CPF, dados de vítima) cifrado com AES-256-GCM + HMAC (`BlindIndexer`). **Nunca** gravar PII ou coordenadas de operador em logs, outbox, métricas ou `localStorage`/`sessionStorage`.
  - Access token só em memória; refresh em cookie `HttpOnly; Secure; SameSite=Strict`; erros em RFC 9457 (`application/problem+json`).
  - Containers endurecidos (`nginx-unprivileged`, non-root, `HEALTHCHECK`, `limit_req`, HSTS).
- **Observabilidade (ADR-032):** Logs JSON (`app`, `audit`, `security`, `sos`) com `traceId` (requisição/job) e `correlationId` (operação SOS até ACK: outbox → RabbitMQ → STOMP/Push). Retenção: **14 dias** (app/SOS) e **30 dias** (auditoria/segurança). `/actuator/health`, `/actuator/info` e `/actuator/prometheus` (apenas rede interna, nunca exposto pelo Nginx) são públicos; demais `/actuator/**` exigem `ADMIN`; Swagger desligado em `prod`.
- **Frontend/MapLibre:** Nunca aplicar `transform`, `scale` ou `transition` no elemento raiz do marcador MapLibre (usar elemento filho). Overlays acessíveis via `useOverlay` (`<dialog open>`, `<output>`).

---

## 5. Economia de Memória e Limites de Recursos (16 GB + WSL)

O host possui **16 GB de RAM compartilhados com o WSL**, rodando simultaneamente Docker, Java/Gradle, Node e Flutter.

1. **Zero builds paralelos:** Nunca execute `./gradlew`, `npm run build` e `flutter` ao mesmo tempo. Rode backend, web e mobile **em sequência** e encerre dev servers/containers temporários ao concluir.
2. **Validações focadas:** Prefira `./gradlew compileJava compileTestJava`, `./gradlew test --tests "Classe"`, `npm run lint`, `npm run build`, `flutter test test/arquivo_test.dart` e `dart analyze arquivo.dart`. Evite `clean check` e builds Android completos sem necessidade.
3. **Tetos por stack (obrigatório em configs locais e scripts):**

- **Gradle (`gradle.properties` + CLI):** Use `--no-daemon --max-workers=1`. Mantenha `-Xmx1024m -XX:MaxMetaspaceSize=384m` e `org.gradle.parallel=false`.
- **Node (`web/package.json`):** Limite heap via `NODE_OPTIONS="--max-old-space-size=1024"` (ou `1536` em build) e limite workers de teste (`--maxWorkers=2` / `maxThreads=2`).
- **Flutter (`mobile/`):** Limite heap via `DART_VM_OPTIONS="--old_gen_heap_size=1024"`.
- **Docker Compose (dev):** Todo serviço local deve declarar `mem_limit` (ex.: `256m`–`512m` para Postgres/Redis/RabbitMQ/Garage; `512m`–`1g` para app) e `cpus`. Nunca suba containers sem limite de memória.

---

## 6. Segurança de Dependências e Imagens (CVE Gate)

Popularidade não garante segurança (ex.: CVEs críticos em Nginx e Axios). **Toda** biblioteca (`build.gradle`, `package.json`, `pubspec.yaml`), GitHub Action ou imagem Docker deve ser auditada **antes** de ser adicionada ou atualizada:

1. **Pinning obrigatório:** Versão exata no Gradle (nunca `+`/`latest`), lockfiles sincronizados (`package-lock.json`, `pubspec.lock`) e imagens Docker com tag imutável específica (preferencialmente `@sha256:...`, nunca `latest`).
2. **Auditoria pré-commit:**

- **Java:** `osv-scanner --lockfile backend/gradle.lockfile` ou `./gradlew dependencyCheckAnalyze`.
- **Node:** `npm audit --audit-level=high` e `osv-scanner --lockfile web/package-lock.json`.
- **Flutter/Dart:** `osv-scanner --lockfile mobile/pubspec.lock`.
- **Docker:** `trivy image --severity HIGH,CRITICAL <imagem>`.
- **Fallback (sem scanner no ambiente):** Consulte via `fetch` as bases [OSV](https://osv.dev/), [GitHub Advisory Database](https://github.com/advisories) e [NVD](https://nvd.nist.gov/) para a versão exata antes de prosseguir.

3. **Critério de bloqueio:** Bloqueie qualquer CVE `HIGH`/`CRITICAL` com correção disponível ou explorável. Sem correção e não explorável, registre exceção formal no `ai-memory` + issue com CVE/GHSA, justificativa, mitigação e prazo.

---

## 7. Fluxo Git, PRs e Qualidade

- **Commits e Código:** Commits em **pt-BR** (Conventional Commits); classes em inglês. Manter `./gradlew check`, `npm run lint`, `npm run build` verdes e zero issues críticas no SonarQube.
- **Branches:** Trabalhe sempre em branch própria da issue/fatia a partir de `developer`; nunca direto na `developer` ou `main`.
- **PRs:**
  - Abra PR da branch da issue para **`developer`** e acompanhe o CI.
  - A PR **`developer` → `main`** é única e permanente: **não mesclar na `main` até o backlog estar concluído**. A cada entrega na `developer`, atualize título e descrição dessa PR com o acumulado (issues, ADRs, migrations, correções) e `Closes #<issue>`.
  - **Nunca commitar ou mesclar uma PR sem aval explícito do usuário.**

---

## 8. Referências Rápidas

- `docs/Requirements.md` e `docs/Architecture.md` (`backend/ARCHITECTURE.md`, `web/ARCHITECTURE.md`) — requisitos e arquitetura.
- `docs/adr/001`–`033` — decisões arquiteturais.
- `CHANGELOG.md` e `docs/security-audit/relatorio-auditoria-v1.1.0.md` — histórico de entregas (`v1.0`–`v1.1.0`) e auditoria.
- `graphify-out/GRAPH_REPORT.md` — mapa estrutural AST do código (atualizar via `graphify . --code-only`).
