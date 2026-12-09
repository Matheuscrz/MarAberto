# ADR-033: Expiração automática de base móvel ociosa

- Status: **Aceito (2026-12-09)** — implementado sem migration nova
  (`active`, `deactivated_at` e `status_note` já existem desde a `V22`/`V23`).
- Emenda: ADR-028 (ciclo próprio da base móvel).
- Relacionadas: ADR-024 (estrutura em campo), ADR-025 (ciclo de vida anterior),
  ADR-026 (mapa de situação), ADR-027 (auditoria).
- Requisitos: RF11; RN17.

## Contexto

A ADR-028 desacoplou a base móvel do turno: encerrar o plantão não desativa a
estrutura, que continua no mapa, no seletor de destino e no cadastro entre
turnos. Isso resolveu o recadastro diário e preservou nome, fotos e histórico,
mas criou um efeito colateral: uma base cadastrada em campo e esquecida continua
aparecendo para o banhista como posto de guarda-vidas ativo, mesmo sem ninguém
usando há dias.

A operação pediu um fim de vida automático para a estrutura ociosa, sem apagar
nada e sem impedir que a coordenação a reative.

## Decisão

Uma base móvel **ativa** que não tem **nenhum plantão aberto** e cuja última
atividade relevante é mais antiga que o prazo configurado é desativada
automaticamente.

- **Prazo:** `maraberto.operations.mobile-bases.idle-timeout`, padrão `PT24H`
  (sobrescrevível por `OPERATIONS_MOBILE_BASE_IDLE_TIMEOUT`).
- **Contagem da idade:** o maior instante entre
  `mobile_bases.updated_at` e o `ended_at` do último plantão vinculado
  (`MAX(shift_sessions.ended_at)`). Reposicionar, reativar, editar ou usar a base
  reinicia o prazo; só o cadastro antigo não basta para expirá-la.
- **Sem plantão aberto:** a existência de qualquer `shift_sessions` com
  `mobile_base_id` e `ended_at IS NULL` bloqueia a expiração. Quem está em campo
  nunca perde a base debaixo dos pés.
- **Soft delete:** `active = FALSE`, `deactivated_at = COALESCE(deactivated_at,
  NOW())`, `status_note` com o motivo e `updated_at = NOW()`. Nada é apagado:
  plantões, ocorrências, fotos e histórico continuam apontando para a linha.
- **Auditoria:** um evento `STATION_DEACTIVATED` em nível de sistema, com
  `kind = MOBILE`, `count` e `reason = IDLE_TIMEOUT` — a trilha não fica anônima
  como se alguém tivesse clicado em "desativar".
- **Evento público:** cada base desativada publica `PostChanged` para o mapa
  público e o mapa de situação removerem o pin sem esperar o próximo polling.
- **Job:** `MobileBaseIdleExpiryJob`, repetido a cada
  `maraberto.operations.mobile-bases.sweep-interval` (padrão `PT30M`, primeiro
  atraso `PT5M`), tolerante a falha: um erro de banco não derruba o agendador.
- **Reativação:** continua sendo ação explícita da coordenação/TI ou de quem
  está em campo; reativar limpa `deactivated_at` e preserva a nota, como já
  acontece com postos e bases (ADR-024).

## Alternativas

| Alternativa | Por que não |
| :-- | :-- |
| **Desativar a base ao encerrar o turno** | Volta ao problema que a ADR-028 resolveu: apaga a identidade da estrutura e obriga recadastro diário |
| **Deletar a base ociosa** | Quebra plantões, ocorrências e fotos históricas; perde a prova do uso da estrutura |
| **Expirar pela idade do cadastro (`created_at`)** | Uma base usada ontem à noite seria removida de manhã por ter sido criada há uma semana |
| **Deixar a critério da coordenação, sem job** | Na prática ninguém revisa a lista de estruturas ativas; o mapa continua mentindo até alguém notar |

## Consequências

- **Positivas:** o mapa público e o seletor de destino só mostram estruturas
  vivas; o cadastro não acumula bases esquecidas; a expiração é auditável e
  reversível; ninguém perde uma base em uso.
- **Negativas:** existe mais um job de manutenção e um prazo para calibrar por
  instalação. Uma base que a equipe pretende reutilizar em mais de 24 h sem
  plantão precisa ser reativada (ou o prazo aumentado), o que é explícito e
  visível.
- **Testes:** sem plantão após o prazo (`expira`), com plantão aberto
  (`mantém`), último plantão recente (`mantém`), último plantão antigo
  (`expira`) e estrutura atualizada há pouco (`mantém`) — ver
  `MobileBaseIdleExpiryTests`.
