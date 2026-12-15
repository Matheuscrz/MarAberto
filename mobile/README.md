# MarAberto Mobile (Flutter)

Aplicativo nativo Android/iOS do MarAberto (ADR-031) para público geral e guarda-vidas (`LIFEGUARD`).

## Execução e Build Econômico

Para desenvolvimento apontando para um túnel HTTPS ou ambiente local:

```bash
DART_VM_OPTIONS="--old_gen_heap_size=1024" flutter build apk --debug \
  --dart-define=API_BASE_URL=https://<seu-tunel>.trycloudflare.com
```

Para análise estática e testes unitários:

```bash
DART_VM_OPTIONS="--old_gen_heap_size=1024" flutter analyze
DART_VM_OPTIONS="--old_gen_heap_size=1024" flutter test
```

## Endurecimento Android: Certificate Pinning (SPKI)

O Android aplica `network_security_config.xml` distinto por tipo de build (`mobile/android/app/build.gradle.kts`):

- **`debug`**: usa `src/debug/res/xml/network_security_config.xml` sem pinning e confiando em CAs de `system` e `user` (permite interceptação via Burp Suite em testes DAST locais), mantendo `cleartextTrafficPermitted="false"`.
- **`release`**: exige configuração explícita de pinning SPKI SHA-256 e gera `build/generated/res/pinning/release/xml/network_security_config.xml` confiando apenas em CAs de `system`.

### 1. Extração do hash SPKI SHA-256

Extraia o SPKI do certificado atual (primário) e do certificado/chave de backup (intermediária da CA ou chave reserva gerada offline):

```bash
# Pin primário (leaf do domínio de produção)
openssl s_client -servername api.maraberto.exemplo.gov.br -connect api.maraberto.exemplo.gov.br:443 </dev/null 2>/dev/null \
  | openssl x509 -pubkey -noout \
  | openssl pkey -pubin -outform der \
  | openssl dgst -sha256 -binary \
  | openssl enc -base64
```

Para um certificado local/CA de backup em arquivo PEM (`backup-ca.pem`):

```bash
openssl x509 -in backup-ca.pem -pubkey -noout \
  | openssl pkey -pubin -outform der \
  | openssl dgst -sha256 -binary \
  | openssl enc -base64
```

### 2. Parâmetros de Build (Gradle / Env)

| Propriedade Gradle | Variável de Ambiente | Obrigatória em `release` | Descrição |
| --- | --- | --- | --- |
| `-PpinDomain=...` | `MARABERTO_PIN_DOMAIN` | Sim | Domínio da API (`includeSubdomains="true"`). |
| `-PpinPrimary=...` | `MARABERTO_PIN_PRIMARY` | Sim | Hash SPKI SHA-256 em Base64 do certificado ativo. |
| `-PpinBackup=...` | `MARABERTO_PIN_BACKUP` | Sim | Hash SPKI SHA-256 em Base64 distinto do primário. |
| `-PpinExpiration=...` | `MARABERTO_PIN_EXPIRATION` | Não (padrão `2028-01-01`) | Data ISO (`YYYY-MM-DD`) de expiração do `<pin-set>`. |
| `-PallowUnpinnedRelease=true` | `MARABERTO_ALLOW_UNPINNED_RELEASE=true` | Não | Fallback explícito para builds `release` de homologação/QA sem domínio fixo. |
| `-PenablePinningInDebug=true` | `MARABERTO_ENABLE_PINNING_IN_DEBUG=true` | Não | Ativa a geração do `<pin-set>` também no build `debug` para validação em aparelho. |

Exemplo de build de produção:

```bash
MARABERTO_PIN_DOMAIN=api.maraberto.exemplo.gov.br \
MARABERTO_PIN_PRIMARY=<SPKI_PRIMARIO_BASE64> \
MARABERTO_PIN_BACKUP=<SPKI_BACKUP_BASE64> \
MARABERTO_PIN_EXPIRATION=2028-01-01 \
DART_VM_OPTIONS="--old_gen_heap_size=1024" flutter build appbundle --release \
  --dart-define=API_BASE_URL=https://api.maraberto.exemplo.gov.br
```

### 3. Rotação Segura de Certificado (Runbook)

1. Nunca reutilize o mesmo hash em `pinPrimary` e `pinBackup` (o Gradle bloqueia hashes idênticos).
2. Antes de renovar ou trocar a chave do servidor (ou antes de atingir `pinExpiration`), gere o novo par de chaves e publique uma versão do app com o **novo** SPKI em `pinBackup` mantendo o atual em `pinPrimary`.
3. Aguarde a janela mínima de adoção da nova versão pelos usuários.
4. Realize a troca do certificado no servidor/CDN para a chave que estava em `pinBackup`.
5. Na release seguinte, mova o novo certificado ativo para `pinPrimary` e defina um novo `pinBackup` + nova data `pinExpiration`.

## Proteção de Segredos e Polling

- **Telas sensíveis (`FLAG_SECURE`)**: `WindowSecurity.setSecure(true/false)` com contagem de profundidade protege telas de PII de vítimas (`OccurrenceSheet`) e de configuração/recuperação MFA (`_MfaSetupDialog` e `_showRecoveryCodes` em `ProfilePage`).
- **Área de transferência (`EXTRA_IS_SENSITIVE`)**: `WindowSecurity.copySensitive` marca `ClipDescription.EXTRA_IS_SENSITIVE = true` no Android 13+ ao copiar segredo TOTP e códigos de recuperação.
- **Polling em background**: controladores e telas (`MapController`, `SosSheet`, `ShiftPanel`, `SosPage`, `OccurrencesPage`, `OccupancySampler`) observam `WidgetsBindingObserver` e cancelam `Timer.periodic` fora de `AppLifecycleState.resumed`.

## Publicação e CI/CD (Android & iOS)

Para o passo a passo completo de publicação empresarial na Google Play Store e Apple App Store (incluindo FCM no iOS sem Mac, Fastlane Match e exemplo de workflow GitHub Actions), consulte [docs/manuais/manual-deploy-mobile-cicd.md](../docs/manuais/manual-deploy-mobile-cicd.md).
