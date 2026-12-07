<link rel="stylesheet" href="manual-style.css">

<div class="manual-hero" align="center">
  <img src="img/logo-maraberto.png" alt="Logo MarAberto" width="200">
  <h1>Manual da Coordenação</h1>
  <p>Painel de situação, monitoramento de equipe, postos, zonas de risco, triagem, ocorrências e importação KML</p>
  <div class="manual-badges">
    <span class="badge">Versão 1.2.0</span>
    <span class="badge">Perfil COORDINATOR</span>
    <span class="badge">Painel Web Exclusivo (/gestao)</span>
  </div>
</div>

---

## 1. O que a Coordenação PODE e NÃO PODE fazer

| Funcionalidade | Pode fazer? | Observação |
| :--- | :---: | :--- |
| Acompanhar o **Mapa de Situação** em tempo real | **Sim** | Visualiza equipe em plantão, postos/bases, bandeiras, alertas não mapeados e ocorrências/SOS. |
| Monitorar a **Equipe em plantão** (`/gestao/equipe`) | **Sim** | Consulta última posição, estado do lease, sinalização e contadores do dia. |
| Ativar, desativar e auditar **Postos e Bases** (`/gestao/postos`) | **Sim** | Filtra por Ativos/Inativos/Todos, tipo e busca paginada. |
| **Triar áreas não mapeadas** (`/gestao/triagem`) | **Sim** | Avalia alertas lançados fora do polígono KML, abre ponto no Google Maps e aprova/descarta. |
| Consultar e complementar **todas as Ocorrências** (`/gestao/ocorrencias`) | **Sim** | Filtra por situação, protocolo CIOSP e período; complementa dados sem reabrir atendimento. |
| Gerenciar e **excluir Zonas de Risco** | **Sim** | Dentro do seu escopo territorial (ou todas, se sem restrição de praia). |
| Lançar bandeiras e **observações de ocupação** sem precisar abrir plantão | **Sim** | Pode atuar diretamente nas praias do seu escopo. |
| **Importar mapeamento QGIS/KML** (`/gestao/importar`) | **Sim** | Carrega áreas de banho e setores oficiais do estado. |
| Criar, desativar ou resetar **usuários** do sistema | **Não** | Exclusivo da **TI / Administração** (`/admin`). |
| Consultar a **trilha de auditoria (`audit_log`)** | **Não** | Exclusivo da **TI / Administração** (`/admin/auditoria`). |

---

## 2. Mapa de Situação (`/gestao`)

A tela inicial da Coordenação exibe um mapa operacional de tela cheia com camadas alternáveis:
- **Guarda-vidas em plantão** (atualizado a cada 15 s, posição única sem histórico);
- **Postos fixos e bases móveis** ativos;
- **Sinalizações vigentes** (bandeiras);
- **Áreas não mapeadas** (alertas aguardando triagem);
- **Ocorrências ativas / CIOSP pendente** e chamados SOS escalonados para a coordenação.

Todos os marcadores no mapa e itens na lista lateral são clicáveis, centralizando o mapa (`flyTo`) e abrindo a ficha correspondente.

<div class="figure-card" align="center">
  <img src="img/web-coordenacao-mapa-central.png" alt="Mapa de situação da coordenação" width="620">
  <p class="figure-caption"><em>Figura 1 — Mapa de Situação em camadas (/gestao).</em></p>
</div>

---

## 3. Monitoramento da Equipe (`/gestao/equipe`)

Exibe todos os guarda-vidas atualmente em plantão ativo (nome, matrícula, posto/base vinculada ou plantão livre, tempo de turno, status do lease de 15 min e contadores do dia). Assim que o guarda-vidas encerra o turno, ele sai automaticamente da lista e do mapa.

<div class="figure-card" align="center">
  <img src="img/web-coordenacao-equipe.png" alt="Equipe em plantão" width="620">
  <p class="figure-caption"><em>Figura 2 — Painel de acompanhamento da equipe em plantão (/gestao/equipe).</em></p>
</div>

---

## 4. Gestão de Postos, Bases e Zonas de Risco

- **Postos e Bases (`/gestao/postos`):** filtre estruturas por **Ativos**, **Inativos**, **Todos**, tipo e busca textual, ativando ou desativando com justificativa operacional.
- **Zonas de Risco:** além de criar, editar, confirmar e ocultar/ativar, a Coordenação possui permissão para **excluir** zonas de risco do seu escopo territorial.

<div class="figure-card" align="center">
  <img src="img/web-coordenacao-postos.png" alt="Gestão de postos e bases" width="620">
  <p class="figure-caption"><em>Figura 3 — Gestão de postos fixos e bases móveis (/gestao/postos).</em></p>
</div>

<div class="figure-card" align="center">
  <img src="img/web-coordenacao-zonas.png" alt="Gestão de zonas de risco na coordenação" width="620">
  <p class="figure-caption"><em>Figura 4 — Gestão de zonas de risco pela Coordenação (incluindo exclusão).</em></p>
</div>

---

## 5. Triagem de Áreas Não Mapeadas (`/gestao/triagem`)

Quando um guarda-vidas lança uma sinalização por GPS fora de qualquer polígono KML importado, o alerta entra nesta fila:
1. Visualize o ponto exato, a bandeira informada, observações e fotos enviadas.
2. Utilize o link direto para abrir a coordenada no **Google Maps** e confirmar a localidade.
3. Tome a decisão de triagem para manter o mapa público limpo e confiável.

<div class="figure-card" align="center">
  <img src="img/web-coordenacao-areas_n_mapeadas.png" alt="Triagem de áreas não mapeadas" width="620">
  <p class="figure-caption"><em>Figura 5 — Fila de triagem de sinalizações fora do mapeamento (/gestao/triagem).</em></p>
</div>

---

## 6. Ocorrências e Integração CIOSP (`/gestao/ocorrencias`)

1. Utilize os filtros de **situação**, **status CIOSP** e **período** para localizar atendimentos.
2. Abra qualquer ficha para consultar o relato do guarda-vidas e **complementar o protocolo do CIOSP** ou dados da vítima (edição auditada, sem reabrir a ocorrência encerrada).

<div class="figure-card" align="center">
  <img src="img/web-coordenacao-ocorrencias.png" alt="Gestão de ocorrências na coordenação" width="620">
  <p class="figure-caption"><em>Figura 6 — Listagem e filtros de ocorrências na Coordenação (/gestao/ocorrencias).</em></p>
</div>

---

## 7. Importação de Mapeamento QGIS/KML (`/gestao/importar`)

Permite importar ou atualizar o arquivo `.kml` oficial de áreas de banho (praias, rios, lagoas e barragens) e seus respectivos setores (`beach_sectors`), atualizando as geometrias no PostGIS e arquivando o original no storage para auditoria.

<div class="figure-card" align="center">
  <img src="img/web-coordenacao-mapa-import.png" alt="Importação de mapa KML" width="620">
  <p class="figure-caption"><em>Figura 7 — Tela de importação de mapeamento KML/QGIS (/gestao/importar).</em></p>
</div>
