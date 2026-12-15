# Manual de Publicação e CI/CD: MarAberto Mobile (Android & iOS)

> **Nota:** Este documento é um **guia de referência e exemplo documentado** para quando a equipe/instituição for publicar o app nativo (`mobile/`) na Google Play Store e na Apple App Store via **GitHub Actions + Fastlane** (incluindo build iOS em runner `macos-latest`, sem necessidade de Mac local). **Nenhum workflow de deploy está ativo em `.github/workflows/` por padrão.**

---

## O que o projeto já tem pronto em `mobile/`

Antes de começar, parte da preparação nativa já está configurada na base do MarAberto:

- **Bundle ID / Application ID padrão:** `org.maraberto.app` *(forks estaduais podem personalizar em `mobile/android/app/build.gradle.kts` e `mobile/ios/Runner.xcodeproj/project.pbxproj`)*.
- **iOS 15.0+:** `IPHONEOS_DEPLOYMENT_TARGET = 15.0` no Xcode e `mobile/ios/Podfile` versionado com `use_frameworks! :linkage => :static` e `use_modular_headers!` (compatível com `firebase_core` e `firebase_messaging`).
- **Permissões iOS (`mobile/ios/Runner/Info.plist`):** já inclui `NSLocationWhenInUseUsageDescription`, `NSLocationAlwaysAndWhenInUseUsageDescription`, `NSCameraUsageDescription`, `NSPhotoLibraryUsageDescription`, `NSFaceIDUsageDescription`, `UIBackgroundModes` (`location`, `remote-notification`) e `ITSAppUsesNonExemptEncryption = false`.
- **Canais nativos iOS (`mobile/ios/Runner/AppDelegate.swift`):** Keychain para sessão JWT, Face ID / Touch ID (`LocalAuthentication`), blur de privacidade + `UIPasteboard` `localOnly`, seletor de fotos (`PHPickerViewController` / câmera) e alerta sonoro/vibratório de SOS.
- **Certificate Pinning Android (`mobile/android/app/build.gradle.kts`):** obrigatório em builds `release` (via `MARABERTO_PIN_DOMAIN`, `MARABERTO_PIN_PRIMARY`, `MARABERTO_PIN_BACKUP` ou fallback explícito `MARABERTO_ALLOW_UNPINNED_RELEASE=true` em QA).

---

## Fase 1: Requisitos Institucionais / Burocráticos

Para publicar em nome da instituição/órgão ou pessoa jurídica (evitando bloqueios e isentando da regra de 14 dias de testes fechados do Google Play para contas pessoais):

- [ ] **Solicitar o Número D-U-N-S (Gratuito)**
  - Solicite pelo portal da Dun & Bradstreet (ou pelo fluxo da Apple Developer).
  - *Atenção:* A validação leva alguns dias úteis. Conclua antes de abrir as contas nas lojas.
- [ ] **Validar Dados e Presença Digital**
  - CNPJ ativo com razão social e endereço idênticos ao cadastro D-U-N-S.
  - Site institucional no ar com domínio próprio.
  - E-mail institucional funcional (ex.: `contato@instituicao.gov.br` ou `contato@suaempresa.com.br`).
  - Página pública com a **Política de Privacidade** adequada à LGPD (explicando coleta anônima de ocupação com `k >= 5`, uso de localização e ausência de histórico de rastreamento).
- [ ] **Criar Contas de Desenvolvedor (Tipo Organização)**
  - **Apple Developer Program:** Cadastro organizacional (**US$ 99/ano**; órgãos governamentais elegíveis podem solicitar isenção de taxa diretamente à Apple).
  - **Google Play Console:** Cadastro organizacional (**US$ 25 taxa única**).

---

## Fase 2: Configuração do Firebase (FCM) no iOS sem Mac

O MarAberto usa **Firebase Cloud Messaging (FCM)** para acordar o console do guarda-vidas em chamados SOS. Sem Mac/Xcode local, os arquivos nativos do iOS são preparados via editor de código:

### 1. Portal da Apple (Apple Developer)
- [ ] Em *Certificates, Identifiers & Profiles > Identifiers*, crie o **App ID** com o Bundle ID do seu fork (padrão: `org.maraberto.app`).
- [ ] Habilite a capability **Push Notifications** nesse App ID e salve.
- [ ] Em **Keys**, gere uma nova chave habilitando **Apple Push Notifications service (APNs)** e baixe o arquivo `.p8` *(guarde em cofre seguro; só pode ser baixado uma vez)*. Anote o **Key ID** e o **Team ID**.

### 2. Console do Firebase
- [ ] No projeto Firebase do MarAberto (onde já existe o app Android com `google-services.json`), clique em **Adicionar app > iOS**.
- [ ] Informe exatamente o mesmo **Bundle ID** cadastrado na Apple.
- [ ] Baixe `GoogleService-Info.plist` e salve em `mobile/ios/Runner/GoogleService-Info.plist` *(não commite credenciais privadas em repositório público; em CI, injete via secret Base64)*.
- [ ] No Firebase, vá em **Configurações do Projeto > Cloud Messaging**, selecione o app iOS e faça upload da chave **APNs (`.p8`)** informando **Key ID** e **Team ID**.

### 3. Entitlements de Push no iOS (Sem Xcode)
- [ ] Crie `mobile/ios/Runner/Runner.entitlements`:
  ```xml
  <?xml version="1.0" encoding="UTF-8"?>
  <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
  <plist version="1.0">
  <dict>
    <key>aps-environment</key>
    <string>production</string>
  </dict>
  </plist>
  ```
- [ ] Em `mobile/ios/Runner.xcodeproj/project.pbxproj`, referencie `CODE_SIGN_ENTITLEMENTS = Runner/Runner.entitlements;` nas configurações de build `Release` e `Profile` do target `Runner`.
- [ ] Confirme que `mobile/ios/Runner/Info.plist` mantém `UIBackgroundModes` com `location` e `remote-notification` (já configurados).

---

## Fase 3: Preparação das Assinaturas e APIs das Lojas

### Android (Google Play)
- [ ] **Gerar a Keystore de produção** (localmente, fora do repositório):
  ```bash
  keytool -genkey -v -keystore upload-keystore.jks \
    -keyalg RSA -keysize 2048 -validity 10000 -alias upload
  ```
- [ ] **Converter a Keystore para Base64** (para o GitHub Secrets):
  - *Linux/macOS:* `base64 -w 0 upload-keystore.jks`
  - *Windows (PowerShell):* `[Convert]::ToBase64String([IO.File]::ReadAllBytes("upload-keystore.jks"))`
- [ ] **Criar Service Account no Google Cloud:**
  - No Google Play Console: *Configurações > Acesso à API* → vincule um projeto Google Cloud → crie uma **Conta de Serviço** → gere a chave **JSON** → conceda permissão de gerenciamento de lançamentos no Play Console.
- [ ] **Primeiro Upload Manual:** Crie o app no Google Play Console, preencha a ficha da loja e envie manualmente o primeiro `.aab` gerado com `flutter build appbundle --release` na faixa de **Teste Interno** para liberar a API de upload automático.

### iOS (App Store Connect + Fastlane Match)
- [ ] **Criar App no App Store Connect:** *Meus Apps > Novo App* → iOS → selecione o Bundle ID cadastrado e defina o SKU.
- [ ] **Gerar Chave de API do App Store Connect:**
  - *Usuários e Acesso > Integrações > Chaves de API do App Store Connect*.
  - Crie uma chave com perfil **Administrador** ou **Gerente de Apps**.
  - Baixe o `.p8` e anote **Key ID** e **Issuer ID**.
- [ ] **Criar Repositório Privado de Certificados (Fastlane Match):**
  - Na organização do GitHub, crie um repositório **privado** (ex.: `maraberto-ios-certificates`) para armazenar certificados e provisioning profiles criptografados.
  - Gere um **Fine-grained PAT** (ou chave SSH de deploy) com leitura/escrita restrita a esse repositório.

---

## Fase 4: Exemplo de Configuração do Fastlane (`mobile/`)

> **Lembrete:** Como o app Flutter fica no subdiretório `mobile/`, os arquivos do Fastlane devem ficar dentro de `mobile/android/` e `mobile/ios/`.

### 1. Android (`mobile/android/`)

`mobile/android/Gemfile`:
```ruby
source "https://rubygems.org"
gem "fastlane"
```

`mobile/android/fastlane/Fastfile`:
```ruby
default_platform(:android)

platform :android do
  desc "Envia o AAB para a faixa de Teste Interno da Play Store"
  lane :internal do
    upload_to_play_store(
      track: 'internal',
      aab: '../build/app/outputs/bundle/release/app-release.aab',
      skip_upload_metadata: true,
      skip_upload_images: true,
      skip_upload_screenshots: true
    )
  end
end
```

### 2. iOS (`mobile/ios/`)

`mobile/ios/Gemfile`:
```ruby
source "https://rubygems.org"
gem "fastlane"
```

`mobile/ios/fastlane/Matchfile`:
```ruby
git_url("https://github.com/SUA-ORG/maraberto-ios-certificates.git")
storage_mode("git")
type("appstore")
app_identifier(["org.maraberto.app"])
```

`mobile/ios/fastlane/Fastfile`:
```ruby
default_platform(:ios)

platform :ios do
  desc "Sincroniza certificados, assina e envia para o TestFlight"
  lane :beta do
    setup_ci

    api_key = app_store_connect_api_key(
      key_id: ENV["ASC_KEY_ID"],
      issuer_id: ENV["ASC_ISSUER_ID"],
      key_content: ENV["ASC_KEY_P8"],
      is_key_content_base64: false
    )

    match(
      type: "appstore",
      api_key: api_key,
      readonly: false
    )

    build_app(
      workspace: "Runner.xcworkspace",
      scheme: "Runner",
      export_method: "app-store"
    )

    upload_to_testflight(
      api_key: api_key,
      skip_waiting_for_build_processing: true
    )
  end
end
```

---

## Fase 5: Exemplo de Workflow GitHub Actions (Documentação)

> **Segurança (CVE Gate):** Ao ativar o workflow real no repositório, substitua as tags de Actions (`@v4`, `@v2`) pelos **commit SHAs completos** (como já é feito em `.github/workflows/ci.yml`).

### 1. Secrets necessários no GitHub (`Settings > Secrets and variables > Actions`)

| Secret | Uso |
|---|---|
| `MARABERTO_API_BASE_URL` | URL HTTPS da API de produção (`--dart-define=API_BASE_URL=...`) |
| `MARABERTO_PIN_DOMAIN` | Domínio da API para Certificate Pinning SPKI no Android |
| `MARABERTO_PIN_PRIMARY` | Hash SPKI SHA-256 (Base64) do certificado primário |
| `MARABERTO_PIN_BACKUP` | Hash SPKI SHA-256 (Base64) do certificado de backup |
| `MARABERTO_PIN_EXPIRATION` | Data ISO (`YYYY-MM-DD`) de expiração do `<pin-set>` |
| `ANDROID_GOOGLE_SERVICES_JSON_BASE64` | `google-services.json` em Base64 (opcional se FCM habilitado) |
| `IOS_GOOGLE_SERVICE_INFO_PLIST_BASE64` | `GoogleService-Info.plist` em Base64 (opcional se FCM habilitado) |
| `ANDROID_KEYSTORE_BASE64` | `upload-keystore.jks` em Base64 |
| `ANDROID_KEYSTORE_PASSWORD` | Senha da keystore Android |
| `ANDROID_KEY_ALIAS` | Alias da chave (ex.: `upload`) |
| `ANDROID_KEY_PASSWORD` | Senha do alias da chave |
| `GOOGLE_PLAY_JSON_KEY` | JSON completo da Service Account do Google Play |
| `ASC_KEY_ID` | Key ID da App Store Connect API |
| `ASC_ISSUER_ID` | Issuer ID da App Store Connect API |
| `ASC_KEY_P8` | Conteúdo completo do arquivo `.p8` da App Store Connect API |
| `MATCH_PASSWORD` | Senha forte para criptografia do repositório Fastlane Match |
| `MATCH_GIT_BASIC_AUTHORIZATION` | Base64 de `usuario:PAT` com acesso ao repo de certificados |

### 2. Exemplo de `.github/workflows/mobile-deploy.yml` *(não criado ainda)*

```yaml
name: Mobile Deploy (Play Store & TestFlight)

on:
  push:
    tags:
      - 'mobile-v*' # Ex.: mobile-v1.2.0
  workflow_dispatch:

permissions:
  contents: read

concurrency:
  group: mobile-deploy-${{ github.ref }}
  cancel-in-progress: false

jobs:
  deploy_android:
    name: Build & Deploy Android (AAB)
    runs-on: ubuntu-latest
    timeout-minutes: 25
    defaults:
      run:
        working-directory: mobile
    steps:
      - name: Checkout
        uses: actions/checkout@<COMMIT_SHA>

      - name: Configurar JDK 17
        uses: actions/setup-java@<COMMIT_SHA>
        with:
          distribution: temurin
          java-version: '17'

      - name: Configurar Flutter (stable)
        uses: subosito/flutter-action@<COMMIT_SHA>
        with:
          channel: stable
          cache: true

      - name: Restaurar Keystore e Firebase Android
        run: |
          echo "${{ secrets.ANDROID_KEYSTORE_BASE64 }}" | base64 --decode > android/app/upload-keystore.jks
          cat <<EOF > android/key.properties
          storePassword=${{ secrets.ANDROID_KEYSTORE_PASSWORD }}
          keyPassword=${{ secrets.ANDROID_KEY_PASSWORD }}
          keyAlias=${{ secrets.ANDROID_KEY_ALIAS }}
          storeFile=upload-keystore.jks
          EOF
          if [ -n "${{ secrets.ANDROID_GOOGLE_SERVICES_JSON_BASE64 }}" ]; then
            echo "${{ secrets.ANDROID_GOOGLE_SERVICES_JSON_BASE64 }}" | base64 --decode > android/app/google-services.json
          fi

      - name: Instalar dependências e validar
        run: |
          flutter pub get --enforce-lockfile
          flutter analyze
          flutter test

      - name: Gerar App Bundle (release com SPKI Pinning)
        env:
          MARABERTO_PIN_DOMAIN: ${{ secrets.MARABERTO_PIN_DOMAIN }}
          MARABERTO_PIN_PRIMARY: ${{ secrets.MARABERTO_PIN_PRIMARY }}
          MARABERTO_PIN_BACKUP: ${{ secrets.MARABERTO_PIN_BACKUP }}
          MARABERTO_PIN_EXPIRATION: ${{ secrets.MARABERTO_PIN_EXPIRATION }}
        run: |
          flutter build appbundle --release \
            --dart-define=API_BASE_URL=${{ secrets.MARABERTO_API_BASE_URL }}

      - name: Enviar para Play Store (Teste Interno)
        working-directory: mobile/android
        env:
          SUPPLY_JSON_KEY_DATA: ${{ secrets.GOOGLE_PLAY_JSON_KEY }}
        run: |
          bundle install
          bundle exec fastlane internal

  deploy_ios:
    name: Build & Deploy iOS (TestFlight)
    runs-on: macos-latest
    timeout-minutes: 35
    defaults:
      run:
        working-directory: mobile
    steps:
      - name: Checkout
        uses: actions/checkout@<COMMIT_SHA>

      - name: Configurar Flutter (stable)
        uses: subosito/flutter-action@<COMMIT_SHA>
        with:
          channel: stable
          cache: true

      - name: Restaurar GoogleService-Info.plist (se configurado)
        run: |
          if [ -n "${{ secrets.IOS_GOOGLE_SERVICE_INFO_PLIST_BASE64 }}" ]; then
            echo "${{ secrets.IOS_GOOGLE_SERVICE_INFO_PLIST_BASE64 }}" | base64 --decode > ios/Runner/GoogleService-Info.plist
          fi

      - name: Instalar dependências e CocoaPods
        run: |
          flutter pub get --enforce-lockfile
          cd ios && pod install --repo-update

      - name: Compilar iOS (release sem assinatura)
        run: |
          flutter build ios --release --no-codesign \
            --dart-define=API_BASE_URL=${{ secrets.MARABERTO_API_BASE_URL }}

      - name: Assinar via Match e enviar para TestFlight
        working-directory: mobile/ios
        env:
          ASC_KEY_ID: ${{ secrets.ASC_KEY_ID }}
          ASC_ISSUER_ID: ${{ secrets.ASC_ISSUER_ID }}
          ASC_KEY_P8: ${{ secrets.ASC_KEY_P8 }}
          MATCH_PASSWORD: ${{ secrets.MATCH_PASSWORD }}
          MATCH_GIT_BASIC_AUTHORIZATION: ${{ secrets.MATCH_GIT_BASIC_AUTHORIZATION }}
        run: |
          bundle install
          bundle exec fastlane beta
```

---

## Fase 6: Checklist Final de Lançamento nas Lojas

1. **Validação em aparelhos físicos:**
   - **Android:** Baixe pela faixa *Teste Interno* do Google Play e valide mapa, GPS, SOS, biometria, câmera/galeria e Certificate Pinning.
   - **iOS:** Instale pelo **TestFlight** em um iPhone físico e valide abertura/mapa, Face ID, persistência de sessão (Keychain), câmera/PHPicker, `UIPasteboard` (`localOnly`) e notificações push (FCM).
2. **Assets e declarações obrigatórias:**
   - Ícone iOS `1024x1024 px` **sem canal alfa/transparência**.
   - Screenshots nos formatos exigidos (iPhone 6.7" / 6.5" e smartphones Android).
   - Formulários de **Segurança de Dados (Google)** e **Privacidade do App (Apple)**: declarar localização, Firebase/FCM e coleta anônima de ocupação com consentimento explícito.
   - **Aviso institucional na descrição e notas de revisão:** deixar explícito que o MarAberto é ferramenta de apoio operacional e **não substitui o 193**.
   - **Conta de revisão (`LIFEGUARD` de demonstração):** fornecer usuário/senha de homologação nas notas de revisão da Apple e do Google para que os revisores testem o console do guarda-vidas (incluindo explicação do uso de localização em segundo plano durante plantão ativo).
3. **Fluxo recorrente de nova versão:**
   - Atualize `version:` em `mobile/pubspec.yaml` (ex.: `1.2.1+3`).
   - Faça o commit, crie e envie a tag:
     ```bash
     git tag mobile-v1.2.1
     git push origin mobile-v1.2.1
     ```
   - Acompanhe o pipeline na aba **Actions** do GitHub e promova os builds validados de *Teste Interno / TestFlight* para **Produção**.
