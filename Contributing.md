# Contribuindo com o MarAberto

Obrigado por querer ajudar! O MarAberto é um projeto aberto e comunitário, e toda contribuição é bem-vinda: código, documentação, dados geográficos, revisão, testes, tradução e feedback de quem trabalha com salvamento aquático.

Ao participar, você concorda em seguir o [Código de Conduta](CODE_OF_CONDUCT.md).

> ⚠️ **Contexto importante:** este sistema lida com **localização de pessoas** e com **pedidos de socorro**. Alguns trechos (SOS, bandeiramento, autenticação, privacidade) têm exigências mais rígidas de qualidade e de revisão. Elas estão descritas na seção [Áreas sensíveis](#-áreas-sensíveis).

---

## 📋 Sumário

- [Contribuindo com o MarAberto](#contribuindo-com-o-maraberto)
  - [📋 Sumário](#-sumário)
  - [🧭 Antes de começar](#-antes-de-começar)
  - [💡 Formas de contribuir](#-formas-de-contribuir)
    - [Reportando um bug](#reportando-um-bug)
    - [Sugerindo uma funcionalidade](#sugerindo-uma-funcionalidade)
  - [🛠️ Ambiente de desenvolvimento](#️-ambiente-de-desenvolvimento)
  - [🔀 Fluxo de trabalho](#-fluxo-de-trabalho)
  - [🧱 Padrões de código](#-padrões-de-código)
    - [Backend (Java / Spring Boot)](#backend-java--spring-boot)
    - [Frontend (PWA)](#frontend-pwa)
    - [Geral](#geral)
  - [🚨 Áreas sensíveis](#-áreas-sensíveis)
    - [SOS e despacho (`emergency`)](#sos-e-despacho-emergency)
    - [Privacidade e LGPD](#privacidade-e-lgpd)
    - [Autenticação e autorização](#autenticação-e-autorização)
    - [Auditoria](#auditoria)
    - [Dados geográficos e conteúdo](#dados-geográficos-e-conteúdo)
  - [✅ Checklist de Pull Request](#-checklist-de-pull-request)
  - [🔍 Revisão e merge](#-revisão-e-merge)
  - [📄 Licença das contribuições](#-licença-das-contribuições)
  - [🙋 Dúvidas?](#-dúvidas)

---

## 🧭 Antes de começar

1. Leia o [`README.md`](README.md) e os documentos em `docs/`:
   - [`docs/Requirements.md`](docs/Requirements.md): o que o sistema deve fazer e por quê.
   - [`docs/Architecture.md`](docs/Architecture.md): como o sistema é organizado e quais decisões já foram tomadas.
2. **Procure uma issue existente** antes de abrir outra.
3. Para mudanças grandes (novo módulo, nova dependência relevante, mudança de arquitetura), **abra uma issue para discutir antes** de escrever código. Isso evita retrabalho.
4. **Vulnerabilidades de segurança não vão em issue pública.** Veja o [`Security.md`](Security.md).

### Uso de inteligência artificial

Contribuições desenvolvidas com apoio de ferramentas de inteligência artificial
são bem-vindas. A pessoa que envia o PR continua responsável por revisar o código,
verificar a licença do conteúdo gerado, executar os testes e garantir que a
contribuição não contenha segredos, dados pessoais ou código incompatível com a
licença do projeto.

---

## 💡 Formas de contribuir

| Tipo | Exemplos |
| :--- | :--- |
| **Código** | Correção de bugs, novas funcionalidades, melhorias de desempenho, testes. |
| **Documentação** | Correções, exemplos, guias de implantação, tradução. |
| **Dados geográficos** | Polígonos de praias e zonas de risco, postos, estações de maré de outras regiões. |
| **Conteúdo educativo** | Sugestões de vídeos e textos de prevenção revisados por profissionais. |
| **Revisão e testes** | Revisar PRs, testar em dispositivos reais, relatar problemas de usabilidade na praia. |
| **Experiência de campo** | Feedback de guarda-vidas, bombeiros e especialistas sobre o fluxo operacional. |

### Reportando um bug

Abra uma issue com:

- O que você esperava e o que aconteceu.
- Passos para reproduzir.
- Ambiente (navegador/dispositivo, versão do Java, sistema operacional).
- Logs ou capturas de tela, **sem dados pessoais** (CPF, e-mail, localização exata de pessoas).

### Sugerindo uma funcionalidade

Descreva o **problema** que ela resolve (e para quem), antes da solução. Se possível, relacione com um requisito de `docs/Requirements.md`.

---

## 🛠️ Ambiente de desenvolvimento

**Pré-requisitos:** Java 21 LTS, Node.js 20+, Docker, Docker Compose e (para contribuições mobile) Flutter 3.x+.

```bash
# 1) Infraestrutura de apoio (PostGIS, Redis, armazenamento S3-compatível)
docker compose up -d

# 2) Backend
cd backend
./gradlew bootRun

# 3) Frontend (Web/PWA)
cd web
npm install
npm run dev

# 4) Mobile (Flutter)
cd mobile
flutter pub get
flutter run
```

Para testar tudo em containers, incluindo backend e frontend:

```bash
docker compose up -d --build
```

O frontend fica em `http://localhost:3000` e o backend em `http://localhost:8080`.

Rodar os testes e as verificações:

```bash
cd backend && ./gradlew clean check        # build + testes + modularidade
cd ../web && npm run lint && npm run build # lint + build PWA
cd ../mobile && flutter analyze && flutter test # análise estática + testes Flutter
```

> As credenciais do `docker-compose` são **apenas para desenvolvimento local**.

---

## 🔀 Fluxo de trabalho

1. Faça um **fork** do repositório e clone o seu fork.
2. Crie uma branch a partir da `main`:

   ```bash
   git checkout -b feature/nome-curto
   ```

   Prefixos sugeridos: `feature/`, `fix/`, `docs/`, `refactor/`, `test/`, `chore/`.
3. Faça commits pequenos e focados, seguindo [**Conventional Commits**](https://www.conventionalcommits.org/pt-br/):

   ```
   feat(emergency): reconhecer SOS com compare-and-set
   fix(beaches): validar polígono antes de salvar
   docs: atualizar guia de execução
   ```

4. Mantenha sua branch atualizada com a `main` (`rebase` ou `merge`, o que preferir).
5. Rode `./gradlew clean check` (e o lint do frontend) antes de enviar.
6. Abra um **Pull Request** explicando **o que** mudou e **por quê**, vinculando a issue (`Closes #123`).

Prefira PRs pequenos. Um PR que faz uma coisa bem feita é revisado mais rápido do que um PR gigante.

---

## 🧱 Padrões de código

### Backend (Java / Spring Boot)

- Respeite as **fronteiras dos módulos/contextos** (`identity`, `region`, `beaches`, `operations`, `emergency`, `safety`, `tides`, `content`, `occupancy`, `media`, `realtime`, `audit`, `analytics`, `shared`). Um módulo não deve acessar o interior de outro; use a API pública do módulo ou eventos de domínio. O teste `ApplicationModules.verify()` falha o build em caso de violação.
- Regras de negócio ficam no **domínio**, não em controllers. Controllers apenas traduzem HTTP para casos de uso.
- **Migrações de banco** (Flyway) são imutáveis depois de integradas: para corrigir, crie uma nova migração.
- **Virtual Threads e concorrência:** nunca use `synchronized` envolvendo chamadas de I/O (JDBC, HTTP, S3, disco) — prefira `ReentrantLock`. Configure timeouts explícitos em todo cliente HTTP/externo.
- **Idempotência em escritas:** novos endpoints `POST` sujeitos a *retry* em rede móvel devem usar `client_request_id` (`UNIQUE`) ou integrar o filtro nativo `Idempotency-Key` (`com.maraberto.shared.idempotency.IdempotencyFilter`, tabela `idempotency_keys` na `V35`).
- **Caches e Views:** prefira caches LRU limitados (sem `cache.clear()` total que causa *cache stampede*), colunas pré-calculadas via trigger para métricas geométricas estáticas (`area_sqm`) e `pg_try_advisory_lock` em refreshes de `MATERIALIZED VIEW`.
- Consultas geoespaciais: use `geography` para distâncias em metros e `geometry` para polígonos; cuide dos índices GiST e valide a geometria. No SOS, siga a §7.12 da Arquitetura: coluna geográfica **gerada** + GiST, `ST_DWithin`/KNN para escolher postos, `ST_Contains` para geofence (que sinaliza, mas **não** bloqueia o chamado) e `EXPLAIN (ANALYZE, BUFFERS)` no PR que cria o índice.
- **Quem notificar não é assunto do broker.** A seleção de destinatários do SOS é uma consulta espacial no banco (§7.5/§7.13), gravada em `emergency_dispatches` na transação do chamado; STOMP, Web Push e RabbitMQ só entregam o que já foi decidido. Não proponha routing key por geohash, célula ou posto, nem filtro geográfico no consumidor.
- Escreva **testes** junto com o código: unitários para regras de negócio e de integração (preferencialmente com Testcontainers) para banco, cache e armazenamento.
- Trate erros de forma explícita e use mensagens que não vazem detalhes internos.

### Frontend (PWA)

- O app fica em `web/` (Vite + React + TypeScript + Tailwind). Rode `npm run lint` e `npm run build` antes de abrir o PR.
- Priorize **desempenho em rede ruim** (3G/4G) e legibilidade sob sol forte: alto contraste, alvos de toque grandes.
- Vídeos do YouTube usam carregamento sob demanda (*facade*) em `youtube-nocookie.com`; não carregue iframes antes do clique.
- Acessibilidade conta: rótulos, contraste, foco visível e navegação por teclado.
- **Nunca** use `dangerouslySetInnerHTML` com dado não confiável. Texto vindo do servidor passa por `sanitizeText`/`sanitizeHtml`.
- Estado global (Zustand) guarda apenas preferências não sensíveis; nunca persista coordenadas, `clientRequestId`, CPF, e-mail ou telefone.
- O service worker **não** pode cachear `/api/**`, requisições não-GET ou respostas com `Range`.
- O SOS não pode prometer envio offline: a confirmação só aparece após a resposta do servidor e “Ligar 193” fica sempre visível.

### Mobile (Flutter)

- O app fica em `mobile/` e atende o público banhista e o guarda-vidas (`LIFEGUARD`). Rode `flutter analyze` e `flutter test` antes de abrir o PR (zero warnings/erros).
- Prefira recursos nativos da linguagem/framework (`dart:io`, `dart:convert`, widgets nativos) antes de adicionar novas dependências no `pubspec.yaml`.
- **Segurança:** nunca grave tokens, PII ou coordenadas em `SharedPreferences` em texto claro nem em `print`/`debugPrint`. Toda sessão persistida passa pelo canal cifrado (`SecureSessionStore` / Android KeyStore). Nunca versione `google-services.json`, `key.properties` ou arquivos `.jks`/`.keystore`.
- **Ciclo de vida e performance:** sempre descarte `StreamSubscription`, `Timer`, `TextEditingController` e `MapController` no `dispose()`, valide `mounted` após `await` antes de chamar `setState`, e informe `cacheWidth`/`cacheHeight` + `errorBuilder` em imagens remotas (`Image.network`).
- **Testes:** novos fluxos de autenticação, modelos, APIs ou widgets críticos devem acompanhar testes em `mobile/test/`.

### Sanitização e criptografia (backend)

- Todo DTO de request com texto usa `@Sanitized` com a política correta (`PLAIN_TEXT`, `RICH_TEXT`, `IDENTIFIER`, `EMAIL`, `PHONE`, `CPF`, `URL`, `YOUTUBE_ID`).
- Todo campo String sensível novo usa `EncryptedStringConverter` ou `SensitiveDataProtector`; não implemente criptografia caseira.
- Busca de igualdade em campo cifrado usa índice cego; nunca SHA-256 simples em CPF/e-mail.
- Não grave PII em claro em outbox, fila, cache, log ou métrica. Detalhes em [`docs/adr/012`](docs/adr/012-protecao-de-dados-sensiveis-e-sanitizacao.md).

### Geral

- Nomes de código em inglês e comentários/documentação em português ou inglês, de forma consistente dentro do arquivo.
- Sem código comentado, `TODO` sem issue vinculada ou *logs* de depuração esquecidos.
- Formate o código conforme as ferramentas do projeto (linter/formatter configurados).

---

## 🚨 Áreas sensíveis

Mudanças nas áreas abaixo têm exigências adicionais e podem receber revisão mais rigorosa.

### SOS e despacho (`emergency`)

- Mantenha a **idempotência** (um mesmo pedido não pode gerar dois SOS).
- Preserve a **persistência antes da notificação** (nunca avisar sem ter gravado).
- Operações concorrentes (ex.: dois postos assumindo o mesmo SOS) precisam de **teste de concorrência**.
- Falhas de infraestrutura (ex.: Redis fora) **não podem impedir** a criação de um SOS.
- A escolha de **quem** é notificado é do banco, não do transporte: os destinatários entram em `emergency_dispatches` na mesma transação do chamado e a entrega é idempotente por `dispatchId`. Falha da consulta espacial cai em KNN/coordenação e **nunca** descarta o chamado (RN03/RN19, §7.13).
- O destinatário precisa de **teste de concorrência e de fallback**: dois postos assumindo (um vence), ninguém no raio (KNN), nenhum plantão aberto (coordenação) e broker fora (evento continua `PENDING`).
- Canal de notificação novo só entra se o perfil mínimo continuar entregando sem ele: RabbitMQ é perfil opcional (ADR-004).
- A interface **nunca** deve indicar que o socorro está a caminho sem confirmação real.

### Privacidade e LGPD

- **Nunca** registre em log CPF, senha, token, e-mail completo ou coordenadas de pessoas.
- **Não** crie mecanismos que permitam reconstruir o deslocamento de uma pessoa (a estimativa de ocupação é anônima e agregada por desenho).
- Colete o mínimo de dados necessário e documente qualquer novo dado pessoal na descrição do PR.

### Autenticação e autorização

- Não implemente criptografia ou protocolos por conta própria: use as bibliotecas e primitivas padrão do projeto.
- Toda nova rota precisa de **regra de autorização explícita** e de teste cobrindo os perfis que **não** devem ter acesso.
- Alterações nessa área exigem revisão de pelo menos um mantenedor.

### Auditoria

- Atos de sinalização, fechamento de área crítica e atendimento a chamados devem ser auditados. Não remova nem enfraqueça registros de auditoria.

### Dados geográficos e conteúdo

- Ao contribuir com polígonos, postos ou estações de maré, **informe a fonte e a licença** dos dados. Não envie dados cuja redistribuição não seja permitida (por exemplo, tábuas ou bases com termos restritivos).
- Conteúdo educativo (vídeos, textos) deve ser tecnicamente correto e, de preferência, revisado por profissional de salvamento.
- **Não publique** imagens de vítimas, ocorrências reais ou pessoas identificáveis.

---

## ✅ Checklist de Pull Request

Antes de pedir revisão, confirme:

- [ ] O PR faz **uma coisa** e a descrição explica o **porquê**.
- [ ] Há issue vinculada (ou justificativa para não haver).
- [ ] Testes novos ou atualizados; `./gradlew clean check` passa.
- [ ] Nenhum segredo, credencial real ou dado pessoal no código, nos testes ou nos logs.
- [ ] Campos de texto novos em DTOs de request usam `@Sanitized`; campos sensíveis novos usam `EncryptedStringConverter`/`SensitiveDataProtector`.
- [ ] Frontend: `npm run lint` e `npm run build` passam; nenhum dado sensível no armazenamento local.
- [ ] Migrações de banco novas (não alterei migrações antigas).
- [ ] Documentação atualizada (README, `docs/`) quando o comportamento mudou.
- [ ] Novas dependências: **licença compatível com a MIT**, mantida ativamente, versão fixada e justificativa na descrição.
- [ ] Se toca em área sensível, expliquei o impacto (SOS, privacidade, autenticação, auditoria).
- [ ] Interface: testei em tela pequena e com rede lenta, quando aplicável.

---

## 🔍 Revisão e merge

- Um mantenedor revisará o PR assim que possível. O projeto é mantido por voluntários: pode levar alguns dias.
- Podemos pedir ajustes. Isso faz parte do processo e não é uma crítica pessoal.
- O merge exige **CI verde** e pelo menos **uma aprovação** (duas para áreas sensíveis, quando houver mais de um mantenedor).
- Preferimos **squash merge** com uma mensagem em Conventional Commits.
- PRs sem atividade por muito tempo podem ser fechados, e você pode reabri-los quando quiser.

---

## 📄 Licença das contribuições

Ao enviar uma contribuição, você concorda que ela será licenciada sob a [Licença MIT](LICENSE), a mesma do projeto, e declara que tem o direito de contribuí-la.

---

## 🙋 Dúvidas?

Abra uma issue com a etiqueta `pergunta` ou inicie uma discussão no repositório. Se for sua primeira contribuição, procure issues com a etiqueta `good first issue`. Será um prazer ajudar.