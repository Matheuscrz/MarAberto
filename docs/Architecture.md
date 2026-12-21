# MarAberto — Arquitetura

> **Versão:** 0.1 (rascunho) · **Data:** 2026-11-06
> **Documento relacionado:** [Requirements.md](./Requirements.md)

---

## 1. Resumo executivo

O **MarAberto** é uma plataforma open source de prevenção e resposta a afogamentos, implantável por qualquer estado. Sua carga é **média** (pico de ~6.000 conexões simultâneas, 95 % leitura), mas seu componente de **SOS é crítico para a vida**.

A arquitetura recomendada é um **monólito modular** em Java/Spring Boot, com **PostgreSQL + PostGIS** como fonte da verdade, **Redis** para cache, rate limit e fan-out de tempo real, **armazenamento de objetos compatível com S3** para fotos, **autenticação embutida no próprio sistema** (Spring Security) e **Nginx** como borda com micro-cache.

O desenho foca em três coisas:

1. **Confiabilidade do SOS**: persistência antes de notificar (Transactional Outbox), reconhecimento obrigatório, escalonamento automático, canais redundantes (WebSocket + Web Push + polling) e fallback para o 193.
2. **Absorver o pico de leitura barato**: cache HTTP/Nginx + Redis, sem WebSocket para o público.
3. **Ser fácil de adotar**: um `docker compose up`, sem componentes pesados obrigatórios, configuração regional por _Region Pack_.

> **Revisão em relação ao documento de análise inicial:** o broker de mensagens **deixa de ser obrigatório** (Kafka e RabbitMQ viram adaptadores opcionais) e o **MinIO deixa de ser o padrão** de armazenamento. Os motivos estão nas seções 3, 11 e 12.

---

## 2. Drivers arquiteturais

| #   | Driver                                        | Impacto no desenho                                                            |
| --- | --------------------------------------------- | ----------------------------------------------------------------------------- |
| 1   | SOS com p95 < 3 s e sem perda silenciosa      | Outbox, ack obrigatório, escalonamento, canais redundantes, sonda sintética.  |
| 2   | Pico sazonal de leitura (≈ 6.000 simultâneos) | Cache em camadas; leituras públicas sem estado; sem WebSocket para banhistas. |
| 3   | Rede ruim na praia                            | PWA, payload pequeno, tiles próprios, offline parcial, retries idempotentes.  |
| 4   | Adoção por estados com TI pequena             | Poucos componentes obrigatórios, Compose, perfis de implantação, runbooks.    |
| 5   | LGPD e dados de localização                   | Detecção de ocupação no cliente, sem trilhas, CPF cifrado, retenção definida. |
| 6   | Longevidade do projeto open source            | Fronteiras de módulos verificadas, ADRs, dependências com manutenção ativa.   |

---

## 3. Decisões-chave (resumo)

| ADR | Decisão                                                                                                               | Em uma frase                                                                                                                                                                    |
| --- | --------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 001 | Monólito modular (Spring Modulith)                                                                                    | Carga média, equipe pequena, deploy simples; microserviços seriam custo sem retorno.                                                                                            |
| 002 | PostgreSQL + PostGIS como fonte única da verdade                                                                      | Geoespacial, transações e consistência forte no mesmo lugar.                                                                                                                    |
| 003 | Transactional Outbox via _event publication registry_                                                                 | Elimina _dual write_ entre banco e eventos.                                                                                                                                     |
| 004 | **Sem broker obrigatório**; RabbitMQ e Kafka como adaptadores opcionais                                               | Volume de eventos é minúsculo; cada broker é custo operacional para o estado.                                                                                                   |
| 005 | Redis obrigatório (cache, rate limit, fan-out)                                                                        | Justificado por pico de leitura e múltiplas instâncias.                                                                                                                         |
| 006 | **Armazenamento S3-compatível por porta**, com **Garage** como padrão do Compose e **S3 gerenciado** como alternativa | MinIO Community Edition foi arquivado em abril/2026; não é base segura para um projeto novo.                                                                                    |
| 007 | **Autenticação embutida** no módulo `identity` (Spring Security, JWT de vida curta + refresh com rotação, TOTP)       | Decisão do projeto: menos peças, identidade própria e independente de sistemas institucionais existentes. O risco (segurança é responsabilidade nossa) é tratado na seção 13.1. |
| 008 | Banhista com _polling_ + ETag; WebSocket só para operacionais                                                         | Leitura cacheável e barata; WS onde latência importa.                                                                                                                           |
| 009 | Tiles vetoriais próprios (PMTiles)                                                                                    | Evita depender de servidores públicos do OSM.                                                                                                                                   |
| 010 | Instância única por estado (_single-tenant_)                                                                          | Soberania de dados e simplicidade; multi-tenant fica fora do núcleo.                                                                                                            |
| 011 | Spring Boot **4.1.x** (Java 21 ou 25)                                                                                 | O Boot 3.5 teve o suporte OSS encerrado em 30/06/2026; novo projeto deve nascer na linha suportada.                                                                             |
| 013 | **Ocorrência como entidade própria** (módulo `occurrences`), criada por evento a partir do SOS e por registro manual  | O SOS é um alerta de segundos; a ocorrência é a ficha operacional e também recebe o que veio do 193 ou de fora do sistema (seção 8.7).                                          |
| 014 | **Busca tolerante a erros no PostgreSQL** (`pg_trgm`) atrás de `SearchPort`; OpenSearch opcional                      | Poucos milhares de documentos não justificam outro serviço na VM única (seção 7.10).                                                                                            |
| 015 | **Frontend _feature-based_** com fronteiras verificadas por lint                                                      | Um app, áreas lazy por perfil, sem acoplamento entre domínios (seção 6.1).                                                                                                      |
| 018 | **O PostGIS escolhe quem notificar; o broker só entrega** (dispatches por destinatário, ack por CAS, escalonamento no banco) | Filtro geográfico no broker erra fronteira de célula, não faz KNN e não acompanha o posto que se move (seção 7.13).                                                             |

### Por que não Kafka (agora)?

| Pergunta                 | Resposta                                                                                                                                                                |
| ------------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Volume justifica?        | Não. SOS: dezenas/dia; bandeiras: centenas/dia; reportes: milhares no pico. Um Postgres resolve com folga.                                                              |
| Qual o custo?            | Cluster (mínimo 3 brokers para HA), memória, expertise de operação, monitoramento de lag. Um estado pequeno raramente tem isso.                                         |
| O que perdemos sem ele?  | Quase nada no MVP: o Outbox já dá entrega _at-least-once_ e ordenação por agregado.                                                                                     |
| Quando faz sentido?      | (a) consolidar telemetria de várias instalações; (b) alimentar plataforma de dados/analytics; (c) integrar com sistemas estaduais que consomem Kafka.                   |
| Como não fechar a porta? | Os eventos já nascem como eventos de domínio; o Spring Modulith permite **externalizá-los** para Kafka/AMQP por configuração. Vira um perfil `kafka`, não um requisito. |

> Se o objetivo também for **estudo ou portfólio com Kafka**, o adaptador opcional é o lugar certo: ele agrega valor real (analytics e integração) sem impor o custo a quem só quer instalar e usar.

### Por que não manter o MinIO?

O repositório da edição comunitária do MinIO foi **arquivado em abril de 2026** e não recebe mais correções upstream. Um projeto open source que será instalado por vários órgãos não pode nascer sobre componente congelado. Por isso o código fala com **qualquer S3** através de uma porta (`ObjectStoragePort`) e o Compose traz **Garage** (leve, S3-compatível, binário único) como padrão. Quem usa nuvem pública aponta para o bucket S3 do provedor. Alternativas avaliáveis: SeaweedFS e Ceph RGW (mais peso operacional).

---

## 4. Contexto do sistema (C4 — nível 1)

```mermaid
flowchart LR
    B[Banhista<br/>PWA]:::person
    G[Guarda-vidas<br/>PWA operacional]:::person
    C[Coordenação / Comando]:::person
    A[Administrador<br/>da instalação]:::person

    PS[[MarAberto<br/>instância do estado]]

    T[Provider de marés<br/>automático ou manual]:::ext
    W[OpenWeather<br/>clima]:::ext
    Y[YouTube<br/>youtube-nocookie]:::ext
    GOV[gov.br OIDC<br/>opcional]:::ext
    SMTP[E-mail SMTP]:::ext
    WP[Serviços Web Push<br/>FCM / Mozilla / Apple]:::ext
    D193[Despacho 193 / CIOSP<br/>extensão futura]:::ext

    B --> PS
    G --> PS
    C --> PS
    A --> PS
    PS --> T
    PS --> W
    PS --> SMTP
    PS --> WP
    PS -.-> GOV
    PS -.-> D193
    B --> Y

    classDef person fill:#e8f1ff,stroke:#2b6cb0;
    classDef ext fill:#f5f5f5,stroke:#888,stroke-dasharray: 3 3;
```

---

## 5. Contêineres (C4 — nível 2)

```mermaid
flowchart TB
    subgraph Clientes
        PWA1[PWA Banhista<br/>React + MapLibre]
        PWA2[PWA Operacional<br/>React + MapLibre + WS + Push]
    end

    NGX[Nginx<br/>TLS, micro-cache, rate limit, estáticos, PMTiles]

    subgraph App[Aplicação - Spring Boot - monólito modular]
        API[API REST]
        WS[Realtime Hub<br/>STOMP/WebSocket + Web Push]
        JOBS[Jobs agendados<br/>maré, escalonamento, expiração]
    end

    PG[(PostgreSQL 16+<br/>PostGIS)]
    RD[(Redis)]
    S3[(Object Storage S3<br/>Garage ou S3 gerenciado)]
    OBS[Observabilidade<br/>OTel, Prometheus, Loki, Grafana]

    PWA1 -->|HTTPS| NGX
    PWA2 -->|HTTPS e WSS| NGX
    NGX --> API
    NGX --> WS
    NGX -->|tiles e estáticos| PWA1
    API --> PG
    API --> RD
    API --> S3
    WS --> RD
    JOBS --> PG
    JOBS --> RD
    App --> OBS
```

**Componentes obrigatórios no perfil mínimo:** Nginx, aplicação, PostgreSQL/PostGIS, Redis, armazenamento S3. **Opcionais:** RabbitMQ, Kafka, stack de observabilidade dedicada, réplica de leitura.

---

## 6. Módulos do monólito

Implementados com **Spring Modulith**: cada módulo é um pacote de topo; só a API pública (`api/`) é visível aos demais; as regras são verificadas por teste (`ApplicationModules.verify()`).

> **Implementação atual (Etapa 1, 2026-11-07):** Spring Boot 3.3.4 + Spring Modulith 1.2.13 (ADR-011). A migração para Boot 4.1.x fica em issue própria. Os pacotes `oceanography` e `education` foram renomeados para `tides` e `content`, alinhando o código a esta tabela.

| Módulo        | Responsabilidade                                                                                                                    | Publica eventos                                                                | Consome                                              |
| ------------- | ----------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------ | ---------------------------------------------------- |
| `identity`    | Cadastro, OTP, CPF (cifrado), login, tokens, MFA (TOTP), papéis e administração de usuários pela TI (senha temporária, ativação/desativação, reset — ADR-027). | —                                                                              | —                                                    |
| `region`      | Configuração da instalação, importação de _Region Pack_.                                                                            | `RegionConfigChanged`                                                          | —                                                    |
| `beaches`     | Áreas de banho (praia, rio, barragem), setores, zonas de risco permanentes e semipermanentes, fichas, GeoJSON público.              | `BeachChanged`, `SectorChanged`, `RiskZoneChanged`                             | `RegionConfigChanged`                                |
| `operations`  | Postos, plantões, bandeiramento, demarcação de correntes.                                                                           | `ShiftStarted`, `ShiftEnded`, `FlagChanged`, `RipCurrentMarked`, `PostChanged` | —                                                    |
| `emergency`   | SOS: criação, despacho, ack, escalonamento, ciclo de vida.                                                                          | `EmergencyCallCreated`, `…Acknowledged`, `…Escalated`, `…Resolved`             | —                                                    |
| `occurrences` | Ocorrências: abertas a partir do SOS ou registradas manualmente (193/externas), desfecho, fila e ficha de transcrição para o CIOSP. | `OccurrenceOpened`, `OccurrenceClosed`, `OccurrenceCiospRegistered`            | `EmergencyCallCreated`, `…Acknowledged`, `…Resolved` |
| `search`      | Projeção de busca (`search_documents`) e `SearchPort`; adaptador PostgreSQL por padrão.                                             | —                                                                              | `BeachChanged`, `RiskZoneChanged`, `PostChanged`     |
| `safety`      | Reportes comunitários, quórum, moderação.                                                                                           | `ReportSubmitted`, `AlertActivated`, `AlertClosed`                             | `FlagChanged`                                        |
| `tides`       | Ingestão, previsão, sizígia, consulta. **Inativo na v1**: RF03/RF31 voltam no R2, com provider validado.                            | `TideForecastIngested`                                                         | `RegionConfigChanged`                                |
| `content`     | CMS de vídeos e dicas.                                                                                                              | `ContentChanged`                                                               | —                                                    |
| `occupancy`   | Contagem anônima e níveis por praia.                                                                                                | `OccupancyLevelChanged`                                                        | `BeachChanged`                                       |
| `media`       | URLs pré-assinadas, saneamento (EXIF), miniaturas.                                                                                  | `MediaReady`, `MediaRejected`                                                  | —                                                    |
| `realtime`    | WebSocket, Web Push, fan-out via Redis.                                                                                             | —                                                                              | eventos de `emergency`, `operations`, `safety`       |
| `audit`       | Trilha imutável (API **síncrona**, na mesma transação), consulta paginada e conferência de integridade só para `ADMIN` (ADR-027).   | —                                                                              | —                                                    |
| `analytics`   | Visões agregadas, mapa de calor, dados abertos.                                                                                     | —                                                                              | `EmergencyCallResolved`, `AlertActivated`            |
| `shared`      | Kernel mínimo (tipos, erros, geoutils).                                                                                             | —                                                                              | —                                                    |

**Dependências permitidas (resumo):** `emergency → operations(api)`, `emergency → audit(api)`, `emergency → realtime(api)` (portas de publicação — hoje `RealtimePublisherPort`, no despacho do SOS `SosNotifierPort`), `occurrences → operations(api)`, `occurrences → beaches(api)`, `occurrences → audit(api)` (o `emergency` **não** depende de `occurrences`: a ligação é por evento), `identity → audit(api)` (administração de usuários), `beaches → audit(api)` (importação aplicada), `operations → audit(api)` (estruturas, triagem e plantão ocioso), `safety → beaches(api)`, `safety → audit(api)`, `operations → beaches(api)`, `occupancy → beaches(api)`, `analytics → media(api)` (PDFs dos relatórios no object storage), `realtime →` **nenhum módulo de domínio** (consome eventos e entrega; nunca decide destinatário — §7.13). Qualquer outro acoplamento direto é violação.

> **Auditoria é chamada direta, não evento.** Um evento assíncrono pode se perder entre o commit e a escrita; a trilha de auditoria precisa estar **na mesma transação** do ato auditado.

### Estrutura de pacotes (padrão por módulo)

```
org.MarAberto.<modulo>
├── api/            # interfaces, DTOs e eventos públicos (visíveis a outros módulos)
├── application/    # casos de uso (serviços de aplicação)
├── domain/         # entidades, value objects, regras (sem Spring)
└── infra/          # JPA/JDBC, controllers REST, adaptadores (internos)
```

Pacote-base é sugestão; ajuste ao domínio da organização do projeto.

### 6.1 Estrutura do frontend (_feature-based_, ADR-015)

O frontend (`web/`) é **um único app React** com áreas carregadas sob demanda (`React.lazy`) por perfil. Substitui a ideia anterior de dois _bundles_ (`apps/public` e `apps/ops`): o público continua leve porque `/operador`, `/gestao` e `/admin` são _chunks_ que o banhista nunca baixa.

```
web/src/
├── app/                      # composição: nada de regra de negócio
│   ├── App.tsx, main.tsx, index.css
│   ├── routes.tsx            # rotas lazy + guardas por papel
│   ├── layout/               # RootLayout, AppMenu, OfflineBanner, InstallPrompt
│   └── pages/                # HomePage (compõe o mapa), AboutPage, NotFoundPage
├── shared/                   # reutilizável por qualquer módulo; nunca importa de features/ nem de app/
│   ├── components/           # Card, Badges, DemoNotice, Dialog/Sheet, Button
│   ├── lib/                  # api-client, sanitize, format, id, overlay, storage, validation primitiva
│   └── types/                # tipos primitivos (Coordinates, ApiProblem…)
└── features/                 # um domínio de negócio por pasta
    ├── map/                  # MapView, estilo, fábrica de marcadores DOM, camadas
    ├── beaches/              # busca, detalhe e BeachSheet
    ├── stations/             # postos fixos e bases móveis (StationSheet)
    ├── signals/              # sinalização/bandeiramento com foto (SignalSheet)
    ├── sos/                  # fluxo do SOS cidadão e SosFab
    ├── tides/                # tábua de marés (inativa na v1; volta no R2)
    ├── learn/                # guias, facade de vídeo, filtros por chip
    ├── search/               # caixa de busca e hook de resultados
    ├── auth/                 # LoginPage, sessão em memória, RequireRole
    ├── occurrences/          # lista, formulário, ficha CIOSP (usada por operator e management)
    ├── operator/             # /operador: mesa de despacho, plantão, cadastro de posto/base
    ├── management/           # /gestao: acompanhamento do campo e pendências
    └── admin/                # /admin (TI): usuários e configuração
        ├── api/              # chamadas e hooks
        ├── components/
        ├── types/            # modelos da feature
        ├── pages/
        └── index.ts          # API pública: só o que sai daqui pode ser importado por outra feature
```

**Regras (verificadas por lint no CI):**

1. Uma feature importa apenas de `shared/` e de si mesma.
2. Importação entre features só pela API pública (`index.ts`) e só nas arestas permitidas: `operator → occurrences`, `management → occurrences`, `admin → stations`, `* → auth`. Qualquer outra composição acontece em `app/` (por exemplo, `HomePage` junta `map` + `beaches` + `stations` + `signals`, passando as camadas por _props_; o `map` não conhece praia).
3. `shared/` nunca importa de `features/` nem de `app/`.
4. Tipos de domínio ficam na feature (`types/`), não num `types.ts` global. Contratos continuam `readonly`.
5. Dados de demonstração ficam em `features/<x>/api/demo-*.ts` e somem quando o endpoint real existir.

**Rotas e áreas:**

| Rota                                                    | Papel                     | Feature                                   |
| ------------------------------------------------------- | ------------------------- | ----------------------------------------- |
| `/`, `/praias`, `/aprender`, `/sos`, `/sobre`            | público                   | `map`, `beaches`, `learn`, `sos`          |
| `/login`                                                | público                   | `auth`                                    |
| `/operador/**`                                          | `LIFEGUARD` (e acima)     | `operator`, `occurrences`                 |
| `/gestao/**`                                            | `COORDINATOR` (e `ADMIN`) | `management`, `occurrences`               |
| `/gestao/importar`                                      | `COORDINATOR` (e `ADMIN`) | `management` — **primeira aba do perfil** |
| `/admin/**`                                             | `ADMIN`                   | `admin`                                   |

`/mares` não é mais rota de conteúdo: redireciona para o mapa e a feature `tides` fica fora do bundle ativo (RF03/RF31 voltam no R2).

A guarda de rota no cliente é **só experiência de uso**; a autorização real é do servidor (13.2).

### 6.2 Aplicativo mobile nativo (Flutter — v1.1.0)

A partir da **v1.1.0**, o Capacitor foi descomissionado de `web/` (que atua exclusivamente como Web/PWA, incluindo `/gestao` e `/admin`) e o aplicativo móvel passa a ser o projeto nativo em **Flutter** em `mobile/`, atendendo o público banhista e o guarda-vidas (`LIFEGUARD`).

```
mobile/
├── lib/
│   ├── app/                # config.dart (--dart-define), theme, app.dart (shells público e operador)
│   ├── core/
│   │   ├── models/         # DTOs imutáveis (público e operador)
│   │   ├── network/        # ApiClient nativo (dart:io HttpClient, exige HTTPS em release)
│   │   ├── notifications/  # PushService (FCM como gatilho) e ponte SosAlarmManager
│   │   └── services/       # PublicApi e OperatorApi
│   └── features/           # auth (JWT/MFA + KeyStore), map, beaches, learn, sos, operator
└── android/
    └── app/src/main/
        ├── kotlin/org/maraberto/app/  # MainActivity (SecureSessionStore AES-256-GCM + SosAlarmManager)
        └── res/xml/network_security_config.xml  # cleartextTrafficPermitted="false", trust system
```

**Fluxo Mobile (Flutter) -> Backend:**

```mermaid
sequenceDiagram
    participant App as App Flutter (mobile/)
    participant KeyStore as Android KeyStore
    participant API as Backend Spring Boot (/api/v1)
    participant FCM as Firebase Cloud Messaging

    App->>API: POST /api/v1/auth/login (+ /mfa/verify se TOTP ativo)
    API-->>App: JWT accessToken + OperatorUser
    App->>KeyStore: Cifra sessão (AES-256-GCM) via MethodChannel
    App->>API: POST /api/v1/push/subscriptions (token FCM)
    Note over API,FCM: Novo SOS na área de cobertura (Outbox -> RabbitMQ -> FcmPushSender)
    API->>FCM: Push alta prioridade (canal sos_alerts)
    FCM-->>App: Gatilho de despertar / recarga (sem confiar em payload)
    App->>API: GET /api/v1/dispatch/calls (Authorization: Bearer JWT)
    App->>App: Dispara alarme nativo (SosAlarmManager) e exibe ficha SOS
```

**Contratos de segurança e operação do app:**

| Tema | Implementação no `mobile/` |
| --- | --- |
| Transporte | `network_security_config.xml` bloqueia cleartext (`cleartextTrafficPermitted="false"`); `AppConfig` e `ApiClient` exigem `https://` em `kReleaseMode`. |
| Sessão | `SecureSessionStore` (`MainActivity.kt`) cifra `accessToken` + perfil com **AES-256-GCM** usando chave gerada no Android KeyStore (`allowBackup="false"`). |
| Push & Alarme SOS | FCM atua apenas como gatilho leve (`PushService`); a fila real é recarregada via REST autenticado. `showWhenLocked`/`turnScreenOn` são ativados dinamicamente apenas durante o alarme ativo (`SosAlarmManager`). |
| Links e mídia | `learn_page.dart` valida esquema `http`/`https` e formato de `youtubeId` antes de `launchUrl`; imagens usam `cacheWidth`/`cacheHeight` e `errorBuilder`. |
| Assinatura & segredos | `google-services.json`, `android/key.properties` e `*.jks`/`*.keystore` ficam fora do Git (`mobile/.gitignore`). |

---

## 7. Modelo de dados

### 7.1 Visão geral

```mermaid
erDiagram
    beaches ||--o{ critical_zones : possui
    beaches ||--o{ lifeguard_posts : possui
    beaches ||--o{ flag_updates : recebe
    beaches ||--o{ rip_current_markings : recebe
    beaches ||--o{ safety_alerts : recebe
    lifeguard_posts ||--o{ shifts : tem
    app_users ||--o| operators : "pode ser"
    operators ||--o{ shifts : cumpre
    emergency_calls ||--o{ emergency_dispatches : notifica
    emergency_calls ||--o{ emergency_call_events : registra
    lifeguard_posts ||--o{ emergency_dispatches : recebe
    tide_stations ||--o{ tide_forecasts : gera
    app_users ||--o{ push_subscriptions : registra
    app_users ||--o{ consents : aceita
    app_users ||--o{ auth_sessions : abre
    media_assets ||--o{ flag_updates : anexa
    emergency_calls ||--o| occurrences : "origina (1:1)"
    occurrences ||--o{ occurrence_events : registra
    occurrences ||--o{ occurrence_people : envolve
    beaches ||--o{ occurrences : local
    lifeguard_posts ||--o{ occurrences : atende
    app_users ||--o{ occurrences : registra
```

### 7.2 Ajustes sobre o modelo do documento inicial

| #   | Ajuste                                                                                                                          | Motivo                                                                                                               |
| --- | ------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------- |
| 1   | Remover `crowd_level` de `beaches`.                                                                                             | É dado volátil; vive em Redis e em `occupancy_snapshots` agregado.                                                   |
| 2   | Tirar bandeiras de `safety_alerts` e criar `flag_updates`.                                                                      | Bandeira tem validade, histórico e autoria próprios; misturar com alerta comunitário complica consultas e auditoria. |
| 3   | `emergency_calls` ganha `client_request_id` (único), `accuracy_m`, `version`, `acknowledged_at`, `resolved_at`, `outcome`.      | Idempotência, incerteza de GPS, concorrência otimista, métricas de tempo.                                            |
| 4   | Criar `emergency_dispatches` e `emergency_call_events`.                                                                         | Saber **quem foi notificado** e **quando**; histórico de estados.                                                    |
| 5   | `tide_forecasts` passa a ter `station_id`, `source` e `UNIQUE (station_id, forecast_timestamp, tide_type)`.                     | Ingestão idempotente; várias fontes/estações.                                                                        |
| 6   | Convenção: polígonos em `geometry(…,4326)`; pontos em `geography(Point,4326)`; distâncias **sempre** em metros via `geography`. | `ST_DWithin` em `geometry` 4326 mede graus, não metros — armadilha clássica.                                         |
| 7   | Consulta de contexto com _fallback_ por vizinho mais próximo (`<->`).                                                           | A query original não retorna nada se o usuário estiver fora de qualquer polígono de praia.                           |
| 8   | Adicionar `state_code` (UF) em `beaches`.                                                                                       | Region Pack e filtros.                                                                                               |
| 9   | Migrações com **Flyway**; ids como UUID (considerar UUIDv7 gerado na aplicação para melhor localidade de índice).               | Evolução controlada do esquema.                                                                                      |
| 10  | `emergency_calls.outcome` deixa de ser a fonte do desfecho: ele passa a viver em `occurrences`.                                 | O desfecho é um dado operacional da ocorrência (RF28) e também existe para atendimentos que nunca foram SOS.         |
| 11  | Criar `occurrences`, `occurrence_events` e `occurrence_people` (7.9).                                                           | Ocorrência própria, com origem, pendência de CIOSP e dados de pessoas cifrados.                                      |
| 12  | Criar `search_documents` com `pg_trgm` (7.10).                                                                                  | Busca tolerante a erros sem novo serviço.                                                                            |
| 13  | `lifeguard_posts` guarda `position_source` (`MANUAL`, `DEVICE_GPS`, `MAP_PICK`) e `position_accuracy_m`.                        | Cadastro com a localização atual (RF11): a acurácia diz o quanto confiar no ponto do posto.                          |

### 7.3 DDL das tabelas novas ou alteradas (essenciais)

```sql
CREATE EXTENSION IF NOT EXISTS postgis;
CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- Configuração da instalação (linha única)
CREATE TABLE installation_settings (
    id            SMALLINT PRIMARY KEY DEFAULT 1 CHECK (id = 1),
    state_code    CHAR(2) NOT NULL,
    timezone      VARCHAR(50) NOT NULL,            -- ex.: 'America/Maceio'
    map_center    GEOGRAPHY(Point, 4326) NOT NULL,
    emergency_phone VARCHAR(20) NOT NULL DEFAULT '193',
    settings      JSONB NOT NULL DEFAULT '{}'::jsonb, -- parâmetros: quórum, validade da bandeira, tempos de escalonamento
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Usuários e autenticação (embutidos no sistema)
CREATE TABLE app_users (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email              VARCHAR(254) NOT NULL UNIQUE,
    email_verified_at  TIMESTAMPTZ,
    password_hash      VARCHAR(255),                -- Argon2id (formato PHC); nulo até o convidado definir a senha
    cpf_cipher         BYTEA,                       -- AES-GCM; chave fora do banco
    cpf_blind_idx      BYTEA UNIQUE,                -- HMAC-SHA256(cpf) para unicidade/busca
    role               VARCHAR(20) NOT NULL,        -- BATHER, LIFEGUARD, COORDINATOR, ADMIN
    status             VARCHAR(20) NOT NULL DEFAULT 'ACTIVE', -- INVITED, ACTIVE, SUSPENDED, DISABLED
    totp_secret_cipher BYTEA,                       -- segredo TOTP cifrado
    totp_enabled_at    TIMESTAMPTZ,
    failed_login_count INT NOT NULL DEFAULT 0,
    locked_until       TIMESTAMPTZ,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Sessões: refresh token opaco guardado apenas como hash, com rotação e detecção de reuso
CREATE TABLE auth_sessions (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         UUID NOT NULL REFERENCES app_users(id),
    family_id       UUID NOT NULL,                  -- cadeia de rotação; reuso => revoga a família inteira
    refresh_hash    BYTEA NOT NULL UNIQUE,
    user_agent_hash BYTEA,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at      TIMESTAMPTZ NOT NULL,
    rotated_at      TIMESTAMPTZ,
    revoked_at      TIMESTAMPTZ
);
CREATE INDEX idx_auth_sessions_family ON auth_sessions(family_id);

-- Tokens de uso único: verificação de e-mail, reset de senha, convite de operacional
CREATE TABLE one_time_tokens (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID NOT NULL REFERENCES app_users(id),
    purpose    VARCHAR(20) NOT NULL,                -- EMAIL_VERIFY, PASSWORD_RESET, OPERATOR_INVITE
    token_hash BYTEA NOT NULL UNIQUE,               -- o token em si só existe no e-mail enviado
    created_by UUID REFERENCES app_users(id),
    expires_at TIMESTAMPTZ NOT NULL,
    used_at    TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE recovery_codes (
    user_id   UUID NOT NULL REFERENCES app_users(id),
    code_hash BYTEA NOT NULL,
    used_at   TIMESTAMPTZ,
    PRIMARY KEY (user_id, code_hash)
);

-- Plantões
CREATE TABLE shifts (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    operator_id UUID NOT NULL REFERENCES app_users(id),
    post_id     UUID NOT NULL REFERENCES lifeguard_posts(id),
    started_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    ended_at    TIMESTAMPTZ,
    location    GEOGRAPHY(Point, 4326)
);
CREATE UNIQUE INDEX uq_shift_open_per_operator ON shifts(operator_id) WHERE ended_at IS NULL;

-- Bandeiramento (histórico append-only com validade)
CREATE TABLE flag_updates (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    beach_id    UUID NOT NULL REFERENCES beaches(id),
    sector_id   UUID REFERENCES beach_sectors(id),  -- nulo = praia inteira
    post_id     UUID REFERENCES lifeguard_posts(id),
    flag        VARCHAR(20) NOT NULL,              -- GREEN, YELLOW, RED, PURPLE, BLACK
    notes       VARCHAR(400),
    set_by      UUID NOT NULL REFERENCES app_users(id),
    valid_until TIMESTAMPTZ NOT NULL,
    closed_at   TIMESTAMPTZ,                       -- encerrada antes da validade
    closed_by   UUID REFERENCES app_users(id),
    -- Ponto do lançamento por localização (V16); nulo no lançamento por escopo.
    signal_position      GEOGRAPHY(Point, 4326),
    position_accuracy_m  NUMERIC(7,1),
    position_source      VARCHAR(20),              -- SCOPE, DEVICE_GPS
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_flag_open   ON flag_updates (beach_id, sector_id, created_at DESC)
    WHERE closed_at IS NULL;
CREATE INDEX idx_flag_expiry ON flag_updates (valid_until) WHERE closed_at IS NULL;

-- Fotos do lançamento (V16): a bandeira tem até 3, na ordem de exibição.
CREATE TABLE flag_media (
    flag_id      UUID NOT NULL REFERENCES flag_updates(id),
    media_id     UUID NOT NULL REFERENCES media_assets(id),
    display_order SMALLINT NOT NULL,
    PRIMARY KEY (flag_id, media_id)
);

-- Demarcação dinâmica de correntes
CREATE TABLE rip_current_markings (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    beach_id    UUID NOT NULL REFERENCES beaches(id),
    geometry    GEOMETRY(Polygon, 4326) NOT NULL,
    created_by  UUID NOT NULL REFERENCES app_users(id),
    valid_until TIMESTAMPTZ NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_rip_geom ON rip_current_markings USING GIST(geometry);

-- SOS (substitui a versão do documento inicial)
CREATE TABLE emergency_calls (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    client_request_id UUID NOT NULL UNIQUE,        -- idempotência (duplo toque / retry)
    citizen_user_id   UUID,                        -- nulo se SOS sem conta (ver D-01)
    location          GEOGRAPHY(Point, 4326) NOT NULL,
    accuracy_m        NUMERIC(7,1),
    status            VARCHAR(20) NOT NULL,        -- DISPATCHED, ACKNOWLEDGED, EN_ROUTE, ON_SCENE, RESOLVED, CANCELLED, FALSE_ALARM
    assigned_post_id  UUID REFERENCES lifeguard_posts(id),
    outcome           JSONB,
    version           BIGINT NOT NULL DEFAULT 0,   -- lock otimista
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    acknowledged_at   TIMESTAMPTZ,
    resolved_at       TIMESTAMPTZ
);
CREATE INDEX idx_calls_loc ON emergency_calls USING GIST(location);
CREATE INDEX idx_calls_open ON emergency_calls (created_at) WHERE status = 'DISPATCHED';

CREATE TABLE emergency_dispatches (
    call_id     UUID NOT NULL REFERENCES emergency_calls(id),
    post_id     UUID NOT NULL REFERENCES lifeguard_posts(id),
    round       SMALLINT NOT NULL DEFAULT 1,       -- 1 = primeira notificação; 2+ = escalonamento
    distance_m  INT,
    notified_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    seen_at     TIMESTAMPTZ,
    PRIMARY KEY (call_id, post_id, round)
);

CREATE TABLE emergency_call_events (
    id        BIGSERIAL PRIMARY KEY,
    call_id   UUID NOT NULL REFERENCES emergency_calls(id),
    status    VARCHAR(20) NOT NULL,
    actor_id  UUID,
    at        TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Auditoria append-only com encadeamento de hash (V25, ADR-027)
CREATE TABLE audit_log (
    id           BIGSERIAL PRIMARY KEY,               -- cursor: (occurred_at, id)
    occurred_at  TIMESTAMPTZ NOT NULL,                -- UTC
    actor_id     UUID,
    actor_role   VARCHAR(32),
    action       VARCHAR(60) NOT NULL,
    entity_type  VARCHAR(40) NOT NULL,
    entity_id    VARCHAR(64),
    trace_id     VARCHAR(64),                         -- MDC/X-Request-Id
    ip_bidx      VARCHAR(64),                         -- índice cego, nunca o IP
    detail       JSONB NOT NULL DEFAULT '{}'::jsonb,  -- sem PII
    prev_hash    CHAR(64) NOT NULL,                   -- 64 zeros na primeira linha
    hash         CHAR(64) NOT NULL
);
CREATE UNIQUE INDEX uq_audit_log_prev_hash ON audit_log (prev_hash);  -- cadeia linear
CREATE UNIQUE INDEX uq_audit_log_hash      ON audit_log (hash);
CREATE INDEX idx_audit_log_occurred ON audit_log (occurred_at DESC, id DESC);
CREATE INDEX idx_audit_log_actor    ON audit_log (actor_id, occurred_at DESC);
CREATE INDEX idx_audit_log_entity   ON audit_log (entity_type, entity_id);
REVOKE UPDATE, DELETE ON audit_log FROM PUBLIC;          -- e do papel da aplicação
-- Trigger `trg_audit_log_append_only` recusa UPDATE/DELETE até do dono da tabela.
-- Em produção: particionar por mês e restringir o papel da aplicação a INSERT.

-- Maré
CREATE TABLE tide_stations (
    id        UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name      VARCHAR(100) NOT NULL,
    source    VARCHAR(30) NOT NULL,                 -- DHN_TABLE, EXTERNAL_API, HARMONIC
    location  GEOGRAPHY(Point, 4326),
    timezone  VARCHAR(50) NOT NULL
);
-- tide_forecasts: acrescentar station_id, source e UNIQUE(station_id, forecast_timestamp, tide_type)

-- Mídia, push, consentimentos
CREATE TABLE media_assets (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    object_key   VARCHAR(255) NOT NULL,
    content_type VARCHAR(60) NOT NULL,
    size_bytes   BIGINT NOT NULL,
    width_px     INTEGER,                           -- dimensões do JPEG normalizado
    height_px    INTEGER,
    sha256       BYTEA NOT NULL,                    -- hash do conteúdo normalizado
    owner_id     UUID NOT NULL REFERENCES operational_users(id),
    status       VARCHAR(20) NOT NULL DEFAULT 'READY', -- PENDING, READY, REJECTED
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE push_subscriptions (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID NOT NULL REFERENCES app_users(id),
    endpoint   TEXT NOT NULL UNIQUE,
    p256dh     TEXT NOT NULL,
    auth       TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE consents (
    user_id     UUID NOT NULL REFERENCES app_users(id),
    doc_type    VARCHAR(30) NOT NULL,               -- TERMS, PRIVACY
    version     VARCHAR(20) NOT NULL,
    accepted_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, doc_type, version)
);

-- Histórico agregado de ocupação (sem identificadores)
CREATE TABLE occupancy_snapshots (
    beach_id     UUID NOT NULL REFERENCES beaches(id),
    bucket_start TIMESTAMPTZ NOT NULL,
    level        VARCHAR(20) NOT NULL,
    sample_count INT NOT NULL,
    PRIMARY KEY (beach_id, bucket_start)
);
```

> As tabelas `beaches`, `critical_zones`, `educational_videos`, `lifeguard_posts` e `safety_alerts` seguem o documento inicial, com os ajustes da seção 7.2. A tabela `event_publication` é criada pelo Spring Modulith (Outbox).
>
> A DDL acima é o **alvo**. No código atual, `emergency_calls` guarda `latitude`/`longitude` em `double precision` (ADR-012) e o ponto geográfico entra como coluna **gerada** a partir delas, com índice GiST — ver §7.12. Para a operação de campo, `shift_sessions` (§7.11) substitui `shifts`: inclui base móvel, setor, última posição e o escopo do painel. A migração `V8` já materializa `shift_sessions`, `coverage_radius_m` em postos/bases, a coluna gerada com GiST e `emergency_dispatches` com uma linha por destinatário (§7.13). O nome físico da tabela de usuários é `operational_users` (`V6`); `app_users` é o nome do modelo-alvo e aparece aqui apenas como referência conceitual.

### 7.4 Consulta de contexto do banhista (com _fallback_)

```sql
-- Praia que contém o usuário; se nenhuma, a mais próxima (KNN)
WITH me AS (SELECT ST_SetSRID(ST_Point(:lon, :lat), 4326) AS p),
inside AS (
    SELECT b.* FROM beaches b, me WHERE ST_Contains(b.boundary, me.p) LIMIT 1
),
nearest AS (
    SELECT b.* FROM beaches b, me ORDER BY b.boundary <-> me.p LIMIT 1
),
chosen AS (SELECT * FROM inside UNION ALL SELECT * FROM nearest WHERE NOT EXISTS (SELECT 1 FROM inside) LIMIT 1)
SELECT c.id, c.name, c.beach_type,
       z.name AS risk_zone_name, z.description, z.persistence
FROM chosen c
LEFT JOIN critical_zones z
       ON z.beach_id = c.id
      AND z.active
      AND z.valid_from <= now()
      AND (z.valid_until IS NULL OR z.valid_until > now())
      AND ST_Contains(z.geometry, (SELECT p FROM me));
```

### 7.5 Plantões elegíveis a um SOS (distância em metros)

Elegibilidade = **posto/base ativo** + **plantão aberto e vivo** (`shift_sessions.ended_at IS NULL` e `last_seen_at` dentro do lease) + **dentro do raio de cobertura**, limitado ao **teto de distância da instalação**. Desde a ADR-028 o plantão pode não ter estrutura: nesse caso vale a **posição do aparelho** e o raio padrão da instalação. A distância é medida a partir da **posição do plantão** (`shift_sessions.last_position`), com a posição da estrutura como fallback. A regra é **notificar todos** os plantões no raio — não uma amostra dos mais próximos. Três consultas (postos, bases e plantões livres), unidas:

```sql
WITH sos AS (
    SELECT CAST(ST_SetSRID(ST_MakePoint(:longitude, :latitude), 4326) AS geography) AS point
)
SELECT s.user_id, s.id, s.post_id, s.mobile_base_id,
       -- A distância é de quem atende, não do cadastro da estrutura.
       ST_Distance(COALESCE(s.last_position, p.location), sos.point) AS distance_m,
       -- Sem posição reportada a distância cai no cadastro da estrutura: isso é
       -- sinal, não detalhe. `stale` cobre "nunca reportou" e "reportou há muito".
       (s.last_position_at IS NULL OR s.last_position_at < :stale_before) AS position_stale
FROM lifeguard_posts p
JOIN sos ON TRUE
JOIN shift_sessions s ON s.post_id = p.id AND s.ended_at IS NULL
JOIN operational_users u ON u.id = s.user_id AND u.active
WHERE p.active
  AND s.last_seen_at >= :alive_since                    -- lease do plantão
  AND ST_DWithin(COALESCE(s.last_position, p.location), sos.point,
                 LEAST(COALESCE(p.coverage_radius_m, :default_coverage_radius_m),
                       :max_radius_m))                  -- teto de 5 km

UNION ALL

SELECT s.user_id, s.id, s.post_id, s.mobile_base_id,
       ST_Distance(COALESCE(s.last_position, b.location), sos.point) AS distance_m,
       (s.last_position_at IS NULL OR s.last_position_at < :stale_before) AS position_stale
FROM mobile_bases b
JOIN sos ON TRUE
JOIN shift_sessions s ON s.mobile_base_id = b.id AND s.ended_at IS NULL
JOIN operational_users u ON u.id = s.user_id AND u.active
WHERE b.active
  AND s.last_seen_at >= :alive_since
  AND ST_DWithin(COALESCE(s.last_position, b.location), sos.point,
                 LEAST(COALESCE(b.coverage_radius_m, :default_coverage_radius_m),
                       :max_radius_m))

UNION ALL
-- Plantão sem estrutura (ADR-028): a posição do aparelho é a única referência
-- espacial. Não há posto/base, então o raio é o padrão da instalação.
SELECT s.user_id, s.id, s.post_id, s.mobile_base_id,
       ST_Distance(s.last_position, sos.point) AS distance_m,
       (s.last_position_at IS NULL OR s.last_position_at < :stale_before) AS position_stale
FROM shift_sessions s
JOIN sos ON TRUE
JOIN operational_users u ON u.id = s.user_id AND u.active
WHERE s.post_id IS NULL
  AND s.mobile_base_id IS NULL
  AND s.ended_at IS NULL
  AND s.last_seen_at >= :alive_since
  AND s.last_position IS NOT NULL                 -- abrir livre exige posição
  AND ST_DWithin(s.last_position, sos.point,
                 LEAST(:default_coverage_radius_m, :max_radius_m))

ORDER BY distance_m
LIMIT :max_recipients;                                                -- teto de 50
```

- **Medir pela estrutura é bug de produto, não otimização.** O posto é um cadastro; o guarda-vidas está onde o plantão diz que está. Antes da correção, um plantão em campo a poucos metros do chamado era despachado com a distância do posto cadastrado (207 km no caso real que originou a regra) e aparecia como "mais próximo" para quem estava longe.
- **`last_position` vence `p.location`/`b.location`.** Sem posição reportada (plantão recém-aberto, ou posto fixo em que ninguém atualizou), a estrutura é o fallback — e o console mostra o aviso de que a distância vem dela.
- **Sem prefiltro espacial da estrutura.** Nenhum `ST_DWithin` constante sobre `p.location`/`b.location`: ele descartaria justamente o plantão distante do posto e perto do chamado. O conjunto varrido é o de plantões abertos (índices parciais da `V8`) com a estrutura por chave primária; com centenas de plantões abertos o custo é menor do que decidir pelo posto e errar a distância. Não existe mais `maraberto.dispatch.search-radius-m`.
- `coverage_radius_m` é **por posto/base** (ex.: 1 km em posto urbano, 3 km em trecho isolado). A coluna existe desde a `V8`; quando nula, vale `maraberto.dispatch.default-coverage-radius-m` (2 km por padrão). O raio continua sendo da estrutura: quem se desloca leva a cobertura do posto/base a que está vinculado, mas nunca além do teto da instalação. **Plantão sem estrutura usa direto o raio padrão** — não há `coverage_radius_m` para herdar — e a posição do aparelho é obrigatória na abertura, então a consulta nunca recebe um turno sem ponto.
- **Teto de distância (`maraberto.dispatch.max-radius-m`, 15 km).** O raio efetivo do despacho inicial é `LEAST(raio da estrutura, teto)`. O cadastro pode pedir **menos**, nunca mais: um raio errado (10 km, 20 km) deixaria de ser um detalhe de configuração e passaria a chamar quem não chega a tempo — e um alerta que nunca é atendível ensina o operador a ignorar o próximo. O **KNN de fallback também é limitado pelo teto**: mais longe que isso, o chamado vai para a coordenação (RN03), não para o vizinho mais distante.
- **Plantão é um *lease*.** `last_seen_at` é renovado pelo console a cada 60 s enquanto aberto e visível (posição quando há GPS, batimento `POST …/current/heartbeat` quando não há). O filtro `last_seen_at >= :alive_since` (15 min) entra **na consulta**, então um app fechado à força deixa de ser elegível imediatamente, sem depender de job. O `ShiftIdleExpiryJob` só carimba `ended_at`/`ended_reason = 'IDLE_TIMEOUT'` com intervalo largo (10 min, índice parcial da `V9`), porque corrigir o estado é obrigação da consulta, não do agendador.
- **Um chamado, um atendente.** O ack vence por CAS e **cancela os demais despachos na mesma transação**; o frame `CANCELLED` fecha popup, sirene e notificação dos perdedores logo após o commit. Dois guarda-vidas saindo para o mesmo banhista é desperdício e risco (o posto fica descoberto); apoio extra é pedido pelo rádio, fora do sistema.
- **Escada de anéis (V10).** Sem ack em `escalation.delay` (20 s, RF21/RF42), o chamado é reaberto para anéis absolutos — `5, 7, 10, 12, 15, 20 km` por padrão. O anel **ignora o raio cadastrado** do posto/base: nesse momento a pergunta é "quem consegue chegar". Quem já recebeu o chamado, em qualquer rodada, é excluído; anel vazio abre o seguinte na mesma passada; escada esgotada aciona a coordenação (RN03) e encerra (`next_escalation_at = NULL`).

```sql
-- V10 (aplicada): estado durável da escada + fila do job
ALTER TABLE emergency_calls
    ADD COLUMN escalation_step    SMALLINT NOT NULL DEFAULT 0,
    ADD COLUMN next_escalation_at TIMESTAMPTZ;

CREATE INDEX idx_emergency_calls_escalation
    ON emergency_calls (next_escalation_at)
    WHERE status = 'DISPATCHED' AND next_escalation_at IS NOT NULL;
```

O job reivindica `DISPATCHED` com prazo vencido por `FOR UPDATE SKIP LOCKED` (batch de 20), uma transação curta por lote; a consulta do anel é a mesma da §7.5 com `ST_DWithin(..., :ringMeters)` e `NOT (s.user_id = ANY (:excluded))`. Reinício de aplicação não reabre anel: o passo consumido está na linha do chamado.
- **`position_stale` é sinal, não descarte.** Nas **duas** ramificações fica `stale` quando não há posição reportada (`last_position_at IS NULL`) **ou** quando ela é mais velha que `maraberto.dispatch.position-stale-after` (padrão 30 min). "Nunca reportou" também é stale porque a distância, nesse caso, é a do cadastro da estrutura — exatamente o caso em que dizer "de você" mentiria (o 196,4 km real era um plantão aberto sem `last_position`). O console rotula a distância como "da sua unidade" quando `position_stale` e "de você" quando não.
- **`max-recipients` é teto de segurança, não seleção.** O padrão é 50 justamente para uma instalação inteira dentro de um raio mal configurado não gerar fan-out absurdo. Não use esse valor para "escolher os 3 primeiros": todos os plantões no raio são notificados.
- `shift_sessions` tem algumas centenas de linhas abertas por instalação: a consulta usa o índice parcial de plantão aberto; **não** criar GiST em `last_position` sem um `EXPLAIN` que mostre varredura dominante (§7.6).
- Quando ninguém cai no raio, o _fallback_ é o vizinho mais próximo por KNN puro (`ORDER BY <-> LIMIT :fallback_recipients`, padrão 3, sem `ST_DWithin`); se nem isso existir, a coordenação central é notificada e a resposta orienta o 193 (RN03). O SOS nunca fica sem destinatário nem deixa de ser gravado.
- O resultado destas consultas vira **uma linha de `emergency_dispatches` por destinatário** dentro da transação do SOS (§7.13); a entrega não recalcula nada.
- Detalhes de índice, geofence e medição com `EXPLAIN` estão na §7.12.

### 7.6 Otimização de consultas, cache e idempotência (usar quando justificado)

- **Views** para projeções de leitura recorrentes (ex.: praia + zona crítica + posto), evitando repetir joins complexos na aplicação. Views comuns não materializam dados e não resolvem consultas caras.
- **Views materializadas** para agregações/relatórios caros e snapshots (ex.: ocupação por grade, resumos para o GeoJSON). Criar **índice único** para permitir `REFRESH MATERIALIZED VIEW CONCURRENTLY`; definir a estratégia de atualização (evento ou job) e aceitar a defasagem. **Não** usar para dados que exigem frescor forte, como SOS, bandeira vigente ou disponibilidade de postos.
- **`SELECT ... FOR UPDATE SKIP LOCKED`** para consumo concorrente de filas no banco (Outbox, escalonamento de SOS, notificações), com transações curtas e índice parcial no status. Não usar em leituras de usuário nem quando a ordenação/justiça da fila for crítica sem critério explícito.
- **Cache com Redis** para leituras quentes (GeoJSON, contexto da praia, bandeira vigente), em _cache-aside_ com chaves versionadas (`geo:beaches:v{n}`), TTL e invalidação por eventos (`BeachChanged`, `RiskZoneChanged`, `FlagChanged`). Proteger contra _stampede_ (single-flight/lock curto) e prever _fallback_ local se o Redis cair. **Nunca** tornar o cache fonte da verdade para SOS, ack ou escrita; o banco decide.
- **Idempotência** em toda escrita sujeita a retry/duplo toque: `client_request_id` único no SOS e em ocorrências, `INSERT ... ON CONFLICT DO NOTHING` em amostras de ocupação, `external_id` na importação KML e o filtro HTTP nativo **`Idempotency-Key`** (`com.maraberto.shared.idempotency.IdempotencyFilter`, tabela `idempotency_keys` na `V35`, TTL 24 h) cobrindo `POST` em bandeiras (`/api/v1/operations/flags`), estruturas (`/stations`), zonas de risco (`/risk-zones`) e upload de mídia (`/media`). Quando o cliente reenvia a mesma chave sob rede 3G/4G instável, o servidor devolve a resposta original com o cabeçalho `Idempotency-Replayed: true`, sem duplicar registros nem arquivos no S3.
- **Otimizações aplicadas na base (V34 / V35):**
  - Índices dedicados (`V34`): `idx_flag_updates_set_by_created` em `flag_updates (set_by, created_at DESC)` (elimina *seq scan* no polling de 15 s da equipe) e índice GiST parcial `idx_shift_open_last_position` em `shift_sessions (last_position) WHERE ended_at IS NULL AND last_position IS NOT NULL` (acelera `ST_DWithin` em plantões livres).
  - Área geodésica pré-calculada via trigger (`V35`): coluna `area_sqm` em `beaches` e `beach_sectors` mantida pelos triggers `trg_beaches_area_sqm` e `trg_beach_sectors_area_sqm` (`BEFORE INSERT OR UPDATE OF boundary/geometry`), eliminando o recálculo de `ST_Area(...::geography)` nas leituras de ocupação.
  - Refresh seguro da materialized view: `BeachMapProjectionRefresher` protege `REFRESH MATERIALIZED VIEW CONCURRENTLY beach_map_features` com `pg_try_advisory_lock` + flag coalescida (`AtomicBoolean`), evitando disputa de lock em importações concorrentes.
  - Caches de mapa sem *stampede*: `BeachMapQueryService` (512 entradas) e `PublicMapCache` (256 entradas) usam LRU limitado nativo (`LinkedHashMap` + `ReentrantLock` fora do I/O), evitando descartar o cache inteiro ao atingir o teto.
  - Concorrência e Redis: `TokenRevocationService` consolida checagem de `jti` e corte de usuário em 1 `multiGet`; `EmergencyOutboxPublisher` limita o dispatch imediato com `Semaphore(16)` para proteger o pool HikariCP (`maximum-pool-size=25`, `connection-timeout=5000ms`); `spring.task.scheduling.pool.size=4` isola os jobs agendados.
- Medir antes e depois com `EXPLAIN (ANALYZE, BUFFERS)`; índices GiST/B-tree, views, cache e materializações só entram com consulta real e ganho que justifique.

**Escala e troca de persistência.** O envelope de capacidade do caminho crítico do SOS (chamados/s, plantões abertos, linhas por chamado, volume anual), os gargalos em ordem de probabilidade (consulta de elegibilidade não indexável por `COALESCE`, fan-out de entrega, contenção de pool, crescimento sem retenção) e os **gatilhos numéricos** para escalar verticalmente, particionar, usar Redis ou trocar por NoSQL/Kafka estão em `docs/adr/020-escala-e-persistencia-do-caminho-critico-do-sos.md`. Nada entra sem `EXPLAIN`/`pg_stat_statements`/k6 que o justifique.

### 7.7 Ingestão de áreas de banho e setores (QGIS, KML e GeoJSON)

- **Fonte operacional:** QGIS em EPSG:4326, com a geometria validada antes de exportar. KML/KMZ serve para interoperabilidade; **GeoJSON (RFC 7946)** é o formato canônico do Region Pack e do importador (ADR-016).
- **KML não é lido no caminho de produção.** O leitor de KML existe apenas na **ferramenta de importação** do módulo `beaches` (seed de desenvolvimento opt-in e `POST /api/v1/management/bathing-areas/import`, da coordenação, com `dry-run` padrão). Ele é namespace-aware e desliga DTD/entidades externas (XXE). Para produção em escala, o pipeline continua convertendo KML/KMZ para GeoJSON com `ogr2ogr` (GDAL) ou exportando direto do QGIS, sem acoplar o runtime do SOS a parsers XML.
- **Pipeline:** QGIS → KML/GeoJSON → validação → importador → PostGIS. Reprojetar para 4326, forçar 2D, garantir `Polygon`/`MultiPolygon`, aplicar `ST_IsValid`/`ST_MakeValid`, rejeitar geometria vazia ou auto-intersectada e conferir sobreposição entre áreas/setores.
- **Área de banho, não só praia (ADR-021).** `beaches` é a **área de banho** (praia, rio, barragem, lagoa) e tem `kind` (`BEACH` padrão, `RIVER`, `DAM`, `LAGOON`, `OTHER`). O nome físico da tabela foi mantido para não quebrar as FKs de postos, zonas, plantões e ocorrências; o conceito está no `package-info`/JavaDoc e no `kind`.
- **Camadas e contrato mínimo:** `beaches` (`MultiPolygon` + `kind`), `beach_sectors` (`MultiPolygon` + `beach_id`), `lifeguard_posts` (ponto + tipo) e `critical_zones` (`MultiPolygon` + risco/persistência). Toda feição tem `external_id` estável, `name` (anulável no setor), `source` e proveniência.
- **Setor é a unidade operacional.** Plantão, bandeira, ocorrência, sinalização e ocupação podem referenciar `beach_sector_id`; o escopo de autorização pode ser por setor. **Cada feição do mapeamento é um setor**, inclusive quando não tem nome (`Setor = "-"`): `beach_sectors.name` é anulável e a UI mostra "Setor N" pela `display_order`. A soma dos setores não precisa cobrir 100 % da área; o polígono da área é a **união** dos setores.
- **Chave natural e idempotência.** Nome de área não é único ("Prainha da Orla" existe em Canindé, Propriá e Neópolis, e homônimos podem ocorrer em estados diferentes): a chave é (`state_code`, `municipio`, `praia` normalizada). **Nome de setor também não é identidade** — dois setores da mesma praia podem ter o mesmo nome; o que os distingue é o `external_id` da origem e a `display_order`. O `external_id` do setor deriva do id estável da origem com o prefixo da UF (`<uf>-areas-banho:<id>`), porque o `id` é único só dentro do arquivo; a reimportação é upsert por `external_id`. A UF vem do parâmetro `state` do envio quando o KML não traz `Estado` (divergência entre os dois é rejeitada). `source_metadata JSONB` guarda o que é proveniência e não estado vivo (por exemplo, `Num. de Oc`, a contagem histórica do arquivo).
- **Precisão:** guardar a geometria completa no banco; simplificar apenas a cópia enviada ao cliente (`ST_SimplifyPreserveTopology`) e nunca alterar o dado de origem por causa do payload.
- **Importação idempotente** por `external_id` (upsert por camada), versionada e auditada, com dados em `region-packs/<uf>/`. `dry-run` obrigatório, relatório de aceitos/rejeitados, execução registrada em `import_batches` (`source_version` = hash do arquivo) e remoção de feição **nunca** automática. Não usar SQL manual em produção.
- **Atualização do mapa (reimportação).** O mesmo endpoint faz carga e atualização: o QGIS é reexportado e o arquivo novo é enviado. O upsert por `external_id` **preserva o UUID** da área/setor (FKs de postos, zonas, plantões e ocorrências continuam válidas). Modos: `UPSERT` (padrão; cria/atualiza, nunca remove) e `SYNC` (opt-in; feição ausente vira `active=false`, *soft delete* reversível). O relatório classifica `created`/`updated`/`unchanged`/`missing`/`rejected` e compara `geometry_hash` (WKB normalizado + SHA-256) com os campos de origem, escrevendo só o que mudou. **Arquivo idêntico ao do último lote aplicado faz curto-circuito:** o parser e a validação continuam rodando, mas nada é reescrito nem entra na auditoria. `dryRun=true` é o padrão; aplicar exige `dryRun=false&confirm=true`. Tudo em uma transação por lote — falha não deixa mapa parcial — e ao aplicar publica `BeachChanged`/`SectorChanged` para invalidar GeoJSON/cache. O fluxo desta fatia é **síncrono** (resposta com o relatório); a fila de importação entra quando houver volume/concorrência medidos.
- **Projeção de leitura do mapa.** `beach_map_features` é uma view materializada (`AREA` + `SECTOR`, `active` preservado) com índice único e GiST; depois do commit de cada lote aplicado, `REFRESH MATERIALIZED VIEW CONCURRENTLY` roda fora da transação (`@TransactionalEventListener(AFTER_COMMIT)`) para não bloquear leituras. O GeoJSON público e a lista de praias leem a view, não o KML.
- **Arquivamento do arquivo aplicado.** Todo lote **aplicado** (nunca o `dry-run`) envia os bytes originais ao storage de objetos (`V12`, ADR-016): `S3ObjectStorage` sobre o Garage, chave endereçada pelo conteúdo em `<prefixo>/<UF>/<sha256>.kml` (padrão `bathing-areas/SE/<sha256>.kml`). A chave fica em `import_batches.source_storage_key`; reenviar o mesmo arquivo reusa o mesmo objeto em vez de acumular cópias. O envio é **best-effort**: se o storage estiver fora, a importação continua e a coluna fica nula — perder o mapa correto é pior do que ficar sem a cópia de auditoria.
- **Leitura pública por proximidade (RF01).** `GET /api/v1/beaches?lat=&lon=&radiusM=` devolve **apenas** as áreas ativas num raio de até **30 km** da posição informada, da mais próxima para a mais distante; `GET /api/v1/beaches/{id}` devolve a ficha com os setores na ordem do mapeamento. Sem posição não existe lista (não há "todas as praias do estado"). O filtro é `ST_DWithin(geometry::geography, ponto, raio)` sobre a projeção materializada, com o índice GiST de expressão da `V13`; a distância é medida até o polígono, então quem está dentro da área vê `0 m`. Erros em RFC 9457 (`localizacao-invalida` 400, `praia-nao-encontrada` 404).
- **"Onde estou" na lista (RF01).** A resposta da lista carrega `position` (`beachId`, `beachName`, `sectorId`, `sectorLabel`) resolvida por `ST_Contains` em `beach_sectors` com `ORDER BY display_order, id LIMIT 1`: setor sobreposto resolve para o primeiro da ordem do mapeamento, a mesma regra da amostra de ocupação, para "onde estou" e "onde registro presença" nunca divergirem. Fora de setor ativo o bloco vem nulo. A coordenada continua sendo dado efêmero de request: serve à consulta e é descartada. `sectorLabel` é gerado no backend ("Setor N" quando o nome é nulo), porque o rótulo é regra de apresentação do mapeamento e não pode divergir entre telas. A query fica em `beaches` mesmo sendo parecida com a de `occupancy`: módulo não importa outro fora da `api/` pública, então a duplicação é intencional.
- **Geometria para o mapa (`GET /api/v1/beaches/{id}/map`).** Devolve `bbox` + `geometry` da área e `bbox` + `geometry` de cada setor ativo, tudo em GeoJSON simplificado com `ST_SimplifyPreserveTopology(geometria, 5e-5)` (~5 m) e 6 casas decimais — o suficiente para o zoom de bairro; a geometria completa continua no banco. `bbox` sai de `ST_Envelope` em tempo de consulta (sem coluna nova) e é o que o cliente usa para `fitBounds`, que é mais preciso no setor do que na área (a área é a união dos setores). Endpoint separado da lista de propósito: a lista é chamada a cada abertura do mapa e não pode carregar dezoito polígonos. Resposta com `ETag` por área e por versão do mapa e `Cache-Control: max-age=60, public`; `If-None-Match` (lista, `*` e forma fraca `W/`) responde `304` sem corpo. A versão do mapa é `(quantidade de lotes aplicados, instante do último lote)` — `import_batches.id` é UUID e não serve de contador — e o `ETag` inclui o `beachId`, senão o `If-None-Match` de uma praia responderia `304` para outra. PostGIS emite `"type":"Polygon"` quando o `MultiPolygon` tem uma única parte; o cliente aceita os dois.
- **Proveniência:** registrar fonte, versão/data e responsável (`source`, `source_version`, `imported_at`, `imported_by`, `source_metadata`); validar contra a delimitação oficial (Marinha/DHN ou município). A delimitação do órgão é operacional e não substitui a oficial.

```sql
CREATE TABLE beach_sectors (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    beach_id       UUID NOT NULL REFERENCES beaches(id),
    external_id    VARCHAR(160) NOT NULL,         -- <uf>-areas-banho:<id> da origem
    name           TEXT,                          -- anulável e repetível: é rótulo, não identidade
    display_order  INT NOT NULL DEFAULT 0,
    geometry       geometry(MultiPolygon, 4326) NOT NULL,
    source         VARCHAR(80),
    source_version VARCHAR(64),
    source_metadata JSONB,
    imported_at    TIMESTAMPTZ,
    imported_by    UUID REFERENCES operational_users(id),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_sector_external UNIQUE (external_id),  -- nunca (beach_id, name)
    CONSTRAINT chk_sector_geom   CHECK (ST_IsValid(geometry))
);
CREATE INDEX idx_sector_beach ON beach_sectors (beach_id);
CREATE INDEX idx_sector_geom  ON beach_sectors USING GIST (geometry);
```

- **Conversão de KML (offline):** `ogr2ogr -f GeoJSON -t_srs EPSG:4326 sectors.geojson sectors.kml`; o importador recebe GeoJSON e rejeita feições fora de área, `external_id` duplicado ou geometria inválida. A ferramenta aceita KML no desenvolvimento e em importação assistida, com o mesmo contrato de feições.
- **Cache/busca:** a importação publica `BeachChanged`/`SectorChanged`; a projeção de busca e o GeoJSON público (Redis) são invalidados por evento, nunca por TTL curto.
- **Privacidade:** geometria de praia/setor é pública; coordenada de ocorrência e posição de operador **não** entram no GeoJSON público.

### 7.8 Persistência temporal das zonas de risco

Uma zona de risco não é necessariamente permanente. O mesmo risco (ex.: corrente de retorno) pode se manifestar de três formas, e o modelo precisa representar a diferença:

| Padrão                         | Onde ocorre                                                                                                            | Como modelar                                                                                                                             |
| ------------------------------ | ---------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------- |
| **Fixa/permanente**            | Píeres, molhes, quebra-mares, costões, foz de rio/canal. A estrutura física canaliza a água sempre pelo mesmo caminho. | `critical_zones` com `persistence = 'PERMANENT'`, `valid_until` nulo.                                                                    |
| **Semipermanente/topográfica** | Canais entre bancos de areia; dura dias, semanas ou meses até o relevo mudar.                                          | `critical_zones` com `persistence = 'SEMI_PERMANENT'`, `valid_from`/`valid_until` e `last_confirmed_at`; revalidar após ressacas.        |
| **Migratória/efêmera**         | Praias abertas e retas; surge, se desloca e desaparece em horas ou minutos.                                            | `rip_current_markings` (módulo `operations`), com `valid_until` curto e autoria do guarda-vidas. **Não** cadastrar como zona permanente. |

- **Visibilidade:** uma zona aparece no mapa somente quando `active`, `valid_from <= now()` e (`valid_until IS NULL OR valid_until > now()`). O predicado está em `CriticalZone.isVisibleAt` e deve ser replicado no GeoJSON e no cache.
- **Correntes efêmeras não viram polígono permanente.** Elas entram pela demarcação dinâmica (`RipCurrentMarked`) ou por reporte comunitário com quórum (`safety`), expiram sozinhas e podem ser renovadas enquanto o risco persistir.
- **Expiração:** zonas semipermanentes vencidas não são apagadas automaticamente; ficam invisíveis e entram na fila de revalidação/expurgo. Um job pode usar o índice parcial `idx_critical_zones_valid_until`.
- **Cache/GeoJSON:** a chave de cache deve considerar a janela de validade; zonas efêmeras exigem TTL curto e invalidação por `RipCurrentMarked`, enquanto permanentes só mudam com `RiskZoneChanged`.
- **Fonte da verdade:** o banco decide a janela de validade; o cache nunca mantém uma zona efêmera viva depois de `valid_until`.

### 7.9 Ocorrências (ADR-013)

```sql
CREATE TABLE occurrences (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    number              BIGINT GENERATED ALWAYS AS IDENTITY,           -- nº interno legível
    client_request_id   UUID UNIQUE,                                   -- idempotência do registro manual
    origin              VARCHAR(20) NOT NULL,                          -- SOS_CITIZEN, CBM_193, EXTERNAL_OTHER, FIELD_ATTENDED
    emergency_call_id   UUID UNIQUE REFERENCES emergency_calls(id),    -- 1:1 quando origin = SOS_CITIZEN
    external_protocol   VARCHAR(40),                                   -- nº do 193 ou de outro canal (opcional)
    nature              VARCHAR(30) NOT NULL,                          -- RESCUE, FIRST_AID, DROWNING, MISSING_PERSON, MARINE_ANIMAL, OTHER
    status              VARCHAR(20) NOT NULL,                          -- OPEN, IN_PROGRESS, CLOSED, CANCELLED, FALSE_ALARM
    occurred_at         TIMESTAMPTZ NOT NULL,                          -- quando o FATO ocorreu (≠ created_at)
    location            GEOGRAPHY(Point, 4326),                        -- sensível
    location_accuracy_m NUMERIC(7,1),
    beach_id            UUID REFERENCES beaches(id),
    beach_sector_id     UUID REFERENCES beach_sectors(id),             -- setor operacional (ADR-016)
    reference_text      TEXT,                                          -- ponto de referência (sanitizado)
    post_id             UUID REFERENCES lifeguard_posts(id),
    responder_id        UUID REFERENCES operational_users(id),        -- quem assumiu o chamado (escopo do guarda-vidas)
    summary             TEXT,                                          -- cifrado (EncryptedStringConverter)
    outcome_type        VARCHAR(30),                                   -- preenchido ao encerrar (RF28): RESOLVED, REFERRED, FALSE_ALARM, CANCELLED
    outcome_notes       TEXT,                                          -- cifrado
    victim_name         TEXT,                                          -- opcional, cifrado com AAD próprio
    victim_age          TEXT,
    victim_contact      TEXT,
    victim_condition    TEXT,                                          -- dado de saúde
    ciosp_status        VARCHAR(20) NOT NULL DEFAULT 'PENDING',        -- PENDING, REGISTERED, NOT_REQUIRED
    ciosp_protocol      VARCHAR(40),
    ciosp_registered_at TIMESTAMPTZ,
    ciosp_registered_by UUID REFERENCES app_users(id),
    registered_by       UUID REFERENCES app_users(id),                 -- nulo quando criada pelo sistema (SOS)
    version             BIGINT NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    closed_at           TIMESTAMPTZ,
    closed_by           UUID REFERENCES operational_users(id),         -- quem encerrou
    CONSTRAINT chk_occ_sos_link CHECK (origin <> 'SOS_CITIZEN' OR emergency_call_id IS NOT NULL),
    CONSTRAINT chk_occ_place   CHECK (location IS NOT NULL OR (beach_id IS NOT NULL AND reference_text IS NOT NULL))
);
CREATE INDEX idx_occ_loc       ON occurrences USING GIST(location);
CREATE INDEX idx_occ_pending   ON occurrences (occurred_at DESC) WHERE ciosp_status = 'PENDING';
CREATE INDEX idx_occ_post      ON occurrences (post_id, occurred_at DESC);
CREATE INDEX idx_occ_responder ON occurrences (responder_id, occurred_at DESC);

CREATE TABLE occurrence_events (               -- histórico append-only da ocorrência
    id            BIGSERIAL PRIMARY KEY,
    occurrence_id UUID NOT NULL REFERENCES occurrences(id),
    kind          VARCHAR(30) NOT NULL,        -- OPENED, STATUS_CHANGED, EDITED, LINKED, CIOSP_REGISTERED, PERSON_REVEALED
    actor_id      UUID,
    detail        JSONB,                       -- sem PII em claro
    at            TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE occurrence_people (               -- tudo opcional e cifrado; sem índice de busca
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    occurrence_id UUID NOT NULL REFERENCES occurrences(id),
    role          VARCHAR(15) NOT NULL,        -- VICTIM, WITNESS, REQUESTER
    name_enc      TEXT,
    age_range     VARCHAR(10),                 -- faixa, não data de nascimento
    contact_enc   TEXT,
    condition_enc TEXT,                        -- dado de saúde: sensível
    destination   VARCHAR(40)                  -- encaminhamento (hospital, liberado no local…)
);
```

**Regras do modelo**

- `emergency_call_id UNIQUE` + `INSERT … ON CONFLICT DO NOTHING` torna a criação a partir do SOS **idempotente** (o evento é _at-least-once_, seção 11).
- **O gatilho é o aceite (`SosAcknowledged`), não a criação do chamado.** SOS sem atendente não vira ocorrência: a ficha nasce `IN_PROGRESS` quando o guarda-vidas assume, já com praia/setor, coordenada do chamado (sensível) e `ciosp_status = PENDING`. A criação roda depois do commit do ack (`AFTER_COMMIT` + `REQUIRES_NEW`) e o job de reconciliação cobre falha do listener — ver §8.7.
- **`FIELD_ATTENDED`** é o atendimento feito pelo guarda-vidas **sem** chamado no 193 ou no SOS; ele registra depois, com data/hora do fato e `client_request_id` para idempotência. A origem `CBM_193` exige `external_protocol` recomendado (não obrigatório) e `EXTERNAL_OTHER` cobre rádio/presencial/outro posto.
- A restrição `chk_occ_place` impõe RN12: sem coordenada, é obrigatório informar praia + ponto de referência. `beach_sector_id`, quando houver, é o recorte operacional usado no painel da coordenação.
- Nome, contato, condição, resumo e observações usam `EncryptedStringConverter` (ADR-012). Por serem cifrados, **não** entram em `LIKE`, ordenação nem em `search_documents`; a busca de ocorrência é por número, protocolo (igualdade), praia, período e natureza. Os dados de vítima da ocorrência usam AAD próprio (`maraberto:occurrence-victim:v1`) e são decifrados só na revelação auditada; a ficha devolve apenas `recorded`.
- **Encerramento (V20):** `responder_id` é quem assumiu o chamado e define o escopo do guarda-vidas (emenda da RN15); `closed_by` preserva quem encerrou. `RESOLVED`/`REFERRED` levam a `CLOSED`, `FALSE_ALARM`/`CANCELLED` aos status homônimos, e `NOT_REQUIRED` no CIOSP só para os dois últimos sem protocolo. Encerrar é uma vez só (409 na segunda); completar depois (CIOSP, vítima) é `PATCH`, que não muda o estado e grava `EDITED`/`CIOSP_REGISTERED`.
- Detalhe de `occurrence_events.detail` e `audit_log` nunca contém PII em claro. Revelar dados de pessoas grava `PERSON_REVEALED` e uma linha de auditoria com o motivo.
- **Listas do console** vêm por `occurred_at DESC, number DESC` (a mais recente primeiro), com `status` opcional como filtro; a ficha separa "em atendimento" de "atendidas" pela mesma regra no cliente. `GET /api/v1/occurrences` é **paginado por cursor** (§7.9.1), não por `OFFSET`; o filtro `emergencyCallId` localiza a ficha aberta pelo ack de um chamado do SOS.

#### 7.9.1 Paginação por cursor (`occurred_at`, `number`)

A lista do console não usa `OFFSET`: entre duas páginas a ocorrência pode ser encerrada (muda de `status`, não de `occurred_at`/`number`), e deslocar a janela repetiria ou pularia registros. O contrato é keyset:

```sql
-- :beforeOccurredAt / :beforeNumber vêm de nextCursor
SELECT … FROM occurrences o
 WHERE (o.occurred_at, o.number) < (:beforeOccurredAt, :beforeNumber)
 ORDER BY o.occurred_at DESC, o.number DESC
 LIMIT :limit + 1;   -- a linha extra decide hasMore sem COUNT
```

- **Parâmetros:** `limit` (padrão 20, teto 100), `status`, `emergencyCallId`, `beforeOccurredAt` e `beforeNumber`. Os dois do cursor vão **juntos**; um sem o outro devolve `400 invalid-request` em RFC 9457, assim como instante não ISO-8601 ou número não inteiro.
- **Resposta:** `items`, `nextCursor` (`occurredAt` + `number` da última linha) e `hasMore`. `nextCursor` é `null` na última página; o cliente devolve o cursor como veio, sem recalcular a chave.
- **Sem índice novo nesta fatia:** o escopo do guarda-vidas usa `idx_occ_responder` (`responder_id, occurred_at DESC`); o escopo global (coordenação/TI) ainda ordena pela chave. A `V22` só entra se um `EXPLAIN (ANALYZE, BUFFERS)` medido no volume real mostrar *sort* caro.
- **Cliente:** a primeira página vem na reconciliação; páginas anteriores só sob demanda ("Carregar mais"), sem duplicar ids já exibidos.

### 7.10 Busca tolerante a erros (ADR-014)

```sql
CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE TABLE search_documents (                -- projeção alimentada por eventos
    kind        VARCHAR(20) NOT NULL,          -- BEACH, POST, MOBILE_BASE, RISK_ZONE, POI
    ref_id      UUID NOT NULL,
    title       TEXT NOT NULL,                 -- como exibir
    title_norm  TEXT NOT NULL,                 -- normalizado na aplicação: NFKC, sem acento, minúsculas
    aliases_norm TEXT NOT NULL DEFAULT '',     -- apelidos e grafias comuns ("Atalaia", "Aracaju")
    location    GEOGRAPHY(Point, 4326),
    state_code  CHAR(2),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (kind, ref_id)
);
CREATE INDEX idx_search_title ON search_documents USING GIN (title_norm   gin_trgm_ops);
CREATE INDEX idx_search_alias ON search_documents USING GIN (aliases_norm gin_trgm_ops);
```

```sql
-- consulta: normalizar a entrada na aplicação antes de enviar (:q)
SELECT kind, ref_id, title,
       GREATEST(word_similarity(:q, title_norm), word_similarity(:q, aliases_norm)) AS score
  FROM search_documents
 WHERE (:q <% title_norm OR :q <% aliases_norm)          -- usa o índice GIN
 ORDER BY score DESC, (location <-> :userPoint) ASC NULLS LAST
 LIMIT 8;
```

- **Normalização na aplicação**, não com `unaccent()` no índice (`unaccent` não é `IMMUTABLE`, o que impede usá-lo em índice sem _wrapper_). A mesma função normaliza entrada e documento.
- Entradas com menos de 3 caracteres usam prefixo (`title_norm LIKE :q || '%'`), pois trigramas funcionam mal em texto muito curto.
- O limiar de similaridade (`pg_trgm.word_similarity_threshold`, padrão 0,6) deve ser **calibrado com um conjunto de teste de grafias erradas** reais (RF37 pede ≥ 95 % no top 3).
- `SearchPort` isola o motor. Um `OpenSearchSearchAdapter` pode ser ligado por perfil sem mexer em quem consome; os critérios para fazer isso estão no ADR-014.
- Busca **no PWA offline** (praias já baixadas) pode usar um índice local pequeno gerado do mesmo `search_documents`, se o orçamento de 300 KB (RNF02) permitir.

### 7.11 Operação de campo (plantão, posição e painel da coordenação)

O painel da coordenação precisa responder "quem está trabalhando, onde e com qual volume" sem transformar o aplicativo em rastreador. A posição é **a última conhecida durante o plantão**, não um histórico de trajeto.

```sql
CREATE TABLE shift_sessions (
    id                     UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                UUID NOT NULL REFERENCES app_users(id),
    post_id                UUID REFERENCES lifeguard_posts(id),
    mobile_base_id         UUID REFERENCES mobile_bases(id),
    beach_id               UUID REFERENCES beaches(id),
    beach_sector_id        UUID REFERENCES beach_sectors(id),
    started_at             TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    ended_at               TIMESTAMPTZ,
    last_position          GEOGRAPHY(Point, 4326),
    last_position_at       TIMESTAMPTZ,
    last_position_accuracy_m NUMERIC(7,1),
    last_seen_at           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_shift_target CHECK (num_nonnulls(post_id, mobile_base_id) <= 1),
    CONSTRAINT chk_shift_end CHECK (ended_at IS NULL OR ended_at >= started_at)
);
CREATE UNIQUE INDEX uq_shift_open  ON shift_sessions (user_id) WHERE ended_at IS NULL;
CREATE INDEX idx_shift_open        ON shift_sessions (user_id) WHERE ended_at IS NULL;
CREATE INDEX idx_shift_scope       ON shift_sessions (beach_id, beach_sector_id, started_at DESC);
```

- `uq_shift_open` impede dois plantões abertos para o mesmo operador (§17, concorrência) e é o índice que a consulta de elegibilidade do SOS usa (§7.5).
- No código atual a tabela de usuários é `operational_users` (`V6`); o DDL acima usa `app_users`, que é o nome do modelo-alvo (§7.3).
- **A `V8` materializa esta tabela** junto de `coverage_radius_m` e do dispatch por destinatário (§7.13). Sem plantão aberto não há como saber "quem está perto", então esta é a primeira dependência do despacho do SOS. O ciclo está implementado em `operations` (`GET /api/v1/dispatch/shifts/targets`, `POST /api/v1/dispatch/shifts`, `GET /api/v1/dispatch/shifts/current`, `PUT /api/v1/dispatch/shifts/current/position`, `POST /api/v1/dispatch/shifts/current/close`).
- **Só estrutura ativa é destino de plantão.** `GET /api/v1/dispatch/shifts/targets` devolve postos fixos (com praia) e bases móveis ativos, com a posição, a origem/precisão/data do ponto e o raio de cobertura; o console só permite abrir plantão nessa lista **ou sem estrutura** (ADR-028). Plantão em posto/base inativo continuaria no banco e sumiria da seleção do SOS sem aviso. O seletor mostra a distância da leitura atual do aparelho até cada destino, para o guarda-vidas saber exatamente onde a base está antes de abrir o turno.
- **A base móvel tem ciclo próprio (ADR-028, substitui a ADR-025).** O plantão aceita **zero ou um** destino (`num_nonnulls(post_id, mobile_base_id) <= 1`, `V23`): posto fixo, base móvel ativa ou nenhuma estrutura. Sem estrutura, a posição do aparelho é obrigatória e é a única referência espacial do turno; o seletor oferece as bases ativas do cadastro (com nome e fotos) em vez de criar uma base nova por turno. Encerrar o plantão — `close` manual, logout ou `IDLE_TIMEOUT` — **não desativa a base**: desativar em campo é decisão explícita do guarda-vidas. A base ativa aparece no mapa público e no de situação na **posição cadastrada**, com ou sem plantão aberto; a posição do turno é do guarda-vidas e é um pin separado. A base que fica **sem nenhum plantão aberto** além de `maraberto.operations.mobile-bases.idle-timeout` (padrão `PT24H`, contado do maior instante entre `updated_at` e o fim do último plantão) é desativada automaticamente pelo `MobileBaseIdleExpiryJob` (`sweep-interval` padrão `PT30M`), com `deactivated_at`, `status_note`, auditoria `STATION_DEACTIVATED` e evento `PostChanged`; reativar continua explícito (ADR-033).
- **Check-in/check-out explícito:** o operador inicia e encerra o plantão; o encerramento remove a posição da visão da coordenação (o histórico fica só como duração, sem trajeto). O `ended_reason` (`MANUAL`, `IDLE_TIMEOUT`, `LOGOUT`) separa o turno encerrado pelo próprio operador do que caiu sozinho, porque os dois casos significam coisas diferentes para a coordenação.
- **Plantão sem sinal de vida cai (`V9`).** `last_seen_at` funciona como *lease*: o console renova a cada 60 s enquanto está aberto e visível (`POST /api/v1/dispatch/shifts/current/heartbeat`, `204`, sem payload, ou a própria atualização de posição) e a elegibilidade do SOS ignora plantão cujo último sinal passou de 15 min. A expiração é **preguiçosa** — avaliada na consulta e na leitura do plantão —, e o `ShiftIdleExpiryJob` apenas carimba `ended_at`/`ended_reason` a cada 10 min nas linhas vencidas (índice parcial `idx_shift_open_last_seen`). Fechar o app à força, desligar o aparelho ou perder rede **encerra o turno**, que é o comportamento correto: um console fechado não vê o alerta (medido no emulador: app minimizado ou tela bloqueada não toca nem notifica) e um "plantão fantasma" continuaria sendo escolhido pelo PostGIS. O único custo é um batimento minúsculo por minuto por console aberto.
- **Atualização da posição:** no início do plantão (GPS do aparelho, com ajuste manual), sob ação explícita ("atualizar minha localização") e por renovação a cada 60 s **enquanto o console está aberto e visível**, com `position_accuracy_m`. Sem _background geolocation_, sem `watchPosition` e sem persistência de coordenada no navegador — a renovação existe para o mapa de situação da coordenação (ADR-026) e para a base móvel não envelhecer além de `position-stale-after` (30 min); é, ao mesmo tempo, o sinal de vida do turno (posição e lease na mesma requisição, com jitter para não sincronizar consoles). Aba escondida não envia nada; se ficar escondida além do lease, o turno cai — e ao voltar o console revalida o plantão e avisa "encerrado por inatividade" em vez de mostrar um turno que não recebe mais chamados.
- **A posição do plantão é o ponto do despacho.** Vale para posto fixo, base móvel e plantão sem estrutura: o raio de cobertura é da estrutura (ou o padrão, no plantão livre), mas a distância medida é a de `last_position` (fallback: posição do posto/base). Um guarda-vidas em campo com o posto cadastrado a 200 km precisa ser escolhido e medido pela posição em que está, não pela ficha da estrutura (§7.5).
- **Privacidade:** `last_position` é dado sensível (RN17) — visível apenas à coordenação do escopo, nunca em listagem pública, log, cache, métrica ou exportação aberta. A posição do posto/base é pública; a do operador não.
- **Painel:** a consulta da coordenação está em §7.11.1. Os contadores usam índices parciais (`occurred_at`, `status`) e podem virar _view_ de leitura; não usar _view materializada_ para SOS/plantão, que precisam ser frescos.
- **Escopo:** `COORDINATOR` vê praias/setores do seu escopo; `ADMIN` vê tudo; `LIFEGUARD` vê o próprio plantão e o posto.

#### 7.11.1 Mapa de situação da coordenação (ADR-026)

`GET /api/v1/management/team` (`COORDINATOR`/`ADMIN`, `Cache-Control: no-store` + `Pragma: no-cache`) é a fonte única da home de `/gestao` e da aba Equipe. Devolve `generatedAt` e a lista de plantões **abertos com lease vivo** (`ended_at IS NULL AND last_seen_at >= now() - 15 min`), ordenada por `last_position_at ASC NULLS FIRST` — quem está sem sinal há mais tempo aparece no topo da lista lateral.

Cada linha traz `shiftId`, `userId`, nome e matrícula (decifrados no módulo `identity` pela porta pública `OperatorProfiles`, porque o cadastro cifra o nome e só o dono do dado o decifra), estrutura (posto fixo, base móvel ou **sem estrutura** desde a ADR-028), praia/setor resolvidos na consulta (`beach_sectors` por `ST_Contains` sobre a última posição, com fallback pela praia do posto), `onShiftSince`, `lastSeenAt`, `leaseAlive`, `lastPosition`, `occurrencesToday`, `fieldAttendedToday`, `signalsToday` e `ciospPending`. No plantão sem estrutura a lista mostra "Sem estrutura vinculada" e o pin usa a posição do turno; o setor, quando existe, vem só da posição.

- **Um ponto, sobrescrito.** `lastPosition` é `ST_Y/ST_X(last_position)` com precisão, instante e `stale` (posição mais velha que `position-stale-after`, 30 min). Não há tabela de trajeto: a posição existe só enquanto o plantão está aberto (RN17).
- **Contadores do dia** usam `date_trunc('day', now())` no fuso do servidor: ocorrências por `occurred_at` com `responder_id = user_id`; atendimentos em campo por `origin = 'FIELD_ATTENDED'`; sinalizações por `flag_updates.set_by`; CIOSP pendente por `ciosp_status = 'PENDING' AND status IN ('OPEN','IN_PROGRESS')` **sem** recorte de dia, porque a pendência é do agora.
- **Encerrar o plantão tira a linha na leitura seguinte.** A consulta filtra `ended_at IS NULL`; lease vencido também some. A home consulta a cada 15 s com a aba visível, então o pin sai em ≤ 15 s do encerramento.
- **`no-store` de ponta a ponta.** A rota responde `no-store`, o cliente não persiste coordenada (nada de `localStorage`/`sessionStorage`) e `features/map` recebe apenas o ponto já lido. Nada de posição de operador em log, métrica, cache ou rota pública.
- **Medição (`EXPLAIN (ANALYZE, BUFFERS)`).** Com o volume de dev (20 plantões, 13 ocorrências, 8 `flag_updates`) o plano é `seq scan` filtrado em `shift_sessions` + `pkey` das estruturas + `idx_sector_geom` no `ST_Contains` + `idx_occ_responder` no contador; execução ≈ 0,3 ms. Nenhum índice novo nesta fatia; reavaliar quando houver centenas de plantões simultâneos.
- **Mapa em camadas (frontend).** A home de `/gestao` é um mapa de tela cheia (`AreaShell flush`) com cinco camadas alternáveis em `useState` (sem storage): guarda-vidas em plantão, postos/bases ativos (`GET /api/v1/stations`), sinalizações vigentes (`GET /api/v1/flags`), **áreas não mapeadas** (`GET /api/v1/unmapped-signals`, ADR-029) e ocorrências que ainda pedem ação (`GET /api/v1/occurrences?active=true`, que filtra `status IN ('OPEN','IN_PROGRESS') OR ciosp_status = 'PENDING'` mantendo o keyset). Todo pin e cada item da lista lateral centralizam o mapa (`flyTo`) e abrem a ficha existente (`StationSheet`, `SignalSheet`, `UnmappedSignalSheet`, `OccurrenceSheet`). Com `beaches` vazia, a home troca o conteúdo pelo convite a `/gestao/importar`. A aba `/gestao/postos` lê e ativa/desativa estruturas por `GET`/`PATCH /api/v1/operations/stations` — a coordenação não precisa do papel `ADMIN`.

#### Bandeira e estruturas (`V15`)

A vigência da sinalização e a visibilidade das estruturas são decididas **na consulta**, não por mutação. Nada é apagado nem desativado por tempo, e nenhum job "expira" bandeira: os jobs existentes só carimbam `ended_at`/`ended_reason` do plantão e sinalizam revisão.

- **`flag_updates` é append-only.** Cada lançamento tem validade própria (padrão `maraberto.flags.validity: PT12H`, teto de 24 h e piso de 0,5 h). Lançar de novo no mesmo escopo fecha o anterior com `closed_at`/`closed_by` sob `pg_advisory_xact_lock(hashtextextended(beach_id || ':' || sector_id))`; a validade original do anterior permanece registrada.
- **Vigente = `closed_at IS NULL AND valid_until > now()`.** É esse predicado que o mapa público usa (`GET /api/v1/flags`); a bandeira vencida continua no histórico e não aparece entre os pins.
- **A ficha não apaga a sinalização.** `GET /api/v1/flags?beachId=<id>&includeExpired=true` devolve o último lançamento de cada escopo (praia inteira e cada setor), mesmo vencido ou encerrado, para a ficha mostrar a última cor com o selo **"desatualizada"** (RN01). `includeExpired` sem `beachId` é `400` em RFC 9457.
- **A lista é da mais nova para a mais antiga.** `GET /api/v1/flags` e o histórico da ficha ordenam por `created_at DESC` (empate por `id DESC`) e o console ordena explicitamente os lançamentos recebidos (`orderedSignals`) — a ordem não depende do banco nem do navegador. O lançamento recém-criado aparece no topo de `/operador/sinalizacao` sem recarregar.
- **Bandeira por setor, fallback para a área.** `sector_id` nulo vale para a praia inteira; setor sem lançamento próprio herda a bandeira da praia na ficha. Dois setores podem ter o mesmo nome — o escopo é o `sector_id`.
- **O pin não é a posição do operador.** Lançamento de setor usa o centroide do setor; lançamento da área usa `ST_PointOnSurface(boundary)`. A posição do guarda-vidas continua fora da resposta pública (RN17).
- **Estruturas têm estado explícito.** `lifeguard_posts` e `mobile_bases` ganham `active`, `deactivated_at` e `status_note`: posto inativo some do mapa público e da lista de destinos do plantão, e o histórico de plantões/ocorrências continua apontando para a linha. Reativar limpa `deactivated_at` e **preserva** a nota.
- **Base móvel só existe no mapa com plantão vivo.** A consulta pública usa `last_position` do plantão aberto (fallback: posição cadastrada) e exige `last_seen_at` dentro do lease. Sem turno aberto ou com lease vencido, a base some; nada é apagado.
- **O console de campo não perde o cadastro.** `GET /api/v1/operations/stations` (`LIFEGUARD`/`COORDINATOR`/`ADMIN`) devolve todas as estruturas, inclusive a base móvel sem plantão vivo e as desativadas, com posição, origem, precisão, data e fotos. A tela `/operador/postos` calcula a distância de uma leitura pontual do aparelho e mostra a coordenada e o "como chegar"; ler a lista não amplia a permissão de escrita — ativar/desativar em campo continua restrito à estrutura do próprio plantão (ADR-024).
- **Polling do cliente e atualização sem F5.** O mapa consulta estações/sinalização a cada 30 s e zonas de risco/ficha a cada 60 s, pausa com a aba escondida e revalida na hora ao voltar o foco (`visibilitychange`) e à reconexão (`online`). O servidor é a fonte da verdade: `FlagChanged` e `PostChanged` são publicados na transação, limpam o cache de leitura pública depois do commit e a resposta pública usa `Cache-Control: no-cache` para o navegador revalidar. Não há WebSocket para banhistas. O `MapView` reconcilia os pinos existentes por `id` — adiciona, remove ou atualiza no lugar, sem recriar o mapa nem resetar a câmera.

#### Sinalização e estruturas ancoradas no aparelho (`V16`, ADR-023)

A operação de campo tem **duas formas** de dizer onde a sinalização está, e as duas convivem no mesmo endpoint (`POST /api/v1/operations/flags`):

- **Por escopo:** `beachId` + `sectorId` opcional, escolhidos no console. É a sinalização geral da área.
- **Por localização:** `latitude`/`longitude` (+ `accuracyMeters`) da leitura atual do aparelho. O servidor resolve o escopo em `beach_sectors` por `ST_Contains` (`ORDER BY display_order, id LIMIT 1`, a mesma regra da amostra de ocupação) e, sem setor, em `beaches.boundary`. Ponto fora de qualquer área mapeada **não é recusado** desde a ADR-024: a resposta é `201` com `outcome=UNMAPPED` e o registro vai para `unmapped_signals`, na fila da coordenação. Desde a ADR-029 o mesmo registro também vira **alerta de área não mapeada** no mapa público e no de situação enquanto estiver `PENDING` e dentro da validade — sem praia, setor ou ficha de área.

O ponto enviado é da **sinalização** (a bandeira plantada ali), não do guarda-vidas: `signal_position` guarda uma coordenada por lançamento, `position_source` registra a origem (`SCOPE`/`DEVICE_GPS`) e a resposta pública usa `COALESCE(signal_position, centroide do setor / ST_PointOnSurface(área))` como pin. Não existe histórico de deslocamento — a posição do operador continua sendo a do plantão (§7.11, RN17).

**Estruturas (postos e bases)** ganham o mesmo tratamento: `position_source`, `position_accuracy_m` e `position_updated_at` em `lifeguard_posts`/`mobile_bases`, mais `POST /api/v1/operations/stations` (cadastro na posição atual) e `PATCH /api/v1/operations/stations/{kind}/{id}/position` (reposição), ambos para `LIFEGUARD`/`COORDINATOR`/`ADMIN`. A TI mantém o cadastro administrativo em `/api/v1/admin/stations`; o painel mostra origem, precisão e data do ponto para julgar a confiança. A ativação em campo e a foto da estrutura chegaram na ADR-024 (`V18`/`V19`).

**Foto da sinalização** (`media_assets` + `flag_media`, até 3 por lançamento, na ordem de exibição): o upload passa pelo backend (`POST /api/v1/media`, multipart ou JSON em base64), é **re-codificado** pelo `ImageNormalizer` (maior lado 1600 px, JPEG 0,85, EXIF/GPS descartados) e servido em `GET /api/v1/media/{id}` com `ETag`/`304` e cache imutável de 30 dias. O binário do aparelho nunca é guardado como chegou. A foto pertence ao lançamento: some do mapa junto com a bandeira vencida e continua na ficha enquanto o lançamento existir. Ninguém anexa a foto de outro operador — o `MediaCatalog` confere dono e existência antes do `INSERT`.

#### Área não identificada e estrutura em campo (`V18`/`V19`, ADR-024)

**Lançar fora do mapeamento não é erro.** Quando o ponto do lançamento por localização não cai em nenhuma área ativa, `POST /api/v1/operations/flags` responde **`201` com `outcome=UNMAPPED`** e grava em `unmapped_signals` (+ `unmapped_signal_media`, até 3 fotos). `flag_updates` não recebe linha e `GET /api/v1/flags` não lê a tabela: a área continua não mapeada. O registro guarda um ponto por lançamento (não um trajeto), a cor pretendida, a observação, a matrícula de quem reportou e o posto do plantão. Desde a ADR-029, `valid_until` (mesma regra de validade da bandeira, `V23`) alimenta um alerta próprio no mapa, descrito abaixo.

- **Alerta no mapa (`GET /api/v1/unmapped-signals`, ADR-029).** Público, com `Cache-Control: public, max-age=30`, devolve somente `status = 'PENDING' AND valid_until > now()`, do mais recente para o mais antigo. O pin é o ponto do lançamento, com a cor lançada e as fotos do registro; não há `beachId`, setor nem herança. O mapa de situação da coordenação tem a camada "Áreas não mapeadas" (chave `unmapped`), desligável em memória, e a ficha do alerta abre a triagem. Vencido ou decidido, o pin sai; a linha permanece na fila.
- **Triagem humana:** `GET /api/v1/management/unmapped-signals?status=&limit=` e `POST /api/v1/management/unmapped-signals/{id}/decision` (`COORDINATOR`; `ADMIN` como superusuário técnico). Decisões: `IDENTIFIED` (associa área ativa e, opcionalmente, setor dela), `NEEDS_MAPPING` (pede novo KML), `DISCARDED` (encerra sem ação) e `PENDING` (reabre). A linha nunca é apagada; a decisão tem autor e data. A fila é a fonte completa: mostra `validUntil` e avisa quando o alerta já saiu do mapa.
- **A área mais próxima é sugestão calculada na consulta** (`ST_Distance`), nunca vínculo automático: proximidade não identifica o local (um ponto de rio pode estar a poucas centenas de metros de uma praia oceânica).
- **O que é público e o que é sensível (RN17).** O alerta expõe coordenada do lançamento, cor, observação, horário e fotos — é o que o banhista precisa ver para evitar o ponto. Matrícula, posto do relator e o histórico de decisões continuam só na rota autenticada da coordenação; nada disso entra em log, métrica ou exportação.

**Ativação/desativação em campo.** `PATCH /api/v1/operations/stations/{kind}/{id}` (`{active, statusNote}`) permite ao `LIFEGUARD` alternar **a estrutura do próprio plantão aberto** — fora dele, `403 station-outside-shift`. `COORDINATOR`/`ADMIN` alternam qualquer estrutura; a TI mantém `/api/v1/admin/stations`. Desativar carimba `deactivated_at` + nota e tira o pin do mapa na hora; reativar limpa a data e **preserva** a nota. Nada é apagado: plantões e ocorrências continuam apontando para a linha. `GET /api/v1/operations/stations/{kind}/{id}` devolve a estrutura mesmo desativada para o console oferecer "Reativar".

**Foto da estrutura.** `lifeguard_post_media` e `mobile_base_media` (`V19`) ligam até 3 `media_assets` a cada posto/base, com o mesmo `ImageNormalizer` e o mesmo `GET /api/v1/media/{id}`. `CreateStationRequest.mediaIds` recebe as fotos já enviadas; `photoUrls` aparece em `PublicStation` (mapa/ficha) e em `StationAdminView` (painel e console de campo). A foto é da estrutura, não do operador. O visualizador é o `shared/components/PhotoGallery.tsx`, usado pela sinalização, pelo posto e pela base.

### 7.12 Geoindexação do SOS

O SOS é o fluxo mais sensível a latência (RNF01: p95 < 3 s) e o único que **escolhe destinatários por posição**. Geoindexação aqui não é "criar índice espacial em tudo": é garantir que as consultas que filtram por área usem GiST e que as que não filtram continuem em B-tree. A decisão está registrada na [ADR-017](adr/017-geoindexacao-do-sos.md).

| Consulta do caminho de SOS                                   | Coluna indexada                                                          | Índice            | Operador espacial                             |
| ------------------------------------------------------------ | ------------------------------------------------------------------------ | ----------------- | --------------------------------------------- |
| Plantões elegíveis no raio do chamado (§7.5, RF07/RF21)       | `shift_sessions.last_position` (fallback: `lifeguard_posts.location`) com plantão aberto | **B-tree parcial** (`V8`) | `ST_DWithin` sobre `geography` (sem GiST) |
| Geofence: o chamado caiu dentro da praia (+ margem)?          | `beaches.boundary` — `geometry(Polygon,4326)`                             | **GiST** (V1)     | `ST_Contains` / `ST_DWithin` sobre `geography` |
| Zona de risco no ponto do chamado (contexto do alerta)        | `critical_zones.geometry` — `geometry(Polygon,4326)`                       | **GiST** (V1)     | `ST_Contains`                                 |
| Chamados recentes numa área (dedupe, painel, calor por trecho) | `emergency_calls.location` — derivada de `latitude`/`longitude`            | **GiST** (V8)      | `ST_DWithin` + janela de tempo                |
| Fila de chamados sem ack (escalonamento, §8.1)                | `emergency_calls.created_at` com filtro de `status`                        | B-tree **parcial** | — (não é consulta espacial)                   |

**Coluna geográfica derivada.** A verdade continua em `latitude`/`longitude` (`double precision`), porque despacho e geofence precisam do valor exato e a ADR-012 veda cifrar a mesma coluna usada para consulta espacial. Em vez de duplicar a escrita (e arriscar divergência), o banco deriva o ponto:

```sql
-- PostGIS: ST_MakePoint(longitude, latitude) — nesta ordem. Trocar os dois é o
-- erro clássico que joga o chamado no oceano.
ALTER TABLE emergency_calls
    ADD COLUMN location GEOGRAPHY(Point, 4326)
    GENERATED ALWAYS AS (
        ST_SetSRID(ST_MakePoint(longitude, latitude), 4326)::geography
    ) STORED;

CREATE INDEX idx_emergency_calls_location
    ON emergency_calls USING GIST (location);
```

- `ST_MakePoint`, `ST_SetSRID` e o cast para `geography` são `IMMUTABLE`, requisito de coluna gerada — validado em PostgreSQL 16 + PostGIS: com a coluna e o índice criados em transação revertida sobre a tabela real, o `EXPLAIN (ANALYZE, BUFFERS)` mostrou `Index Scan using idx_emergency_calls_location` com `Index Cond: (location && _st_expand(...))`.
- Nada muda no ORM: a coluna não é mapeada, não é escrita pela aplicação e não aparece em DTO.
- `geography` e não `geometry`: `ST_DWithin` sobre `geometry` em 4326 mede **graus**, não metros (§7.2, item 6).

**Plantões elegíveis (raio em metros, todos os plantões no raio).**

```sql
WITH sos AS (
    SELECT CAST(ST_SetSRID(ST_MakePoint(:longitude, :latitude), 4326) AS geography) AS point
)
SELECT s.id,
       ST_Distance(COALESCE(s.last_position, p.location), sos.point) AS distance_m
FROM shift_sessions s
JOIN sos ON TRUE
JOIN lifeguard_posts p ON p.id = s.post_id AND p.active
WHERE s.ended_at IS NULL
  AND ST_DWithin(COALESCE(s.last_position, p.location), sos.point,
                 COALESCE(p.coverage_radius_m, 2000));
```

- **Sem GiST nesta consulta, de propósito.** O predicado é sobre `COALESCE(last_position, location)` — expressão que nenhum índice espacial da estrutura atende. Quem seleciona o conjunto é o índice **parcial** de plantão aberto (`idx_shift_post_open`/`idx_shift_base_open`, `V8`), com a estrutura por chave primária. Com centenas de plantões abertos por instalação isso é barato; medir antes de "otimizar" com GiST em `last_position` (§7.6).
- **Prefiltro espacial da estrutura seria errado.** Um `ST_DWithin(p.location, …)` constante descarta o plantão cujo posto está longe e cujo operador está no local do chamado — exatamente o caso real que fez um chamado a poucos metros aparecer com 207 km. O envelope `maraberto.dispatch.search-radius-m` foi removido junto com o prefiltro.
- Se nenhum plantão estiver no raio, o _fallback_ é KNN puro (`ORDER BY COALESCE(last_position, location) <-> point LIMIT :fallback_recipients`, padrão 3, sem `ST_DWithin`): o chamado nunca fica sem destinatário. O KNN também ordena sobre a expressão, sem índice.
- `coverage_radius_m` é por posto (coluna da `V8`); nulo cai no raio padrão `maraberto.dispatch.default-coverage-radius-m`. A coluna e a coluna gerada de `emergency_calls` entraram na mesma migração (`V8`).
- `max-recipients` (padrão 50) é **teto de segurança** do `INSERT`, não critério de escolha: todos os plantões no raio recebem despacho.

**Medição (PostgreSQL 16 + PostGIS 3.4, tabela sintética).**

| Cenário | Consulta | Plano | Tempo |
| ------- | -------- | ----- | ----- |
| 5.000 postos | `ST_DWithin` com `COALESCE(coverage_radius_m, …)` por linha (desenho antigo, decidindo pelo posto) | `Seq Scan`, 76 linhas | **14,3 ms** |
| 5.000 postos | prefiltro constante de 10 km + raio real (desenho antigo) | `Index Scan` no GiST | **1,7 ms** |
| 20.000 posts, 20.000 usuários, 196 plantões | consulta completa (`posts → shifts → users`) | `Nested Loop` a partir do GiST | **8,0 ms** |
| 20.000 posts, 3.185 plantões | consulta completa | `Bitmap Index Scan` no GiST | **16,6 ms** |

As duas primeiras linhas são o desenho **anterior**, que decidia pelo posto: serviram para justificar o prefiltro constante e continuam aqui como registro. A consulta atual parte de `shift_sessions` e faz o join por PK, então o plano dela precisa ser remedido com o volume real de plantões abertos — o custo absoluto esperado é baixo (centenas de linhas), mas a regra da §7.6 continua valendo: `EXPLAIN (ANALYZE, BUFFERS)` antes de qualquer índice novo.

**Chamados recentes na área** (dedupe de duplo toque, painel da coordenação, calor por trecho):

```sql
SELECT id, status, created_at
FROM emergency_calls
WHERE created_at >= NOW() - INTERVAL '30 minutes'
  AND ST_DWithin(location, :sos_point::geography, 300)
ORDER BY created_at DESC
LIMIT 20;
```

A janela de tempo reduz o conjunto e o GiST resolve o raio; o plano real (medido) usa `Index Scan using idx_emergency_calls_location` — não existe índice parcial que sirva para `created_at` sozinho, então a ordem dos predicados é decisão do planner, sempre conferida com `EXPLAIN`.

**Regras de uso**

- **Geofence não bloqueia o SOS.** Fora da praia ou sem permissão de localização, o chamado é gravado e despachado do mesmo jeito; o resultado do `ST_Contains` só marca `outside_area` para triagem e priorização. Gate de geofence contraria a ADR-001 e o RNF01.
- **Sem índice espacial onde não há consulta espacial.** Busca por `id`, `client_request_id` ou `status` é B-tree; um GiST em ponto de tabela escrita uma vez e lida por chave só custa escrita e _bloat_.
- **Medir antes de criar.** Toda consulta acima entra com `EXPLAIN (ANALYZE, BUFFERS)` no PR; sem plano usando o índice e ganho medido, o índice não entra (§7.6).
- **Manutenção.** `emergency_calls` é tabela de alto volume e pouca atualização: monitorar _bloat_ do GiST e revisar o índice se ele não for usado por nenhuma consulta real (`pg_stat_user_indexes.idx_scan`).
- **Privacidade.** A coluna derivada não amplia exposição: sai do mesmo dado já armazenado e herda a restrição de `latitude`/`longitude` (ADR-012) — nunca em listagem pública, GeoJSON, log, cache, métrica ou exportação. Índice não é superfície de API.
- **Estado atual:** a `V8` adiciona a coluna gerada `location` e o GiST `idx_emergency_calls_location`, já usados pela consulta de elegíveis (`operations.infra.JdbcEligibleRespondersRepository`), que roda na transação do SOS.

### 7.13 Despacho do SOS: quem notificar e como entregar

São **duas decisões diferentes**, e misturá-las é a origem da maior parte dos erros de despacho:

| Pergunta                                    | Quem responde                                          | Onde vive                             |
| ------------------------------------------- | ------------------------------------------------------ | ------------------------------------- |
| Quem deve ser notificado neste chamado?     | **PostGIS** (verdade única, por chamado)               | `emergency_dispatches` por destinatário |
| Como a mensagem chega até essa pessoa?      | Transporte (STOMP, Web Push, RabbitMQ opcional)         | porta `SosNotifierPort` em `realtime`  |
| Quem assumiu o chamado?                     | Banco, por _compare-and-set_                            | `emergency_calls` + `emergency_dispatches` |
| Quem é notificado se ninguém assumir?       | Banco, por escada de anéis (5→20 km, `V10`)             | `emergency_calls.escalation_step` + índice parcial `idx_emergency_calls_escalation` |

**Regra dura:** o broker **não** filtra geografia. Routing key por geohash/célula erra a fronteira da célula, não acompanha raio por posto, não sabe que a base móvel se deslocou e não tem KNN de fallback (ADR-018). O filtro espacial fica em um lugar só: a consulta da §7.5, dentro da transação do SOS.

```sql
-- V8 (aplicada): emergency_dispatches deixa de ser "um pendente por chamado"
-- e passa a ser a prova de notificação, uma linha por destinatário.
-- A §7.3 já previa uma linha por posto (post_id); os nomes físicos seguem a V3
-- (emergency_call_id) e ganham recipient_* porque base móvel e operador também recebem.
ALTER TABLE emergency_dispatches
    ADD COLUMN round              SMALLINT NOT NULL DEFAULT 1,
    ADD COLUMN recipient_post_id  UUID REFERENCES lifeguard_posts(id),
    ADD COLUMN recipient_base_id  UUID REFERENCES mobile_bases(id),
    ADD COLUMN recipient_user_id  UUID REFERENCES operational_users(id),
    ADD COLUMN distance_m         NUMERIC(8,1),
    ADD COLUMN position_stale     BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN notified_at        TIMESTAMPTZ,
    ADD COLUMN acknowledged_at    TIMESTAMPTZ,
    ADD COLUMN cancelled_at       TIMESTAMPTZ;

-- a V3 é imutável; o dispatch antigo (sem destinatário) é dado de desenvolvimento
ALTER TABLE emergency_dispatches DROP COLUMN assigned_post_id;
ALTER TABLE emergency_dispatches
    ADD CONSTRAINT ck_emergency_dispatches_recipient CHECK (
        num_nonnulls(recipient_post_id, recipient_base_id, recipient_user_id) >= 1)
    NOT VALID;

CREATE UNIQUE INDEX uq_emergency_dispatches_recipient
    ON emergency_dispatches (emergency_call_id, round,
                             COALESCE(recipient_post_id, recipient_base_id, recipient_user_id));
CREATE INDEX idx_emergency_dispatches_pending
    ON emergency_dispatches (created_at) WHERE status = 'PENDING';
CREATE INDEX idx_emergency_dispatches_unacked
    ON emergency_dispatches (created_at) WHERE status IN ('PENDING', 'NOTIFIED');

-- colunas de ciclo de vida que o ack precisa (alvo da §7.3)
ALTER TABLE emergency_calls
    ADD COLUMN assigned_post_id UUID REFERENCES lifeguard_posts(id),
    ADD COLUMN acknowledged_at  TIMESTAMPTZ,
    ADD COLUMN version          BIGINT NOT NULL DEFAULT 0;
```

O `NOT VALID` da constraint de destinatário é deliberado: a `V3` já está aplicada e pode conter despachos antigos sem destinatário em bancos de desenvolvimento. A regra vale para toda linha nova e pode ser validada depois de uma limpeza.

- **Seleção dentro da transação do SOS.** A consulta da §7.5 roda em milissegundos e o `INSERT` de um despacho por plantão elegível é barato; o custo de não fazer isso é notificar depois, fora da verdade, e não conseguir provar quem foi avisado. **Todos os plantões abertos dentro do raio recebem despacho** (o teto `max-recipients=50` existe só para raio mal configurado); o KNN de fallback é limitado (`fallback-recipients=3`) porque ali é degradação, não a regra. A chamada é registrada de qualquer forma: falha da consulta espacial cai no KNN puro e, no limite, na coordenação (RN03). **A geoindexação nunca bloqueia o salvamento do SOS.** A seleção roda em `REQUIRES_NEW`: um erro de SQL nela não aborta a transação que gravou o chamado.
- **Um evento de outbox por destinatário**, com `messageId = dispatchId`. Reenviar o mesmo `dispatchId` não duplica alerta: o consumidor é idempotente por `dispatchId` e o console deduplica por `callId`. A outbox usa lease (`claimed_at`, `maraberto.emergency.outbox.claim-lease`): reivindicar, publicar e marcar acontecem em transações curtas, então a publicação nunca segura o lock das linhas.
- **Ack por _compare-and-set_:** `UPDATE emergency_calls SET status = 'ACKNOWLEDGED', assigned_post_id = ?, version = version + 1 WHERE id = ? AND status = 'DISPATCHED'`. O primeiro vence; os demais recebem `409` com o tipo `call-already-acknowledged`. Quem recebeu o alerta mas perdeu a corrida também recebe `409`; `403` (`call-not-assigned`) é só para quem nunca foi despachado. O ack fecha `acknowledged_at` no vencedor, cancela os demais despachos e publica o cancelamento após o commit.
- **Assumir não apaga o chamado.** `GET /api/v1/dispatch/calls` é a fila de disputa (só `DISPATCHED` com o despacho em `PENDING`/`NOTIFIED`); `GET /api/v1/dispatch/calls/assigned` devolve o **atendimento em curso** do operador (`c.status IN ('ACKNOWLEDGED', 'EN_ROUTE', 'ON_SCENE')` e `d.status = 'ACKNOWLEDGED'`), com `acknowledgedAt` e a mesma coordenada restrita. As duas listas saem **da mais nova para a mais antiga** no servidor (`created_at DESC, id DESC` na fila; `acknowledged_at DESC, id DESC` no atendimento) e o cliente reaplica a mesma ordenação (`sortOpenCalls`/`sortAssignedCalls`) ao renderizar, para que um frame de tempo real, o push ou um polling parcial não mudem a lista sozinhos; o alerta segue a mesma ordem da fila, não a proximidade. É essa rota que mantém a localização do banhista na mesa depois do ack: o console mostra a **rota até o banhista** (deep link `https://www.google.com/maps/dir/?api=1&destination=lat,lon`, aberto só no clique, `rel="noreferrer"`) e é dela que nasce a ocorrência operacional (`occurrences`, ADR-013). Sem isso, o endereço do chamado desapareceria no instante em que alguém o assume — e a ficha do CIOSP perderia a referência.
- **Distância atual, não a da abertura.** O `distance_m` do despacho é a foto do instante do SOS; depois do ack o guarda-vidas se desloca. Por isso `/calls/assigned` também devolve `currentDistanceMeters` (`ST_Distance(sh.last_position, c.location)` da **última posição do plantão** até o ponto do banhista), `currentPositionAt` e `currentPositionStale` (mesmo `maraberto.dispatch.position-stale-after`). O console reconcilia de 10 em 10 s e mostra a distância em destaque ("Distância agora"), com a hora da posição — é o que permite decidir entre deslocamento **a pé ou de veículo**. Sem posição no plantão, a distância da abertura é o fallback explícito ("na abertura do chamado"); posição desatualizada é avisada, nunca apresentada como "de você".
- **Coordenada só em rota autenticada e só por gesto.** O frame STOMP, o log, a outbox e a notificação continuam sem coordenada; o ponto chega por `/calls` e `/calls/assigned` (destinatário + papel) e só sai do navegador para o app de mapas quando o operador toca em "Abrir rota". O console avisa isso na própria ficha.
- **Encerrar o atendimento é a transição, não abandonar.** O card "Em atendimento por você" tem **"Encerrar atendimento"**, que abre no próprio card um **formulário enxuto** (desfecho + relato) — o guarda-vidas não troca de tela no meio do atendimento. O console localiza a ficha pareada por `GET /api/v1/occurrences?emergencyCallId=…&limit=1` e envia o mesmo `POST /api/v1/occurrences/{id}/close`, que grava relato/desfecho e fecha o chamado do SOS na mesma transação (`V20`); a ficha completa (`/operador/ocorrencias`) continua sendo a via para protocolo do CIOSP, vítima e observações. Depois do encerramento o console recarrega `/calls/assigned` e a reconciliação de 10 s tira o card sem F5. Chamado ainda sem ocorrência (listener atrasado ou falho) ou transição em `409` mostra o erro no card e **não** trava a tela nem some com o atendimento; a reconciliação de ocorrências cobre a criação atrasada. Não existe endpoint para "sumir" com o chamado.
- **Escalonamento no banco, não no broker.** `SosEscalationJob` (`@Scheduled`, 10 s) reivindica por `FOR UPDATE SKIP LOCKED` sobre `idx_emergency_calls_escalation`: `DISPATCHED` com `next_escalation_at <= NOW()` abre o próximo anel que encontrar alguém — 5, 7, 10, 12, 15 e 20 km por padrão — e, esgotada a escada, aciona a coordenação. O `SKIP LOCKED` já resolve múltiplas instâncias; não há timer em memória nem ShedLock. Mensagem com _delay_ no Rabbit seria estado invisível: não aparece no painel, não sobrevive a _restart_ e não é auditável.
- **Canais redundantes e independentes:** destino STOMP por usuário, Web Push e _polling_ de reconciliação (`GET /api/v1/dispatch/calls` a cada 10 s). Qualquer um sozinho tem de entregar; **nenhum** é fonte da verdade.
- **Autenticação do WebSocket:** o JWT é validado no frame `CONNECT` (`StompAuthenticationInterceptor`, com `identity.api.AccessTokenVerifier`) e a entrega é por usuário. O cliente assina `/user/queue/sos`; o servidor publica em `/queue/sos` via `convertAndSendToUser`. O tópico aberto `/topic/operational.emergency.calls` foi **removido** — sem autorização no socket, "notificar só os próximos" é cosmético.
- **Porta, não acoplamento:** `realtime.api.SosNotifierPort` com adaptadores `StompSosNotifier` (padrão) e `AmqpSosNotifier` (perfil `rabbit`). O `emergency` não importa `realtime` além da porta, e o `@Externalized` do Spring Modulith **não** é usado no SOS (a outbox cifrada própria já é o registro de publicação; ter as duas duplicaria a semântica).

**Publicação da outbox com broker externo.** O `publishPending` reivindica as linhas com lease em uma transação curta, publica **fora** dela e marca `PUBLISHED` em outra transação curta, por `id` e com checagem de status. Com o perfil `rabbit` (passo 5) entram publisher confirms + `mandatory`; a semântica continua _at-least-once_ e, sem confirm, o evento fica `PENDING` e o sweep reenvia.

| Item                | Proposta                                                                   | Por quê                                                                    |
| ------------------- | -------------------------------------------------------------------------- | -------------------------------------------------------------------------- |
| Exchange            | `maraberto.emergency` (topic, durable)                                      | Separa o domínio de emergência do resto.                                   |
| Routing keys        | `sos.notify` e `sos.cancel`                                                 | Semânticas e estáveis; destinatários vão no corpo, já resolvidos pelo banco |
| Filas               | `q.sos.realtime`, `q.sos.push` (+ `*.parking`), DLX `maraberto.emergency.dlx` | Um consumidor por papel; sem uma fila por posto                            |
| Mensagem            | persistente, `messageId = dispatchId`, só ids (`callId`, `dispatchId`, `recipientUserId`, `postId`/`baseId`, `round`) | Sem coordenadas, sem nome de vítima, sem `clientRequestId`                 |
| Consumidor          | ack manual, prefetch baixo, idempotente por `dispatchId`, retry com TTL e DLQ | Reprocessamento seguro e falha visível                                     |
| Contingência        | Rabbit fora → evento `PENDING` + sweep; STOMP direto e polling seguem        | O broker é perfil opcional (ADR-004): nenhum canal pode ser obrigatório     |

- **Teto de distância da notificação (2026-11-11):** `maraberto.dispatch.max-radius-m` (**15 km**) limita o raio efetivo de qualquer posto/base no despacho inicial (`LEAST(raio, teto)`) e também o KNN de fallback. Fora do teto, o chamado vai para a coordenação em vez de acordar um guarda-vidas que não chega a tempo.
- **Escalonamento por anéis (2026-11-11, `V10`):** quando ninguém assume em 20 s, o chamado é reaberto para anéis de 5, 7, 10, 12 e 20 km — todos configuráveis em `maraberto.dispatch.escalation.rings`; anéis vazios são pulados, quem já recebeu não é reavisado e o fim da escada aciona a coordenação. A decisão continua no banco (`escalation_step`/`next_escalation_at`); o job só pergunta "quem ainda não foi avisado dentro deste anel?".
- **Estado da implementação (2026-11-11):** passos 1–4 e 6 concluídos — `V8` aplicada (`shift_sessions`, `coverage_radius_m`, coluna gerada + GiST, dispatch por destinatário), consulta de elegíveis em `operations.infra.JdbcEligibleRespondersRepository` (todos os plantões no raio, com a **posição do plantão** decidindo a distância e a estrutura só como fallback; KNN de fallback; `position_stale` para posto e base móvel, inclusive quando nunca reportaram), despacho na transação do SOS com um evento de outbox por destinatário, STOMP autenticado por JWT no `CONNECT` e ack por CAS com cancelamento dos demais. No frontend, o console do operador (`/operador`) consome `GET /api/v1/dispatch/calls`, assume por `POST …/ack` (tratando `409`/`403`), assina `/user/queue/sos` por STOMP, reconcilia por _polling_ de 10 s e abre **popup, sirene e notificação do sistema** ao receber o despacho; o chamado assumido continua na mesa em "Em atendimento por você" (`GET …/calls/assigned`) com rota até o banhista e **distância agora** (calculada da última posição do plantão, com hora da posição, para decidir entre a pé e veículo), e o check-in de plantão exige a posição do aparelho (sem ela o despacho mede pelo cadastro da estrutura). Falta: perfil `rabbit` com confirms/DLQ, Web Push com o app fechado, métricas, sonda e k6. O encerramento do atendimento chegou na `V20` (a ocorrência fecha o chamado do SOS na mesma transação). Escalonamento por anéis implementado na `V10` (`SosEscalationTests`). Testes de elegibilidade: `SosDispatchEligibilityTests`; ack e atendimento em curso: `EmergencyDispatchAckTests`.
- **Ordem de implementação:** (1) `V8` com `shift_sessions`, `coverage_radius_m`, coluna gerada + GiST e dispatch por destinatário — **feito**; (2) consulta de elegíveis com `EXPLAIN (ANALYZE, BUFFERS)` no PR — **feito**; (3) dispatch na transação + fan-out STOMP autenticado, **sem Rabbit** — **feito**; (4) ack por CAS e cancelamento — **feito**; (5) perfil `rabbit` com confirms e Testcontainers; (6) Web Push e escalonamento; (7) métricas, sonda e k6. Cada passo entra com a documentação no mesmo PR. Detalhes e alternativas na [ADR-018](adr/018-selecao-de-destinatarios-e-entrega-do-sos.md).
- **Métricas do despacho:** `sos_time_to_notify_seconds` (do commit à notificação), `sos_unacked_current`, `sos_dispatches_by_round_total`, `sos_dispatch_without_recipient_total` (fallback acionado) e, no perfil `rabbit`, profundidade de DLQ e taxa de retry.

---

### 7.14 Analytics e relatórios PDF assíncronos (ADR-035)

- **Views canônicas (`V44`)**: `analytics_sos_calls_v` (SOS reais com praia/setor resolvidos por ocorrência ou contenção espacial e tempos derivados), `analytics_occurrences_v` (ocorrências com `severe`), `analytics_flag_intervals_v` (`ends_at = COALESCE(closed_at, valid_until)`) e `analytics_shift_coverage_v` (plantão com praia resolvida por coluna, posto/base ou contenção espacial). As consultas de `/api/v1/management/analytics/**` e dos relatórios usam essas views para não duplicar a resolução territorial nem os derivados.
- **Materialized view `analytics_hourly_mv`**: rollup horário UTC por praia de SOS e ocorrências (agregados aditivos), com índice único `(bucket_hour, beach_key)` para `REFRESH MATERIALIZED VIEW CONCURRENTLY`. O `AnalyticsMaterializedViewRefreshJob` usa `pg_try_advisory_lock` e `REFRESH CONCURRENTLY` (fora de transação explícita). A MV alimenta o consolidado diário do PDF e nunca o caminho crítico do SOS; pode apresentar defasagem de minutos.
- **Tabela `analytics_reports`**: fila e histórico. Guarda `requested_by`, status (`PENDING`, `PROCESSING`, `READY`, `FAILED`, `EXPIRED`), janela e parâmetros congelados (`timezone`, `beach_id`/`sector_id` como snapshots sem FK, `scope_label`, `unrestricted`, `granularity`, `heatmap_*`), ponteiro do objeto (`storage_bucket`, `storage_key UNIQUE`, `filename`, `content_type`, `size_bytes`), `attempts`, `error_message`, timestamps e `expires_at`. Índices parciais para fila `PENDING`, `PROCESSING` e expiração `READY`.
- **Pedido e worker**: `POST /api/v1/management/analytics/reports` responde `202` sem rodar consulta analítica pesada; apenas valida filtros (`AnalyticsService.resolveFilter`), enfileira e audita (`ANALYTICS_REPORT_REQUESTED`). A aba de Relatórios PDF oferece datas inicial e final próprias, inclusivas, convertidas para o intervalo semiaberto UTC `[from, to)` (máximo de 366 dias), e usa o mesmo seletor de área e camada do mapa de calor. O `AnalyticsReportWorker` (job `@Scheduled`, `report-batch-size` padrão 1) reivindica com `UPDATE ... FROM (SELECT ... FOR UPDATE SKIP LOCKED)`, aberto em transação curta e serializado por `pg_try_advisory_lock` entre instâncias. A fotografia de todos os blocos é capturada em uma transação somente leitura `REPEATABLE READ` com `SET LOCAL statement_timeout` e `lock_timeout`; o PDF é renderizado e enviado ao object storage fora da transação. Falhas incrementam `attempts` (volta a `PENDING` até `report-max-attempts`, padrão 3, depois `FAILED`); pedidos presos em `PROCESSING` além de `report-stale-processing` voltam à fila. O job de limpeza remove objetos vencidos e expurga histórico terminal antigo (`ANALYTICS_REPORT_EXPIRED`).
- **PDF e armazenamento**: renderização com OpenPDF 3.0.8 (fixado no `gradle.lockfile`), em pt-BR, com cabeçalho/rodapé, paginação, tabelas de todos os blocos e limites configuráveis de células do mapa de calor e pontos de série (o total omitido é informado no documento). O arquivo é gravado no bucket configurado (`maraberto.analytics.report-bucket`, padrão o mesmo Garage da mídia) sob `analytics-reports/AAAA/MM/<reportId>.pdf`; não há URL pública: `GET .../reports/{id}/download` exige `COORDINATOR`/`ADMIN`, aplica escopo do solicitante (ADMIN vê todos), responde `404`/`409`/`410` em RFC 9457 e registra `ANALYTICS_REPORT_DOWNLOADED`. Todo PDF é agregado, sem PII nem coordenadas individuais de cidadãos (ADR-012). Retenção padrão de 30 dias (`P30D`) e expurgo de terminais após 7 dias.
- **Concorrência e custo**: parâmetros `maraberto.analytics.report-*` (bucket, prefixo, retenção, lote, tentativas, timeouts, tetos do PDF) e `mv-refresh-*`. Em testes de integração, os jobs periódicos usam intervalo longo e são disparados explicitamente para não interferir em classes que compartilham o PostGIS.

## 8. Fluxos críticos

### 8.1 SOS (caminho crítico)

```mermaid
sequenceDiagram
    autonumber
    participant B as Banhista (PWA)
    participant N as Nginx
    participant E as emergency
    participant DB as PostgreSQL
    participant R as realtime
    participant RD as Redis
    participant G as Guarda-vidas (PWA ops)
    participant J as Job de escalonamento

    B->>N: POST /api/v1/emergency-calls (client_request_id, lat, lon, accuracy)
    N->>E: encaminha (rate limit via Redis)
    E->>DB: postos/bases elegíveis no raio (GiST: ST_DWithin + KNN, §7.5)
    E->>DB: TX única: insere call + 1 dispatch por destinatário + audit + outbox
    DB-->>E: commit
    E-->>B: 201 {callId, status=DISPATCHED}
    Note over E,R: após o commit, cada dispatch vira uma notificação
    E->>R: evento por destinatário (dispatchId)
    R->>RD: publish no canal do posto
    RD-->>G: WebSocket /user/queue/sos (alerta + som)
    R->>G: Web Push (tela bloqueada)
    G->>E: PATCH /emergency-calls/{id}/ack
    E->>DB: UPDATE ... WHERE status='DISPATCHED' (compare-and-set)
    E->>R: sos.cancel para os demais destinatários
    E-->>B: status ACKNOWLEDGED (polling/SSE)
    J->>DB: a cada 5 s: DISPATCHED sem ack > 20 s?
    J->>E: escalar (round 2: raio maior + coordenação)
```

**Pontos de projeto**

1. **Persistir antes de notificar.** O 201 só volta depois do commit. Se o app cair em seguida, o Outbox republica o evento na reinicialização.
2. **Idempotência.** `client_request_id` evita SOS duplicado por duplo toque ou retry de rede; `dispatchId` evita alerta duplicado no console.
3. **Ack por _compare-and-set_.** `UPDATE emergency_calls SET status='ACKNOWLEDGED', assigned_post_id=?, version=version+1 WHERE id=? AND status='DISPATCHED'` — o primeiro posto a assumir vence; os demais recebem "já assumido" e o evento `sos.cancel`. Sem lock longo, sem corrida.
4. **Escalonamento durável.** `SosEscalationJob` consulta o índice parcial `idx_emergency_calls_escalation` com `FOR UPDATE SKIP LOCKED` (concorrência entre instâncias resolvida no banco). Sem dependência de timer em memória nem de fila com _delay_.
5. **Canais redundantes.** WebSocket, Web Push e _polling de reconciliação_ (`GET /operations/sos/open` a cada 10 s no console). Qualquer um sozinho entrega.
6. **Cliente honesto.** Se o POST não for confirmado em ~5 s, o app mostra **"Não foi possível enviar — ligue 193"** com botão de chamada. Nunca exibir "socorro a caminho" sem ack.
7. **Anti-abuso (implementado).** Token bucket atômico no Redis limita o SOS anônimo a **3 por 10 min por origem** (chave = HMAC do IP), com **falha aberta**: Redis fora não bloqueia o chamado. O mesmo `clientRequestId` devolve o chamado existente e não consome ficha; excedeu → `429` em RFC 9457 com `Retry-After`. A geofence marca chamados fora da praia (+ margem) para triagem e priorização, sem bloquear o envio (RN05).
8. **Geoindexação.** A escolha dos postos usa GiST sobre `geography` (`ST_DWithin` + KNN), a geofence usa `ST_Contains` sobre o polígono da praia e o painel usa a coluna derivada de `emergency_calls` — ver §7.12. Índice espacial **não** entra no caminho crítico: a geofence marca `outside_area` para triagem, mas nunca impede gravar e despachar o chamado.
9. **Quem escolhe é o banco.** A lista de destinatários é materializada em `emergency_dispatches` dentro da transação; o broker só entrega (§7.13, ADR-018). Se a consulta espacial falhar, o chamado é gravado com fallback KNN e coordenação — **nunca** por filtro no broker ou no cliente.
10. **Sem ninguém no raio.** KNN puro escolhe os mais próximos; sem nenhum plantão aberto, a coordenação é notificada e a resposta orienta o 193 (RN03). Um SOS jamais fica sem destinatário registrado.

### 8.2 Bandeiramento

1. Guarda-vidas autenticado lança a bandeira (`POST /api/v1/operations/flags`). O local vem do escopo escolhido (praia/setor) **ou** da leitura atual do aparelho; no segundo caso o servidor resolve praia e setor por `ST_Contains`. **Fora do mapeamento não recusa:** responde `201` com `outcome=UNMAPPED` e manda o registro para a fila da coordenação (`unmapped_signals`), onde vira alerta de área não mapeada por `valid_until` (ADR-029). A foto é opcional (até 3), enviada antes para `POST /api/v1/media` e anexada ao lançamento ou ao registro da fila.
2. Transação grava `flag_updates` (+ `flag_media`) e encerra o lançamento anterior do mesmo escopo sob `pg_advisory_xact_lock`.
3. O mapa público (`GET /api/v1/flags`) publica só `closed_at IS NULL AND valid_until > now()`; o pin é o ponto enviado (modo localização) ou o centroide/`ST_PointOnSurface` do escopo. Nada é invalidado por job: a vigência é decidida na consulta.
4. Banhistas veem a mudança em até 30 s (polling do mapa) e operacionais em até 30 s na lista do console. A lista da ficha e do console é sempre **da mais nova para a mais antiga** (`ORDER BY created_at DESC` no último lançamento de cada escopo); o cliente mantém a mesma ordem na renderização.
5. **Expiração:** vencida, a sinalização sai do mapa e a ficha mostra a última cor com o selo "desatualizada" (RN01).
6. **Fora do mapeamento:** o registro não é bandeira de praia, mas tem alerta próprio (`GET /api/v1/unmapped-signals`) enquanto `PENDING` e dentro da validade, com o ponto, a cor e as fotos do lançamento no mapa público e na camada da coordenação. A coordenação identifica a área, pede novo mapeamento ou descarta na fila de `/gestao/areas-nao-identificadas`. A decisão é registrada com autor e data e não publica bandeira retroativamente.

### 8.3 Reporte comunitário e quórum

1. `POST /reports` (usuário autenticado; rate limit 5/h).
2. Em uma transação, busca reportes do mesmo tipo em raio de 100 m e 30 min:

```sql
SELECT COUNT(DISTINCT created_by_user_id)
FROM safety_alerts
WHERE alert_type = :type
  AND created_at > NOW() - INTERVAL '30 minutes'
  AND ST_DWithin(location, :point::geography, 100)
  AND status IN ('PENDING_APPROVAL','ACTIVE');
```

3. Se `≥ 3`, promove os alertas a `ACTIVE` e emite `AlertActivated`.
4. **Concorrência:** dois reportes simultâneos podem não "ver" um ao outro. Solução: `pg_advisory_xact_lock(hash(beach_id, alert_type))` no início da transação — barato e suficiente neste volume.
5. **Sybil/abuso:** exigir conta, limitar por usuário, e moderador pode reverter alertas por quórum.

### 8.4 Ingestão de maré

1. Job `@Scheduled(cron = "0 5 0 * * *", zone = "<fuso da instalação>")`.
2. `TideProvider` (porta) com adaptadores: **cadastro manual autorizado**, **importação de tábuas oficiais (DHN)**, **API externa** e, opcionalmente, **previsão harmônica** a partir de constantes da estação.
3. Valida (alturas plausíveis, ordem alternada preamar/baixa-mar) e faz _upsert_ idempotente em `tide_forecasts` para os próximos 7+ dias.
4. Calcula `is_spring_tide` pela amplitude/fase lunar (RN07).
5. Atualiza o Redis. Falha do provedor → **mantém dados do banco** e dispara alerta se restarem < 48 h de previsão.
6. Circuit breaker e timeout curtos no adaptador externo.

### 8.5 Ocupação (privacidade por desenho)

1. O cliente lê a posição **uma vez** ao abrir a ficha da praia (sem `watchPosition`) e envia `POST /api/v1/occupancy/samples {latitude, longitude, token}`; `token` é aleatório (`crypto.randomUUID()`), vive só na memória do módulo e é descartado ao recarregar o app — nada em `localStorage`/`sessionStorage`.
2. O servidor resolve o **setor** que contém o ponto (`ST_Contains` em `beach_sectors`) e grava **apenas** `beach_id`, `sector_id`, `bucket_start` (janela de 15 min) e o **HMAC** do token (`BlindIndexer`, índice cego). A coordenada é descartada nessa mesma transação; não há coluna de posição, de IP nem histórico por aparelho. Ponto fora de setor mapeado → `204`, nada gravado.
3. `UNIQUE (anonymous_token, sector_id, bucket_start)` com `ON CONFLICT DO NOTHING`: recarregar a tela ou um retry de rede não infla o contador.
4. Estimativa = `count(DISTINCT anonymous_token)` do setor/área na janela móvel de 15 min (`maraberto.occupancy.window`); abaixo de `minimum-sample` (_k_ = 5) a resposta é `INSUFFICIENT` **sem nível**, para não permitir inferir quantas pessoas estão num setor vazio.
5. **Área e setor no mesmo contrato.** `GET /api/v1/occupancy/beaches/{id}` devolve a faixa da **área** e a de **cada setor ativo** (`INSUFFICIENT` quando o setor não atinge _k_). **A faixa da área é a união das amostras, nunca a soma dos setores:** quem está na divisa de dois setores aparece nos dois, e somar inflaria o número (dois setores com os mesmos 5 aparelhos dariam 10, mudando a faixa). Por isso a área tem contagem própria (`count(DISTINCT token)` por `beach_id`) e o cliente nunca deriva uma leitura da outra. Setor pequeno responder `INSUFFICIENT` é o esperado — o _k_ é o mesmo nos dois escopos, senão a leitura por setor reabriria o que a área protege.
6. Faixas calibráveis por instalação: `moderate` 10, `high` 25, `extreme` 50 amostras. A API devolve a faixa (`LOW`/`MODERATE`/`HIGH`/`EXTREME`) e a janela, nunca a contagem.
7. Retenção curta: o expurgo (`delete ... where created_at < now() - 24 h`) roda **na própria escrita**, então a tabela não acumula trilha; nenhum job noturno é necessário.
8. **Limitações assumidas:** o servidor não consegue verificar que o aparelho está mesmo na praia (o dado é indicativo, não pericial); aparelho sem o app aberto não conta; o IP não é registrado nesses endpoints (configuração do Nginx). A fonte da verdade é a tabela `occupancy_samples`, não o Redis — o indicador é barato o bastante para dispensar cache.

### 8.6 Upload de foto

O upload da sinalização **e das estruturas** passa **pelo backend**, de forma síncrona (ADR-023/ADR-024). Não há URL pré-assinada nesta fatia: a garantia que importa — o que é servido ao público foi produzido pelo servidor, sem EXIF/GPS — só existe se a normalização acontecer antes de o binário virar público.

1. Cliente envia `POST /api/v1/media` autenticado: multipart `file` no navegador/PWA ou `{contentBase64}` no app mobile Flutter (`mobile/`).
2. O backend recusa acima de 10 MB (`413`), abre a imagem com `ImageIO` (teto de 40 MP contra "bomba de descompressão") e **re-codifica** em JPEG: maior lado 1600 px, fundo branco para PNG transparente, qualidade 0,85, sem metadados.
3. O JPEG normalizado vai para o storage de objetos com chave aleatória (`signals/AAAA/MM/<uuid>.jpg`, sem praia, operador ou horário no nome) e a linha em `media_assets` guarda dimensões, tamanho e SHA-256 do conteúdo normalizado.
4. `GET /api/v1/media/{id}` é público (a foto aparece no mapa e na ficha), com `ETag` do SHA-256, `If-None-Match`/`304` e `Cache-Control: public, max-age=30d, immutable` — o conteúdo de um `id` nunca muda.
5. O lançamento da bandeira referencia até 3 `mediaIds`; só mídia existente e do próprio operador é anexada. Foto enviada e não anexada é órfã inofensiva (não é servida em nenhum lançamento) e pode ser expurgada depois por retenção.
6. **Posto e base usam o mesmo caminho.** `CreateStationRequest.mediaIds` (até 3) alimenta `lifeguard_post_media`/`mobile_base_media`; `photoUrls` volta em `PublicStation` e `StationAdminView`. A população vê a foto na ficha do pin e na lista, e o console de campo vê a foto da estrutura do plantão. A galeria (`shared/components/PhotoGallery.tsx`) é a mesma da sinalização: imagem inteira, anterior/próxima, miniaturas, teclado e foco preso.
7. **Fora do mapeamento, a foto vai com o alerta.** O registro em `unmapped_signals` anexa as fotos em `unmapped_signal_media`; enquanto o alerta está vigente, os caminhos aparecem na rota pública `/api/v1/unmapped-signals` e a galeria da ficha do pin funciona como a da sinalização. O binário continua em `GET /api/v1/media/{id}`, que exige o identificador.

> A evolução para upload direto com URL pré-assinada + saneamento assíncrono continua possível (o `ObjectStoragePort` já existe), mas exige um passo de quarentena/`PENDING` e um _callback_ de saneamento. Enquanto a foto é pequena e única por lançamento, o caminho síncrono é mais simples e não deixa binário não normalizado acessível.

### 8.7 Ocorrências: do SOS e de fora do sistema até o CIOSP

```mermaid
sequenceDiagram
    autonumber
    participant S as emergency
    participant O as occurrences
    participant DB as PostgreSQL
    participant G as Guarda-vidas (/operador)
    participant C as CIOSP (sistema oficial)

    S->>DB: TX do SOS grava call + outbox (8.1, inalterado)
    Note over S,O: O chamado nasce sem ficha: só o ack abre a ocorrência
    G->>S: POST /api/v1/emergency-calls/{id}/ack
    S->>DB: TX do ack (ACKNOWLEDGED, atendente por CAS)
    S-->>O: SosAcknowledged (after commit)
    O->>DB: INSERT occurrence (origin=SOS_CITIZEN) ON CONFLICT DO NOTHING
    O-->>G: ficha disponível em /operador/ocorrencias e /gestao/ocorrencias
    G->>O: POST /api/v1/occurrences/{id}/close (desfecho, relato, CIOSP e vítima opcionais)
    O->>DB: UPDATE occurrence → CLOSED/FALSE_ALARM/CANCELLED + STATUS_CHANGED
    O->>S: SosCallCloser.closeFromOccurrence (mesma transação)
    S->>DB: UPDATE emergency_calls → RESOLVED/FALSE_ALARM/CANCELLED + resolved_at
    Note over G,O: Ocorrência externa (193, rádio, presencial)
    G->>O: POST /api/v1/occurrences (client_request_id, origem, fato, local, natureza)
    O->>DB: busca duplicata ≤ 200 m e ≤ 30 min (RN13) → aviso, não bloqueio
    O->>DB: INSERT occurrence (ciosp_status=PENDING) + audit
    G->>O: GET /occurrences?status=CLOSED
    G->>O: GET /occurrences/{id} (ficha; vítima mascarada)
    G->>C: transcreve manualmente (copiar/colar)
    G->>O: PATCH /api/v1/occurrences/{id} {ciospProtocol}
    O->>DB: ciosp_status=REGISTERED + CIOSP_REGISTERED + audit
```

**Pontos de projeto**

1. **O gatilho é o aceite, não a criação do chamado.** Um SOS que ninguém assumiu não é atendimento: não gera ficha, não entra na fila do CIOSP e não aparece como ocorrência. A ocorrência nasce no `ACKNOWLEDGED` (evento `SosAcknowledged`, publicado em `emergency/api`), porque é nesse instante que existe um guarda-vidas responsável, um posto e um atendimento a registrar.
2. **O SOS não espera a ocorrência.** A criação é por evento, depois do commit do ack (`AFTER_COMMIT` + `REQUIRES_NEW`); se o `occurrences` estiver lento ou falhar, o chamado continua assumido e o alerta nunca é segurado (P1, RNF01).
3. **Nenhum atendimento assumido fica sem registro.** Se o listener falhar, o job de reconciliação abre a ocorrência de todo chamado assumido há mais de 1 min e sem par (`occurrenceRepository.openMissingAcknowledged`); a idempotência por `emergency_call_id UNIQUE` garante que rodar de novo não duplica.
4. **Idempotência dos dois lados:** `emergency_call_id UNIQUE` no SOS; `client_request_id` no registro manual (duplo toque em tela de rede ruim).
5. **Duplicata é aviso.** O guarda-vidas decide entre vincular ao registro existente (`LINKED`) ou criar outro. Bloquear seria pior que duplicar quando há vítima.
6. **Sem integração com o CIOSP (D-07).** O sistema monta a ficha e controla a pendência. O campo `ciosp-sheet` é um modelo de leitura, e os rótulos e a ordem vêm de configuração da instalação (cada CBM tem seu formulário).
7. **Escopo de acesso (RN15, emendada na V20):** o guarda-vidas vê e encerra **o que ele atendeu** (`responder_id`) — o responsável é quem deu o ack, e fichas antigas caem no fallback pelo despacho `ACKNOWLEDGED`; coordenação e TI veem e editam todas. Fora do escopo responde 404, sem distinguir "não existe" de "não é sua". Dados de pessoas vêm mascarados; revelar exige motivo e grava `PERSON_REVEALED` + auditoria.
8. **Encerrar o atendimento encerra o chamado.** O `POST /{id}/close` grava o desfecho e o relato, muda o status da ocorrência e fecha o `emergency_calls` na **mesma transação**, atrás da porta `emergency/api/SosCallCloser` — o `UPDATE` é compare-and-set por estado e o chamado sai de "Em atendimento por você". Se o chamado já estava resolvido, nada é reescrito. Completar depois (protocolo do CIOSP, vítima identificada) é `PATCH`, não reabertura: `REGISTERED` sem protocolo responde 409.
9. **Estados:** a ocorrência de SOS nasce `IN_PROGRESS` no ack (já há atendente) e sai por `RESOLVED`/`REFERRED` → `CLOSED`, `FALSE_ALARM` ou `CANCELLED`; a externa nasce `OPEN` ou `CLOSED` (registro após o fato). `CLOSED` exige `outcome_type`.

---

## 9. Estratégia de cache

**Camadas:** (1) navegador/Service Worker → (2) Nginx _micro-cache_ → (3) Redis → (4) PostgreSQL.

| Dado                     | Onde                   | Chave / política                                | Invalidação                                           |
| ------------------------ | ---------------------- | ----------------------------------------------- | ----------------------------------------------------- |
| Praias e zonas (GeoJSON) | HTTP + Redis           | `geo:beaches:v{versão}`; `ETag`; `max-age=3600` | `BeachChanged`/`RiskZoneChanged` incrementa a versão. |
| Lista de praias por proximidade | HTTP (60 s, `private`) + memória do processo | chave pela posição arredondada a 3 casas (~110 m) + raio; **posição nunca persiste nem é logada** | `BathingAreaMapChanged`/`BeachChanged` limpa o cache; TTL de 120 s como rede de segurança. |
| Ficha da área e setores     | HTTP (60 s) + memória do processo | `detail:{beachId}`                                                                              | `BeachChanged` limpa o cache.                          |
| Geometria da área/setores para o mapa | HTTP (`max-age=60, public`) + `ETag` + memória do processo (frontend, sem TTL) | `map:{beachId}`; `ETag` = `beachId` + versão do mapa (lotes aplicados) | `BathingAreaMapChanged`/`BeachChanged` limpa o cache; o `ETag` muda quando um lote é aplicado. |
| Bandeira atual           | HTTP (30–60 s) + Redis | `flag:current:{beachId}`                        | `FlagChanged` (write-through).                        |
| Maré do dia              | HTTP + Redis           | `tide:{station}:{yyyy-MM-dd}`, TTL ~24 h        | Reescrito na ingestão diária.                         |
| Vídeos educativos        | HTTP + Redis           | `content:videos:v{n}`                           | `ContentChanged`.                                     |
| Ocupação                 | PostgreSQL             | `occupancy_samples` (janela móvel de 15 min)    | Expurgo > 24 h na escrita; sem cache (barato e sensível). |
| Rate limit               | Redis                  | `rl:{rota}:{sujeito}`                           | Janela do bucket.                                     |
| Tiles do mapa            | Nginx/CDN              | arquivo PMTiles estático, `Range` requests      | Troca de arquivo versionado.                          |

**Armadilhas tratadas**

| Problema                  | Mitigação                                                                                                                                                     |
| ------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| _Cache stampede_ no pico  | `proxy_cache_lock on`, `proxy_cache_use_stale updating error timeout`, `stale-while-revalidate`, `sync=true` no `@Cacheable`.                                 |
| Invalidação inconsistente | Invalidação por **evento de domínio** + TTL curto como rede de segurança.                                                                                     |
| _Cache penetration_       | IDs são UUID validados na borda; respostas 404 com TTL curto.                                                                                                 |
| Redis indisponível        | Leituras caem para o banco (degradado); rate limit do SOS **falha aberto** (nunca bloquear socorro por falha de infraestrutura); reportes **falham fechado**. |

---

## 10. Tempo real

| Público     | Canal                                                                       | Motivo                                                |
| ----------- | --------------------------------------------------------------------------- | ----------------------------------------------------- |
| Banhista    | _Polling_ com `ETag` (30–60 s); SSE opcional para status do **próprio** SOS | Cacheável, barato, robusto em rede ruim.              |
| Operacional | STOMP/WebSocket + Web Push + polling de reconciliação                       | Latência importa; precisa funcionar em segundo plano. |

- **Fan-out entre instâncias:** a instância que processa o evento publica em canal Redis; todas retransmitem aos seus clientes conectados. Redis Pub/Sub é _at-most-once_ — por isso **a verdade está no banco** e o console reconcilia periodicamente.
- **Reconexão:** _backoff_ exponencial com _jitter_; ao reconectar, o cliente busca o estado atual (SOS abertos) em vez de confiar em mensagens perdidas.
- **Web Push:** payload mínimo (id e tipo); o conteúdo é buscado após abrir. Observação: o suporte a push em iOS depende de a PWA estar instalada — validar com os dispositivos reais dos operacionais.
- **Destino por usuário e assinatura autorizada.** O console assina `/user/queue/sos`; o JWT é validado no frame `CONNECT` e cada `SUBSCRIBE` passa por allowlist de destino + papel (`StompAuthenticationInterceptor` com `identity.api.AccessTokenVerifier`). `LIFEGUARD`/`COORDINATOR`/`ADMIN` assinam a fila pessoal; `/topic/operational.emergency.calls` fica restrito a coordenação/TI (destino reservado, ainda não publicado por nenhum fluxo); qualquer outro destino é recusado e o cliente não pode publicar em `/topic`, `/queue` nem `/user`. O frame entregue continua redigido (sem coordenadas e sem `clientRequestId`), porque o payload útil é sempre buscado por HTTP autenticado. O destinatário já vem resolvido do banco (§7.13).
- **Cliente do console (implementado).** `features/operator/lib/sos-realtime.ts` usa `@stomp/stompjs`, autentica o `CONNECT` com o access token em memória, assina a fila pessoal e reassina a cada reconexão com *backoff*; sem socket, o *polling* de reconciliação de 10 s assume. O ack é `POST /api/v1/dispatch/calls/{callId}/ack`.
- **Escala:** 300 operacionais em WebSocket é trivial; o público **não** mantém conexão.

---

## 11. Eventos e mensageria

### 11.1 Padrão adotado: eventos de domínio + Transactional Outbox

- Módulos publicam eventos de domínio no `ApplicationEventPublisher`.
- O **event publication registry** (JDBC) grava o evento **na mesma transação** do negócio e o marca como concluído após o listener rodar. Eventos incompletos são **reenviados** na reinicialização.
- Listeners usam `@ApplicationModuleListener` (assíncrono, após commit).
- **Semântica de entrega: _at-least-once_**. Justificativa: perder um alerta é inaceitável; duplicar é tolerável se os consumidores forem **idempotentes** (ex.: Web Push com `tag` por `callId`; atualizações por _compare-and-set_; tabela `processed_events` quando necessário).
- _Exactly-once_ não é necessário nem realista fora do banco; _at-most-once_ é inaceitável para SOS.

### 11.2 Catálogo de eventos principais

| Evento                                  | Produtor    | Consumidores                    | Observação                                                       |
| --------------------------------------- | ----------- | ------------------------------- | ---------------------------------------------------------------- |
| `EmergencyCallCreated`                  | emergency   | realtime, analytics             | Caminho crítico; reenvio garantido pelo Outbox.                  |
| `EmergencyCallAcknowledged`             | emergency   | realtime                        | Cancela alerta nos demais postos.                                |
| `EmergencyCallEscalated`                | emergency   | realtime                        | Disparado pelo job de escalonamento.                             |
| `FlagChanged`                           | operations  | realtime, beaches/cache, safety | Invalida cache.                                                  |
| `AlertActivated`                        | safety      | realtime, analytics             | Origem pode ser quórum ou moderador.                             |
| `OccurrenceOpened` / `OccurrenceClosed` | occurrences | realtime, analytics             | Consumidor idempotente; payload redigido (sem dados de pessoas). |
| `OccurrenceCiospRegistered`             | occurrences | analytics                       | Fecha a pendência de transcrição.                                |
| `PostChanged`                           | operations  | search, cache                   | Posto/base criado, movido ou desativado.                         |
| `RiskZoneChanged` / `BeachChanged`      | beaches     | cache, occupancy                | Incrementa versão do GeoJSON.                                    |
| `TideForecastIngested`                  | tides       | cache                           | —                                                                |
| `MediaReady` / `MediaRejected`          | media       | operations, safety              | Libera anexo.                                                    |

### 11.3 Perfis opcionais de broker

| Perfil                | Quando                                                                                                                                    | O que muda                                                                                       |
| --------------------- | ----------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------ |
| _(padrão)_ sem broker | Perfil mínimo e equilibrado                                                                                                               | Tudo roda in-process + Outbox.                                                                   |
| `rabbit`              | Isolar trabalhadores (envio de push, processamento de imagem) em processos separados, ou múltiplas instâncias com muita carga de tarefas. | Eventos selecionados são **externalizados** para AMQP; _workers_ consomem filas com retry e DLQ. **No SOS**, externaliza a notificação por destinatário já resolvida pelo banco (§7.13) — nunca a decisão de quem notificar. |
| `kafka`               | Analytics contínuo, consolidação multi-instalação, integração com sistemas que já usam Kafka.                                             | Eventos externalizados para tópicos particionados por `beachId`; consumidores independentes.     |

Ambos entram via **externalização do Spring Modulith**, sem alterar o código de domínio — **exceto o SOS**, que usa a outbox cifrada própria atrás da porta `SosNotifierPort` (§7.13, ADR-018). Misturar `@Externalized` com a outbox do SOS criaria dois registros de publicação para o mesmo evento.

**Regra de entrega.** O broker **não** decide destinatário: nada de routing key por geohash, célula ou posto. A escolha é uma consulta espacial no banco (§7.5) materializada em `emergency_dispatches`; a mensagem leva apenas ids e o consumidor é idempotente por `dispatchId`. Sem broker, o perfil mínimo entrega por STOMP autenticado + Web Push + _polling_ de reconciliação.

---

## 12. Armazenamento de objetos

- **Porta:** `ObjectStoragePort` (`presignPut`, `presignGet`, `put`, `delete`, `head`) implementada sobre o **cliente S3** (AWS SDK v2 ou equivalente).
- **Compatibilidade do cliente:** o SDK v2 assina o corpo em `aws-chunked` por padrão e o Garage responde `400 Invalid payload signature`; o cliente e o presigner desligam o *chunked encoding* (`chunkedEncodingEnabled(false)`) e só calculam checksum quando o serviço exige (`requestChecksumCalculation=WHEN_REQUIRED`). Sem isso todo upload falha mesmo com credencial correta — o que, por ser *best-effort*, apareceria só como "arquivo de auditoria ausente".
- **Padrão do Compose:** **Garage** (S3-compatível, leve). **Alternativa:** bucket S3 de nuvem pública, ou SeaweedFS/Ceph RGW onde já exista.
- **Buckets:** `media-public` (miniaturas/fotos aprovadas, leitura via URL assinada ou CDN) e `media-private` (originais pendentes). O mesmo `media-public` guarda o **arquivo aplicado da importação do mapa** em `bathing-areas/<UF>/<sha256>.kml` (chave por conteúdo; ADR-016), com a chave registrada em `import_batches.source_storage_key`.
- **Política:** _lifecycle_ para expirar originais `PENDING`/`REJECTED`; versionamento desligado; criptografia em repouso quando disponível.
- **Teste de contrato** da porta rodando contra Garage no CI, para evitar surpresas ao trocar de provedor.

---

## 13. Segurança e privacidade

### 13.1 Identidade e autorização (autenticação embutida)

Registro, login e papéis vivem **dentro do sistema** (módulo `identity`), sem provedor de identidade externo. Como a responsabilidade de segurança passa a ser nossa, usamos **Spring Security** e primitivas padrão; **nada de criptografia ou protocolo caseiro**.

| Tema                 | Decisão                                                                                                                                                                                                                                |
| -------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Senhas               | **Argon2id** (formato PHC). Mínimo de 10 caracteres, bloqueio de senhas comuns, sem regras de composição obrigatória.                                                                                                                  |
| Access token         | **JWT curto (≈ 10–15 min)** assinado com **HS256** (`JWT_SECRET` ≥ 32 bytes na v1, ADR-030) e verificado com blacklist de revogação + revalidação de status ativo. Fica **em memória** no cliente, nunca em `localStorage`.    |
| Refresh token        | Opaco, aleatório (256 bits), guardado **só como hash** em `auth_sessions`; **rotação a cada uso** com **detecção de reuso** (reuso revoga toda a família). Cookie `HttpOnly; Secure; SameSite=Strict`, restrito à rota `/api/v1/auth`. |
| MFA                  | **TOTP (RFC 6238)** obrigatório para `COORDINATOR` e `ADMIN`, recomendado para `LIFEGUARD`; segredo cifrado; códigos de recuperação guardados como hash.                                                                               |
| Cadastro de banhista | CPF validado pelos dígitos, e-mail confirmado por token de uso único (hash, expira). CPF cifrado (AES-GCM) + índice cego.                                                                                                              |
| Operacionais         | **Somente por convite** (token de uso único, 72 h): o convidado define a senha e ativa o TOTP no primeiro acesso. Sem autocadastro.                                                                                                    |
| Recuperação de senha | Token de uso único, hash no banco, expira em 30 min, resposta sempre genérica (anti-enumeração).                                                                                                                                       |
| Anti-força-bruta     | Limite por **conta** (bloqueio progressivo persistido em `operational_users.failed_login_attempts`/`locked_until`: 5 falhas → 30 s, dobrando até 15 min) **e** por IP (token bucket no Redis + balde local por instância). Respostas e tempos uniformes; conta bloqueada continua recebendo `401 invalid-credentials`. Senha curta é `401`, não `400`. |
| Revogação            | Access token curto + **revalidação do status do usuário em operações sensíveis** (ack de SOS, bandeira, moderação) com cache local de ~30 s: desativar um operador vale em até ~30 s. |
| WebSocket            | Access token no frame `CONNECT`; `SUBSCRIBE` autorizado por destino e papel; `SEND` para `/topic`, `/queue` e `/user` é bloqueado. Token renovado a cada reconexão. |
| CSRF                 | O refresh depende de cookie `SameSite=Strict` + verificação de `Origin` em `/refresh` e `/logout` contra `maraberto.security.cookie.allowed-origins`; ausência de `Origin` é aceita para app nativo e CLI. O cookie é lido só pelo nome do ambiente (`AuthCookie.read(request, secure)`), então um cookie de nome não usado não sombreia o válido. Chamadas autenticadas usam `Authorization: Bearer`, não exposto a CSRF. |
| IP real              | `server.forward-headers-strategy=native`: o Tomcat só aceita `X-Forwarded-For` de proxy interno (faixas privadas por padrão). `getRemoteAddr()` alimenta rate limit e bloqueio; nenhum controlador lê o cabeçalho à mão. |
| Superfície de operação | `/actuator/health` e `/actuator/info` são públicos; o resto do `/actuator/**` (métricas de JVM, pools, contadores HTTP) exige `ADMIN`. Swagger e `/v3/api-docs` ficam **desligados em `prod`** (`springdoc.api-docs.enabled` e `springdoc.swagger-ui.enabled` em `application-prod.yml`), porque o `SecurityConfig` os libera sem autenticação: em produção eles entregariam o contrato inteiro da API a quem alcançasse o host. |
| Chaves               | Chave privada de assinatura e chaves de cifragem vindas de segredo (fora do repositório); rotação com duas chaves ativas.                                                                                                              |
| Federação (opcional) | gov.br ou outro OIDC como **cliente OIDC embutido no backend** (R2), atrás da porta `IdentityPort`; não é requisito.                                                                                                                   |

**Sessão no cliente (cookies e login)**

| Tema                                 | Decisão                                                                                                                                                                                                                                                                                                                                             |
| ------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Endpoints                            | `POST /api/v1/auth/login`, `POST /api/v1/auth/mfa/verify`, `POST /api/v1/auth/refresh`, `POST /api/v1/auth/logout`, `GET /api/v1/auth/me`. Todos com `Cache-Control: no-store` e erros em RFC 9457.                                                                                                                                                 |
| Cookie do refresh                    | `__Secure-maraberto_rt=<opaco>; Path=/api/v1/auth; HttpOnly; Secure; SameSite=Strict; Max-Age=…`. Com `maraberto.security.cookie.secure=false` (só dev em HTTP) o nome perde o prefixo e vira `maraberto_rt`, porque o navegador rejeita `__Secure-` sem `Secure`; o `SameSite` e o `Path` continuam. O prefixo `__Host-` **não serve** aqui, pois exige `Path=/`, e queremos o cookie restrito às rotas de autenticação. |
| `Secure` em desenvolvimento          | Chrome e Firefox aceitam `Secure` em `http://localhost`; Safari não. Existe uma flag `maraberto.security.cookie.secure` (padrão `true`) que o perfil `prod` **recusa** desligar, como já ocorre com a chave de criptografia de desenvolvimento. A flag decide o atributo **e** o prefixo do nome (`AuthCookie.name(boolean)`), e a leitura usa só esse nome: o cookie do outro ambiente é ignorado, nunca uma alternativa aceita. |
| Armazenamento do access token        | **Só em memória** (variável de módulo, sem `persist`). **Nem `localStorage` nem `sessionStorage`:** ambos são legíveis por qualquer XSS.                                                                                                                                                                                                            |
| Restaurar sessão ao abrir/recarregar | O app chama `POST /auth/refresh` no boot (o cookie vai sozinho). Se falhar, vai ao `/login`.                                                                                                                                                                                                                                                        |
| Renovação                            | O cliente HTTP renova uma vez (_single-flight_) ao receber 401 e repete a requisição; nunca em laço.                                                                                                                                                                                                                                                |
| **Várias abas**                      | A rotação com detecção de reuso trata duas abas renovando ao mesmo tempo como roubo de token e derruba a sessão. Mitigação: o cliente serializa a renovação entre abas com `navigator.locks` (Web Locks) e o servidor aceita, por ~10 s, o token imediatamente anterior (janela de tolerância), sem relaxar a revogação de família em reuso tardio. |
| Logout                               | `POST /auth/logout` revoga a família e expira o cookie; o cliente zera o access token e fecha o WebSocket. Propaga para outras abas por `BroadcastChannel`.                                                                                                                                                                                         |
| Redirecionamento por papel           | Após `login`/`me`: `LIFEGUARD` → `/operador`, `COORDINATOR` → `/gestao`, `ADMIN` → `/admin`; banhista → `/`. O parâmetro `next` só aceita caminho interno (anti _open redirect_).                                                                                                                                                                   |
| Sessão do operador                   | Tempo máximo absoluto alinhado ao turno (padrão 12 h) e ociosidade configurável; MFA conforme o papel.                                                                                                                                                                                                                                              |

**Estado da implementação (v1.1.0 / v1.2.0):** o núcleo completo está em produção para as três áreas — login por e-mail/CPF/matrícula, JWT HS256 (ADR-030) com blacklist de revogação e revalidação de `active`, refresh opaco com rotação/família e tolerância de 10 s, logout, `/me`, RBAC por papel no servidor (`SecurityConfig`), escopo por praia (`V29`), administração de usuários com senha temporária e troca obrigatória (`V24`), trilha `audit_log` encadeada por hash (`V25`), MFA TOTP RFC 6238 opcional com 8 códigos de recuperação (`V28`), recuperação de senha via e-mail (`V32`) e 401/403 em `application/problem+json`. O endurecimento de borda inclui bloqueio progressivo por conta (`V21`), limite de login por IP, `Origin` conferido nas rotas de sessão, cookie `Secure` decidido por ambiente, `server.forward-headers-strategy=native`, `SUBSCRIBE` STOMP autorizado por papel e `/actuator/**` restrito a `ADMIN` (Swagger desligado em `prod`). Itens previstos para fases futuras (R2/R3): cadastro de banhista (`RF06`), política configurável de MFA obrigatório por papel e propagação de logout por `BroadcastChannel`.

**Consequência de projeto:** como o JWT é validado localmente, **falha de login/refresh não derruba quem já está autenticado** — o SOS de um operador com sessão vigente continua funcionando.

**Por que isso exige disciplina:** autenticação própria troca uma dependência por responsabilidade. Mitigações obrigatórias: testes automatizados do fluxo de tokens (rotação, reuso, expiração), **teste de invasão focado em autenticação antes do R1** (Etapa 10), SAST/SCA no CI e revisão de código dedicada ao módulo `identity`.

### 13.2 Matriz de permissões

| Recurso                                               | Anônimo | Banhista |    Guarda-vidas     |          Coordenador          |         Admin          |
| ----------------------------------------------------- | :-----: | :------: | :-----------------: | :---------------------------: | :--------------------: |
| Mapa, maré, fichas, vídeos                            |    ✔    |    ✔     |          ✔          |               ✔               |           ✔            |
| Heartbeat de ocupação                                 |    ✔    |    ✔     |          ✔          |               ✔               |           ✔            |
| SOS                                                   |  D-01   |    ✔     |          ✔          |               ✔               |           ✔            |
| Reportar incidente                                    |    ✘    |    ✔     |          ✔          |               ✔               |           ✔            |
| Lançar bandeira / iniciar plantão                     |    ✘    |    ✘     |    ✔ (seu posto)    |               ✔               |           ✔            |
| Moderar reportes / demarcar correntes                 |    ✘    |    ✘     |    ✔ (sua área)     |               ✔               |           ✔            |
| Receber/atender SOS                                   |    ✘    |    ✘     |          ✔          |               ✔               |           ✔            |
| Registrar ocorrência externa (193/outros)             |    ✘    |    ✘     |    ✔ (seu posto)    |               ✔               |           ✔            |
| Ver ocorrências e ficha CIOSP                         |    ✘    |    ✘     | ✔ (o que atendeu)   |               ✔               |           ✔            |
| Revelar dados de pessoas da ocorrência                |    ✘    |    ✘     |    ✔ (auditado)     |         ✔ (auditado)          |           ✘            |
| Informar protocolo do CIOSP                           |    ✘    |    ✘     | ✔ (o que atendeu)   |               ✔               |           ✘            |
| Cadastrar base móvel                                  |    ✘    |    ✘     |      ✔ (a sua)      |               ✔               |           ✔            |
| Cadastrar/remover posto fixo                          |    ✘    |    ✘     |          ✘          |               ✔               |           ✔            |
| Acompanhar o trabalho em campo (`/gestao`)            |    ✘    |    ✘     |          ✘          |               ✔               |           ✔            |
| Ver equipe em plantão e última posição (`/management/team`, `no-store`) | ✘ | ✘ | ✘ | ✔ (escopo) | ✔ (tudo) |
| Ativar/desativar qualquer posto/base (`/gestao/postos`) |    ✘    |    ✘     |  ✘ (só o do plantão) |               ✔               |           ✔            |
| Painel tático e histórico                             |    ✘    |    ✘     |          ✘          |               ✔               |           ✔            |
| CMS de conteúdo; gestão de praias/zonas               |    ✘    |    ✘     |          ✘          |               ✔               |           ✔            |
| Importar/atualizar o mapa de áreas de banho (KML)     |    ✘    |    ✘     |          ✘          |        ✔ (primeira aba)       |   ✘ (só usuários)      |
| Gestão de usuários e configuração regional (`/admin`) |    ✘    |    ✘     |          ✘          | ativar/desativar guarda-vidas | ✔ (cadastra e convida) |

Autorização por **papel + escopo** validada no servidor, nunca só no cliente: plantão/posto para a
operação de campo e **responsável pelo atendimento** (`responder_id`) para a ocorrência.

### 13.3 Modelo de ameaças (resumo)

| Ameaça                              | Mitigação                                                                                                                                        |
| ----------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------ |
| Spam/abuso do SOS                   | Token bucket por origem (3/10 min, HMAC do IP) com `429` + `Retry-After` e **falha aberta**; reenvio do mesmo `clientRequestId` não consome ficha; geofence, marcação de falso alarme e suspensão de contas. |
| Assinatura STOMP indevida           | JWT no `CONNECT`; `SUBSCRIBE` só em destinos da allowlist por papel; `SEND` para `/topic`, `/queue` e `/user` bloqueado — o broker em memória não aplica autorização própria. |
| Reportes falsos coordenados (Sybil) | Conta obrigatória, limite por usuário, reversão por moderador, auditoria.                                                                        |
| Falsificação de localização         | Aceita como limitação; correlacionar com geofence e moderação humana.                                                                            |
| Vazamento de CPF                    | Cifragem AES-GCM, índice cego, chave fora do banco, nunca em logs, mascaramento na UI.                                                           |
| Upload malicioso                    | URL pré-assinada com tipo/tamanho, verificação de _magic bytes_, remoção de EXIF/GPS, bucket privado para originais.                             |
| XSS via CMS                         | Sanitização no backend, CSP restritiva, YouTube apenas por ID validado (regex).                                                                  |
| Roubo de sessão de operacional      | MFA (TOTP), access token curto, rotação de refresh com detecção de reuso, revalidação de status em operações sensíveis, alerta de login incomum. |
| Força bruta / _credential stuffing_ | Argon2id, limite por conta e IP, bloqueio progressivo, respostas uniformes, bloqueio de senhas comuns.                                           |
| Negação de serviço no pico          | Cache, rate limit na borda, separação de rotas críticas, limites de conexão.                                                                     |
| Cadeia de suprimentos               | Dependabot/Renovate, SCA, imagens fixadas por digest, SBOM nos releases.                                                                         |
| Adulteração de auditoria            | Tabela append-only, encadeamento de hash, backup separado.                                                                                       |
| Roubo de token por XSS              | Access token só em memória; refresh em cookie `HttpOnly`; CSP sem inline; nada de token em `localStorage`/`sessionStorage`.                      |
| CSRF no refresh/logout              | `SameSite=Strict`, verificação de `Origin`, cookie restrito a `/api/v1/auth`.                                                                    |
| Vazamento de dados de vítima        | Campos cifrados e mascarados por padrão, acesso pelo responsável pelo atendimento, revelação auditada, sem PII em logs, outbox, cache ou métricas. |
| Ocorrência de SOS perdida           | Criação por evento com Outbox + job de reconciliação + alerta.                                                                                   |

### 13.4 LGPD (resumo técnico)

Minimização (sem trilha de localização), retenção por tabela, direitos do titular (exportação/exclusão), cifragem em trânsito e repouso, `youtube-nocookie.com`, RIPD versionado em `docs/`. Veja a seção 8 de Requirements.md. Validar bases legais com o jurídico do órgão.

### 13.5 Sanitização e criptografia de dados (implementado)

Decisão completa em [ADR-012](adr/012-protecao-de-dados-sensiveis-e-sanitizacao.md). Vale para dados atuais e futuros.

| Camada                 | Implementação                                                                                                                                                            |
| ---------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| Entrada de texto       | OWASP Java HTML Sanitizer com allowlists (`PLAIN_TEXT`, `RICH_TEXT`), normalização NFKC e limite de tamanho.                                                             |
| Tipos estruturados     | Políticas `IDENTIFIER`, `EMAIL`, `PHONE`, `CPF`, `URL`, `YOUTUBE_ID`; falha fechada vira erro de campo em RFC 9457.                                                      |
| DTOs                   | `@Sanitized(policy, maxLength)` + `SanitizedStringDeserializer` antes do caso de uso.                                                                                    |
| Repouso                | AES-256-GCM, IV aleatório de 12 bytes, tag de 128 bits, AAD por contexto, formato `enc:v1:<keyId>:<base64url>`.                                                          |
| Rotação                | `CRYPTO_KEY_ID` + `previous-keys`; a aplicação recusa a chave de desenvolvimento no perfil `prod`.                                                                       |
| Busca em campo cifrado | Índice cego HMAC-SHA256 com chave derivada e domínio separado; nunca SHA-256 simples.                                                                                    |
| Colunas JPA            | `EncryptedStringConverter` (`@Convert`), com leitura de legado em claro durante a migração.                                                                              |
| SOS                    | Localização precisa em `double precision` (despacho/geofence), protegida por acesso restrito, backup cifrado, minimização e proibição de log; payload da outbox cifrado. |
| Logs/telemetria        | `SensitiveDataProtector` mascara CPF, e-mail, telefone, IP e reduz a precisão de coordenadas.                                                                            |
| Borda                  | CSP restritiva, `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy`, `Permissions-Policy`, COOP/CORP; service worker sem cache de API.                                 |

**Limitações explícitas:** campos cifrados não aceitam `LIKE`, ordenação ou filtro por range — igualdade exige índice cego. Perder a chave mestra significa perder os dados cifrados; o procedimento de backup e rotação é obrigatório para qualquer instância.

---

## 14. Observabilidade

> **Plano de implementação:** registrado no ai-memory (`notes/plano-observabilidade-sos-48.md`) · **Decisão:** [ADR-032](adr/032-observabilidade-sos-metricas-logs-correlacao.md).

**Stack implementada (ADR-032):** Micrometer + Prometheus (`/actuator/prometheus` na rede interna, sem proxy no Nginx); logs estruturados JSON via `logstash-logback-encoder` com canais `app`, `audit`, `security` e `sos` (`AsyncAppender` + rotação e retenção de 14/30 dias) coletados pelo **Grafana Alloy** para o **Loki** com `traceId` e `correlationId` como *structured metadata*; dashboards e alertas RNF10 no **Grafana** e **Alertmanager** (`deploy/observability/`).

### Métricas de negócio e de SLO

| Métrica                            | Tipo      | Uso                      |
| ---------------------------------- | --------- | ------------------------ |
| `sos_opened_total`                 | counter   | Volume de chamados reais. |
| `sos_time_to_notify_seconds`       | histogram | **RNF01** (p95 < 3 s).   |
| `sos_time_to_ack_seconds`          | histogram | Eficiência operacional.  |
| `sos_unacked_current`              | gauge     | Alerta imediato (`max()`). |
| `sos_dispatches_by_round_total`    | counter   | Despachos por rodada.    |
| `sos_dispatch_without_recipient_total` | counter | Chamado sem destinatário. |
| `sos_escalation_opened_total`      | counter   | Abertura de anéis de escalonamento. |
| `sos_escalation_failures_total`    | counter   | Falhas de escalonamento (`reason`). |
| `amqp_dlq_depth{queue}`            | gauge     | Perfil `rabbit`: mensagem parada. |
| `sos_amqp_retry_total{queue}`      | counter   | Retries AMQP.            |
| `sos_amqp_dlq_total{queue}`        | counter   | Envios para DLQ AMQP.    |
| `outbox_incomplete_events`         | gauge     | Saúde da Outbox (`emergency` e `identity`). |
| `outbox_oldest_pending_age_seconds`| gauge     | Idade do pendente mais antigo. |
| `ws_connections_current`           | gauge     | Operacionais conectados (`sum()`). |
| `push_delivery_failures_total`     | counter   | Canal de push (`channel`). |
| `synthetic_sos_probe_duration_seconds` | histogram | Latência da sonda sintética. |
| `synthetic_sos_probe_last_success_timestamp_seconds` | gauge | Último sucesso da sonda. |
| `synthetic_sos_probe_failures_total` | counter | Falhas da sonda (`reason`). |

### Alertas

| Alerta                            | Condição                                    | Severidade                       |
| --------------------------------- | ------------------------------------------- | -------------------------------- |
| `SosUnacked`                      | `max_over_time(sos_unacked_current[20s]) > 0` por 20 s | **Crítico** (aciona coordenação) |
| `OutboxBacklog`                   | `outbox_incomplete_events{status="pending"} > 0` por 60 s | Crítico                       |
| `OutboxFailed`                    | `outbox_incomplete_events{status="failed"} > 0` por 5 min | Crítico                       |
| `SyntheticProbeStale`             | `time() - max(synthetic_sos_probe_last_success_timestamp_seconds) > 300` | Crítico            |
| `SosWithoutRecipient`             | `sos_dispatch_without_recipient_total > 0`  | Crítico (verificar plantões)     |
| `SosEscalationFailure`            | `sos_escalation_failures_total > 0`         | Crítico                          |
| `SosNotifyP95`                    | p95 `sos_time_to_notify_seconds > 3 s` (5 min) | Alto                          |
| `DlqNotEmpty`                     | `max(amqp_dlq_depth) > 0` por 5 min         | Alto                             |
| `Http5xxHigh` / `HikariPoolSaturated` | taxa 5xx > 1% ou pool JDBC saturado      | Alto                             |
| `SosAckP95` / `PushFailures` / `WsNoConnections` | limiares operacionais           | Aviso                            |

### Sonda sintética (canário)

`SyntheticSosProbe` cria periodicamente um chamado isolado (`synthetic = true`, `next_escalation_at = null`, evento próprio `SyntheticProbeDispatched` na outbox) para destinatários de probe configurados (`SYNTHETIC_PROBE_RECIPIENT_IDS`), excluído das consultas do console, do gauge `sos_unacked_current`, do escalonamento e da abertura de ocorrências. O cliente k6 de exemplo (`perf/k6/synthetic-probe.js`) assina `/user/queue/sos` via STOMP e confirma o ACK, e `SyntheticSosProbeCleanupJob` expurga chamados sintéticos antigos.

---

## 15. Implantação

### 15.1 Perfis (solução mais barata → preparada para crescimento)

|                      | **Mínimo** (mais barato)                                            | **Equilibrado**                                   | **Crescimento**                                        |
| -------------------- | ------------------------------------------------------------------- | ------------------------------------------------- | ------------------------------------------------------ |
| Topologia            | 1 VM (≈ 4 vCPU / 8 GB, a validar) com Docker Compose                | 2 instâncias da app + 1 VM de banco com _standby_ | N instâncias, Postgres HA, réplica de leitura, CDN     |
| Componentes          | Nginx, app, Postgres/PostGIS, Redis, Garage, observabilidade enxuta | + stack Grafana dedicada; RabbitMQ opcional       | + Kafka opcional; tiles/estáticos em CDN; orquestração |
| Disponibilidade alvo | 99,5 %                                                              | 99,9 %                                            | 99,95 %                                                |
| Custo relativo       | $                                                                   | $$                                                | $$$                                                    |
| Indicado para        | Estado que quer começar; baixa temporada                            | Alta temporada com SOS em produção                | Vários polos de praia, grandes eventos                 |

**Recomendação:** começar em **Mínimo** com backup testado e **escalar para Equilibrado antes da alta temporada**. Não há necessidade comprovada de Kubernetes para esta carga; Compose (ou Docker Swarm, se o órgão já usar) basta.

**Perfil `prod` e JVM em container.** `SPRING_PROFILES_ACTIVE=prod` ativa `application-prod.yml`, que fixa cookie `Secure` e `server.forward-headers-strategy=native`. O boot recusa chave de cifragem/JWT de desenvolvimento, seed de dev ligado, storage `stub` e cookie sem `Secure`. A allowlist de `Origin` de `/refresh` e `/logout` vem de `SECURITY_ALLOWED_ORIGINS`, é **obrigatória** e só aceita `https://`: a lista padrão é a de desenvolvimento e o boot falha em vez de deixar o `/refresh` do domínio real respondendo `403`. O Nginx deve continuar sendo o único proxy interno a emitir `X-Forwarded-For` e preservar `X-Forwarded-Proto`; fora das faixas privadas, ajuste `server.tomcat.remoteip.internal-proxies`. No `backend/Dockerfile`, a JVM roda com `JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70.0 -XX:InitialRAMPercentage=40.0 -XX:+UseG1GC -XX:+UseStringDeduplication -XX:+ExitOnOutOfMemoryError"` para controlar o consumo de RAM em containers e deduplicar payloads JSON/GeoJSON repetitivos.

### 15.2 Estrutura de implantação

```
deploy/
├── compose.yaml                 # perfil mínimo
├── compose.balanced.yaml        # overrides do perfil equilibrado
├── .env.example
├── nginx/                       # nginx.conf, micro-cache, headers, limites
├── observability/               # otel-collector, prometheus, loki, dashboards Grafana
├── backup/                      # scripts pg_basebackup + WAL + teste de restauração
└── runbooks/                    # SOS parado, restore, rotação de segredos, pré-temporada
```

### 15.3 CI/CD

Pipeline (GitHub Actions ou Jenkins): build → testes unitários → testes de módulos (`verify`) → testes de integração com **Testcontainers** (PostGIS, Redis, Garage) → SAST/SCA → imagem versionada (digest + SBOM) → publicação no registry → implantação por tag. _Releases_ semânticos com _changelog_.

### 15.4 Backup e recuperação

- `pg_basebackup` diário + arquivamento de WAL (ferramenta como pgBackRest ou WAL-G) → **RPO ≤ 15 min**.
- Cópia fora da instalação (outro bucket/site).
- **Teste de restauração trimestral** (runbook + registro). Backup não testado não é backup.
- Objetos de mídia: replicação/versionamento conforme o provedor.

---

## 16. Resiliência e modos de falha

| Falha                                    | Efeito                              | Comportamento projetado                                                                                               |
| ---------------------------------------- | ----------------------------------- | --------------------------------------------------------------------------------------------------------------------- |
| PostgreSQL indisponível                  | SOS não pode ser criado             | Cliente exibe em ≤ 5 s "ligue 193"; alerta crítico; leitura pública servida do micro-cache (_stale_).                 |
| Redis indisponível                       | Cache/rate limit/fan-out degradados | Leituras vão ao banco; SOS **fail-open**; console passa a depender do polling de reconciliação (10 s).                |
| WebSocket caiu                           | Console não recebe em tempo real    | Web Push e polling entregam; reconexão com backoff.                                                                   |
| Serviço de push indisponível             | Sem alerta em segundo plano         | WS e polling continuam; alerta de falha de push.                                                                      |
| Login/refresh degradado (banco ou Redis) | Sem novos logins/refresh            | Access tokens vigentes continuam validados localmente; operacionais mantêm a sessão até a expiração; alerta.          |
| Armazenamento S3 indisponível            | Sem fotos                           | Núcleo (SOS, bandeira, mapa) segue; uploads falham com mensagem clara.                                                |
| Provedor de maré fora                    | Previsão não renova                 | Serve do banco; alerta se < 48 h restantes.                                                                           |
| Perda de rede do guarda-vidas            | Console cego                        | Indicador visível "sem conexão"; procedimento operacional de contingência (rádio/telefone); SMS como extensão futura. |
| Instância da app cai                     | Redução de capacidade               | Nginx remove do _upstream_; Outbox republica eventos pendentes ao subir.                                              |
| RabbitMQ indisponível (perfil `rabbit`)  | Notificação não sai pelo broker     | Evento continua `PENDING` e o sweep reenvia; STOMP direto e polling de reconciliação entregam; alerta de DLQ/fila.     |
| Seleção de destinatários falhou ou lenta | Despacho sem o destinatário ideal   | Chamado é gravado com fallback KNN e coordenação (RN03); métrica `sos_dispatch_without_recipient_total`; nunca bloqueia. |
| Nenhum plantão aberto no raio            | Ninguém elegível em campo           | KNN puro + coordenação central; a resposta orienta o 193; o fallback fica registrado em `emergency_dispatches`.        |
| Posição da base móvel desatualizada      | Base notificada fora de lugar       | `last_position_at` + `position_stale` no despacho; posto fixo tem preferência; console mostra a idade da posição.      |

**Padrões:** _timeouts_ explícitos em toda chamada externa; _retry_ apenas em operações idempotentes; _circuit breaker_ (Resilience4j) para provedor de maré e SMTP; _bulkhead_ separando pools das rotas críticas (SOS/ops) das rotas públicas.

---

## 17. Riscos arquiteturais

| Categoria          | Risco                                                                                                   | Mitigação                                                                                                          |
| ------------------ | ------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------ |
| **Dual write**     | Gravar SOS no banco e notificar por outro canal pode perder o alerta se o app cair entre as duas ações. | Transactional Outbox (event publication registry) + reenvio na inicialização + reconciliação por polling.          |
| **Dual write**     | Invalidar cache e gravar no banco em passos separados.                                                  | Invalidação por evento + TTL curto; leitura sempre tolera dado levemente antigo (bandeira tem validade explícita). |
| **Concorrência**   | Dois postos assumem o mesmo SOS.                                                                        | `UPDATE … WHERE status='DISPATCHED'` (CAS) + `version`.                                                            |
| **Concorrência**   | Quórum não enxerga reportes simultâneos.                                                                | `pg_advisory_xact_lock` por (praia, tipo).                                                                         |
| **Concorrência**   | Plantões duplicados do mesmo operador.                                                                  | Índice único parcial `ended_at IS NULL`.                                                                           |
| **Consistência**   | Eventos duplicados após _replay_ do Outbox.                                                             | Consumidores idempotentes (tags de push, CAS, `processed_events`).                                                 |
| **Consistência**   | Mensagens Pub/Sub perdidas no Redis.                                                                    | Verdade no banco; reconciliação periódica no console.                                                              |
| **Consistência**   | Broker decidir destinatário (routing key por geohash/célula).                                           | Seleção por chamado no banco (PostGIS); broker só transporta a lista já resolvida (§7.13).                          |
| **Concorrência**   | Publicação no broker segurando locks da outbox reivindicada.                                            | Reivindicar em transação curta, publicar fora dela e marcar `PUBLISHED` após o confirm.                            |
| **Consistência**   | Notificar sem prova de quem foi avisado.                                                                | `emergency_dispatches` por destinatário + `dispatchId` idempotente + `notified_at`.                                 |
| **Segurança**      | Tópico STOMP aberto expondo alerta a qualquer cliente.                                                  | JWT no `CONNECT` + `SUBSCRIBE` por allowlist de destino e papel; destino pessoal `/user/{id}/queue/sos`, `SEND` bloqueado e frame redigido. |
| **Operacional**    | Base móvel sem posição recente recebendo chamado de outra área.                                         | `last_position_at` + `position_stale`, preferência do posto fixo e idade da posição visível no console.            |
| **Escalabilidade** | Pico de leitura de verão.                                                                               | Micro-cache Nginx + Redis; sem WS para público; tiles estáticos; pré-escalonar para o perfil Equilibrado.          |
| **Escalabilidade** | Geoconsultas lentas.                                                                                    | Índices GIST, `ST_DWithin` sobre `geography`, EXPLAIN nos testes de carga; polígonos simplificados para o cliente. |
| **Segurança**      | Vazamento de dados pessoais/CPF.                                                                        | Seção 13.                                                                                                          |
| **Segurança**      | Abuso do SOS ou falsos reportes.                                                                        | Rate limit, geofence, moderação, auditoria.                                                                        |
| **Operacional**    | Estado sem equipe para operar a plataforma.                                                             | Perfil mínimo, runbooks, sonda sintética, atualizações documentadas.                                               |
| **Dependência**    | Componente que perde manutenção (como ocorreu com o MinIO CE).                                          | Portas/adaptadores para S3, tide e broker; revisão semestral de dependências no projeto.                           |
| **Produto**        | Falsa sensação de segurança ("socorro enviado").                                                        | "Ligar 193" sempre visível; estados do SOS explícitos; texto legal; ack obrigatório.                               |
| **Legal**          | Responsabilidade civil e tratamento de dados.                                                           | Termos claros; controlador é o órgão; revisão jurídica local.                                                      |

---

## 18. Alternativas consideradas

| Alternativa                                                          | Veredito                                                                                                                                                                                                                                                                                                                                                              |
| -------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Microserviços** (SOS separado)                                     | Rejeitada. Carga não exige; multiplica operação. Se um dia o SOS precisar de isolamento, o módulo `emergency` já tem fronteira para ser extraído.                                                                                                                                                                                                                     |
| **Event Sourcing / CQRS**                                            | Rejeitada. Sem necessidade; auditoria já atendida por `audit_log` + `emergency_call_events`.                                                                                                                                                                                                                                                                          |
| **Kafka como espinha dorsal**                                        | Rejeitada para o núcleo; mantida como adaptador opcional (seção 3 e 11.3).                                                                                                                                                                                                                                                                                            |
| **RabbitMQ obrigatório** (proposta inicial)                          | Rebaixada a opcional. Útil para isolar _workers_, mas não necessário no MVP.                                                                                                                                                                                                                                                                                          |
| **Filtro geográfico no broker** (routing key por geohash/célula)      | Rejeitada. Fronteira de célula não corresponde ao raio por posto, o raio muda por base, o operador se desloca e o broker não faz KNN. Quem escolhe é o PostGIS; o broker só entrega (§7.13, ADR-018).                                                                                                                                                                   |
| **Notificar todos e filtrar no cliente**                             | Rejeitada. Todo operador veria chamado de outra praia e "só os próximos" viraria cosmético; a autorização por escopo precisa ser do servidor.                                                                                                                                                                                                                    |
| **WebSocket para todos os banhistas**                                | Rejeitada. Polling cacheável é mais barato e resiliente.                                                                                                                                                                                                                                                                                                              |
| **Keycloak / IdP externo**                                           | Descartado por decisão do projeto (menos peças, identidade própria). Continua possível como adaptador OIDC opcional se um estado exigir SSO institucional.                                                                                                                                                                                                            |
| **MongoDB/NoSQL para geodados**                                      | Rejeitada. PostGIS resolve melhor e mantém consistência forte.                                                                                                                                                                                                                                                                                                        |
| **Elasticsearch / OpenSearch**                                       | **Adiado, não rejeitado.** Não entra no núcleo: dezenas a poucos milhares de documentos pesquisáveis são bem atendidos por `pg_trgm`, e um cluster de busca custa memória e operação na VM única (P5, RNF11). Vira adaptador opcional de `SearchPort` se houver geocodificação de logradouros do estado ou volume que o Postgres não sustente (critérios no ADR-014). |
| **Kubernetes**                                                       | Rejeitada para o início. Avaliar apenas no perfil Crescimento.                                                                                                                                                                                                                                                                                                        |
| **MinIO**                                                            | Rejeitado como padrão (projeto comunitário arquivado).                                                                                                                                                                                                                                                                                                                |
| **Mais simples:** apenas Postgres + app + Nginx, sem Redis           | Possível em demonstração, mas sem rate limit distribuído nem fan-out; não recomendado para produção com SOS.                                                                                                                                                                                                                                                          |
| **Mais complexa:** multi-região, Postgres HA com Patroni, CDN global | Reservada ao perfil Crescimento, se houver demanda comprovada.                                                                                                                                                                                                                                                                                                        |

---

## 19. Open source: licença, governança e adoção

### Licença (decisão D-06)

| Opção          | Vantagem                                                                                 | Desvantagem                                                     |
| -------------- | ---------------------------------------------------------------------------------------- | --------------------------------------------------------------- |
| **Apache-2.0** | Adoção máxima, concessão de patentes, amigável a órgãos públicos e fornecedores.         | Forks proprietários são permitidos; melhorias podem não voltar. |
| **AGPL-3.0**   | Quem hospedar versão modificada deve compartilhar o código; protege contra _fechamento_. | Alguns órgãos/fornecedores evitam AGPL; pode reduzir adoção.    |

**Decisão:** manter **MIT**, já presente no arquivo `LICENSE`, para reduzir barreiras de adoção e manter a licença alinhada ao estado atual do repositório. Conteúdo (textos educativos, imagens) pode usar licença separada (ex.: CC BY 4.0). Ver [ADR-006](adr/006-licenca-mit.md).

### Estrutura do repositório

```
MarAberto/
├── backend/                 # Gradle, Spring Boot, Spring Modulith
├── web/                     # PWA único: público + /operador, /gestao, /admin (feature-based, ver 6.1)
├── region-packs/            # se/, ba/, ... (GeoJSON + YAML)
├── deploy/                  # Compose, Nginx, observabilidade, runbooks
├── docs/ # Requirements, Architecture, adr/, ripd/
├── .github/                 # workflows, ISSUE_TEMPLATE, PULL_REQUEST_TEMPLATE
└── LICENSE · README · CONTRIBUTING · SECURITY · CODE_OF_CONDUCT
```

### Boas práticas de comunidade

- **Region Pack** documentado: como outro estado contribui com seus polígonos, postos e estações de maré.
- **ADRs** em `docs/adr/` (uma decisão por arquivo).
- **Security.md** com canal de divulgação responsável; o projeto lida com dados de segurança pública.
- **Versionamento semântico**, _changelog_, migrações Flyway compatíveis entre versões menores.
- **Dados de exemplo** e _seed_ de uma praia fictícia para desenvolvimento e demonstração.
- **Aviso legal** no README: ferramenta de apoio, não substitui o 193 nem a decisão do órgão.

---

## 20. Stack recomendada

| Camada              | Escolha                                                                            | Observação                                                                                                                          |
| ------------------- | ---------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------- |
| Linguagem           | Java 21 (ou 25 LTS)                                                                | Virtual Threads disponíveis; escolher a LTS conforme o parque do órgão.                                                             |
| Framework           | Spring Boot **4.1.x** + Spring Modulith (linha compatível)                         | Alvo após a migração planejada. A Etapa 1 usa Boot 3.3.4 + Modulith 1.2.13 (ADR-011); o Boot 3.5 saiu de suporte OSS em 30/06/2026. |
| Banco               | PostgreSQL 16+ com PostGIS                                                         | Flyway para migrações.                                                                                                              |
| Cache               | Redis                                                                              | Cache, rate limit, Pub/Sub, ZSET de ocupação.                                                                                       |
| Objetos             | S3-compatível (Garage no Compose)                                                  | Porta `ObjectStoragePort`.                                                                                                          |
| Identidade          | Spring Security (módulo `identity`)                                                | Argon2id, JWT curto + refresh com rotação, TOTP; OIDC opcional (gov.br).                                                            |
| Borda               | Nginx                                                                              | TLS, micro-cache, rate limit, PMTiles.                                                                                              |
| Mapa                | MapLibre GL JS + PMTiles                                                           | Tiles próprios do recorte regional.                                                                                                 |
| Clima               | `WeatherProvider` + OpenWeather                                                    | Chave `OPENWEATHER_API_KEY` opcional por instalação; chamadas somente no backend e respostas em cache.                              |
| Frontend            | React + TypeScript + Vite + Tailwind, PWA com service worker **manual versionado** | Um app, estrutura _feature-based_ (6.1); áreas `/operador`, `/gestao` e `/admin` em _chunks_ lazy.                                  |
| App mobile          | **Flutter** nativo em `mobile/` (ADR-031, substitui ADR-019)                       | Android e iOS para banhista e guarda-vidas (`LIFEGUARD`), FCM, alarme nativo, Foreground Service de plantão e sessão cifrada no Android KeyStore. Capacitor descomissionado de `web/`. |
| Busca               | PostgreSQL `pg_trgm` atrás de `SearchPort`                                         | OpenSearch opcional (ADR-014).                                                                                                      |
| Tempo real          | Spring WebSocket (STOMP) + Web Push (VAPID)                                        | Redis para fan-out.                                                                                                                 |
| Jobs                | `@Scheduled` + ShedLock                                                            | Maré, escalonamento, expiração.                                                                                                     |
| Resiliência         | Resilience4j                                                                       | Circuit breaker e bulkhead.                                                                                                         |
| Testes              | JUnit 5, Testcontainers, ArchUnit/Modulith, k6                                     | Carga do pico e do SOS.                                                                                                             |
| Observabilidade     | OpenTelemetry, Prometheus, Loki, Grafana                                           |                                                                                                                                     |
| Brokers (opcionais) | RabbitMQ, Kafka                                                                    | Via externalização do Modulith.                                                                                                     |

---

## 21. Decisão final

Adotar um **monólito modular** em Spring Boot sobre **PostgreSQL/PostGIS**, com **Redis**, **armazenamento S3-compatível**, **autenticação embutida** e **Nginx**, tendo **Outbox transacional** como mecanismo de eventos. Esse conjunto atende ao pico de leitura com cache barato e protege o único fluxo realmente crítico — o **SOS** — com persistência antes da notificação, reconhecimento obrigatório, escalonamento durável, canais redundantes e _fallback_ explícito para o 193.

**Kafka e RabbitMQ não são necessários para o MVP** e entram como adaptadores opcionais quando houver demanda concreta (analytics, integração, isolamento de _workers_). **MinIO sai do padrão** por estar com a edição comunitária arquivada; o projeto fala S3 por uma porta e traz Garage como padrão.

A arquitetura é deliberadamente simples de instalar (um Compose), honesta com o usuário sobre o que o app **não** garante, e preparada para evoluir por **portas e adaptadores**, sem reescrita, caso a adoção por vários estados exija mais escala. As decisões de produto D-01 a D-09 estão registradas em [Requirements.md](./Requirements.md) e nos ADRs correspondentes.

---

## Apêndice A — ADRs (formato curto)

Cada decisão da seção 3 deve virar um arquivo `docs/adr/NNN-titulo.md` com: **Contexto · Decisão · Alternativas · Consequências · Status**. Exemplo:

```markdown
# ADR-004: Sem broker obrigatório

- Status: Aceito (2026-11-06)
- Contexto: volume de eventos é baixo; estados têm TI pequena; Outbox garante entrega at-least-once.
- Decisão: usar eventos de domínio + Spring Modulith; RabbitMQ/Kafka apenas como perfis opcionais.
- Alternativas: RabbitMQ obrigatório; Kafka obrigatório.
- Consequências: menos componentes para operar; menor isolamento de workers até que o perfil `rabbit` seja ativado.
```

## Apêndice B — Pontos a validar com testes

1. **Latência p95 do SOS** ponta a ponta em 4G real (RNF01), com push e WebSocket.
2. **Capacidade do perfil mínimo** sob o pico simulado (6.000 simultâneos, ≥ 90 % cache).
3. **Entrega de Web Push** nos aparelhos reais dos operacionais (Android e iOS).
4. **Desempenho das consultas PostGIS** com os polígonos reais do estado.
5. **Termos de uso** das fontes de maré e dos dados cartográficos antes de redistribuí-los no repositório.
