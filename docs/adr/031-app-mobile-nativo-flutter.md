# ADR-031: Aplicativo mobile nativo em Flutter (substitui ADR-019)

- **Status:** Aceito (2026-12-02, consolidado na v1.1.0 e endurecido na v1.2.0) — **substitui a [ADR-019](019-app-mobile-com-capacitor.md)**.
- **Contexto:** A ADR-019 empacotou o PWA (`web/`) em Capacitor 8 para acelerar a entrega do primeiro APK. Em uso real e nas auditorias pós-v1.0.2, as limitações do WebView ficaram evidentes para um app de salvamento aquático: dependência do ciclo de vida do WebView para alarme sonoro em tela bloqueada, dificuldade de manter o lease de plantão (`PT15M`) com a tela apagada, ausência de armazenamento nativo cifrado no Android KeyStore sem plugins de terceiros e necessidade de experiência nativa de mapa e SOS em <= 3 s.
- **Decisão:**
  - **Descomissionar o Capacitor de `web/`.** O diretório `web/` passa a atuar exclusivamente como **Web/PWA** (público, `/operador`, `/gestao` e `/admin`).
  - **Adotar o aplicativo nativo em Flutter (`mobile/`)** como cliente mobile oficial para **banhistas (público)** e **guarda-vidas (`LIFEGUARD`)**. Coordenação (`/gestao`) e Administração (`/admin`) permanecem no painel web.
  - **Prioridade a recursos nativos (sem dependências supérfluas):**
    - HTTP nativo via `dart:io` (`ApiClient`) com `https://` obrigatório em `kReleaseMode` e `network_security_config.xml` (`cleartextTrafficPermitted="false"`, preparado para Certificate Pinning SPKI em produção).
    - Sessão JWT cifrada em repouso no **Android KeyStore (AES-256-GCM)** via `MethodChannel` (`MainActivity.kt`), sem `SharedPreferences` em texto claro.
    - Alarme nativo de SOS (`SosAlarmManager.kt`) com `USE_FULL_SCREEN_INTENT`, `showWhenLocked`/`turnScreenOn` dinâmicos apenas durante o alarme ativo e gatilho via **FCM**.
    - **Manutenção de plantão em segundo plano (v1.2.0):** no Android, `ShiftLeaseService` (`foregroundServiceType="location"`) mantém o lease (`PT15M`) e o envio de posição/heartbeat ativos mesmo com a tela apagada, guardando o bearer token apenas em memória e encerrando-se automaticamente ao fechar o plantão ou expirar a sessão. No iOS, `Info.plist` declara `NSLocationAlwaysAndWhenInUseUsageDescription` e `UIBackgroundModes` (`location`, `remote-notification`).
    - **SOS rápido e refinamento (v1.2.0):** leitura rápida de GPS (`getLastKnownPosition` fresca ou `medium` com timeout de 2 s) para envio em <= 3 s (RNF01), seguida de refinamento de alta precisão (`PATCH /api/v1/emergency-calls/{clientRequestId}/location`) e acompanhamento de status (`GET /api/v1/emergency-calls/{clientRequestId}`) usando o `clientRequestId` como capability sem conta (ADR-001).
    - **Endurecimento mobile (v1.2.0):** pausa automática de pollings REST em segundo plano (`WidgetsBindingObserver`) e `FLAG_SECURE` em telas que exibem PII de vítimas (`OccurrenceSheet`).
- **Consequências:**
  - **Ganho:** controle direto de ciclo de vida, notificações full-screen, KeyStore, Foreground Service e performance de UI em aparelhos modestos.
  - **Custo:** manutenção de duas interfaces de cliente (`web/` React para navegador/gestão/admin e `mobile/` Flutter para banhista/guarda-vidas), mitigado pelo contrato REST único versionado em `/api/v1/**`.
