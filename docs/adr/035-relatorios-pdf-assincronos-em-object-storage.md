# ADR-035: Relatórios PDF Assíncronos em Object Storage

- **Status:** Aceita
- **Data:** 2026-12-21
- **Contexto:** A coordenação precisa exportar um PDF completo com os indicadores analíticos (`/api/v1/management/analytics/**`) para acompanhamento e demonstrações. Essas consultas agregam SOS, ocorrências, plantões, bandeiras, mapa de calor e ocupação em janelas de até 366 dias. Executá-las de forma síncrona no request HTTP ou dentro do banco operacional poderia prender conexões, gerar timeout e competir com o salvamento de vidas. O projeto já possui `ObjectStoragePort` (Garage/S3 em produção, stub em testes), auditoria append-only e Spring Modulith com fronteiras estritas.

## Decisão

1. **Geração assíncrona via fila no PostgreSQL (`analytics_reports`, `V44`):**
   - `POST /api/v1/management/analytics/reports` valida os filtros com `AnalyticsService.resolveFilter` (mesma janela máxima, escopo, granularidade, camada, natureza e grade) e responde `202 Accepted` apenas enfileirando o pedido com parâmetros e rótulo do escopo congelados.
   - O `AnalyticsReportWorker` processa um pedido por vez (`report-batch-size` padrão 1), reivindica com `FOR UPDATE SKIP LOCKED` e usa `pg_try_advisory_lock` para impedir gerações simultâneas entre instâncias.
   - A captura dos dados acontece numa única transação somente leitura `REPEATABLE READ` com `SET LOCAL statement_timeout` e `lock_timeout`; o PDF é renderizado e enviado ao storage fora da transação. Uma falha incrementa `attempts` e devolve o pedido à fila até `report-max-attempts` (padrão 3), quando vira `FAILED`. Pedidos presos em `PROCESSING` além de `report-stale-processing` são recuperados.

2. **Biblioteca de PDF — OpenPDF 3.0.8 fixado:**
   - `com.github.librepdf:openpdf:3.0.8` (pacotes `org.openpdf.text.*`), dual LGPL-2.1/MPL-2.0, Java 21, sem dependências transitivas obrigatórias. Versão exata no `build.gradle` e no `gradle.lockfile` (regra do CVE gate); OSV consultado sem achados para a versão. OpenPDF 4.x exige Java 25 e 2.x usa o pacote legado `com.lowagie`.
   - `AnalyticsReportPdfRenderer` monta o documento em memória em pt-BR, com cabeçalho/rodapé, paginação e tabelas de todos os blocos analíticos. Tabelas longas (células do mapa de calor e séries) têm limites configuráveis (`report-pdf-max-heatmap-cells`, `report-pdf-max-series-points`) e informam o total omitido. O PDF nunca leva PII, nomes de operadores ou coordenadas individuais de cidadãos (ADR-012); o mapa de calor usa apenas centros de grade agregada.

3. **Armazenamento e download:**
   - O PDF vai para o bucket configurado (`maraberto.analytics.report-bucket`, padrão o mesmo `GARAGE_BUCKET`/`media-public` da mídia) sob o prefixo `analytics-reports/AAAA/MM/<reportId>.pdf`, evitando exigir um segundo bucket no Garage de nó único.
   - Não existe URL pública do bucket. `GET /api/v1/management/analytics/reports/{id}/download` exige `COORDINATOR`/`ADMIN`, aplica o escopo (coordenador vê apenas os próprios pedidos; `ADMIN` vê todos), responde `404`/`409`/`410` em RFC 9457 e registra `ANALYTICS_REPORT_DOWNLOADED`. Listagem, status e download usam `Cache-Control: no-store`.
   - Retenção padrão de 30 dias (`report-retention`, `P30D`). O job de limpeza remove o objeto do storage, marca `EXPIRED` com auditoria (`ANALYTICS_REPORT_EXPIRED`) e expurga histórico terminal após `report-terminal-retention` (padrão 7 dias).

4. **Views e materialized view para otimizar analytics e relatórios (`V44`):**
   - Views canônicas `analytics_sos_calls_v`, `analytics_occurrences_v`, `analytics_flag_intervals_v` e `analytics_shift_coverage_v` centralizam a resolução territorial e os derivados usados tanto pelas consultas de analytics quanto pelos relatórios.
   - Materialized view `analytics_hourly_mv` (SOS e ocorrências por hora UTC e praia, agregados aditivos) com índice único `(bucket_hour, beach_key)` e `REFRESH MATERIALIZED VIEW CONCURRENTLY` em job próprio com advisory lock. Alimenta o consolidado diário de relatórios sem filtro de setor, aceitando defasagem de minutos; nunca é usada no caminho crítico do SOS.

5. **Auditoria e propriedades:**
   - Novas ações: `ANALYTICS_REPORT_REQUESTED`, `ANALYTICS_REPORT_GENERATED`, `ANALYTICS_REPORT_FAILED`, `ANALYTICS_REPORT_DOWNLOADED`, `ANALYTICS_REPORT_EXPIRED`, com entidade `ANALYTICS_REPORT`.
   - Parâmetros em `maraberto.analytics.report-*` e `maraberto.analytics.mv-refresh-*` (`application.yml`); jobs desligáveis em testes com intervalos longos.

## Consequências

- O request de exportação responde imediatamente e o banco operacional é protegido por lote unitário, isolamento somente leitura, timeouts e teto de tamanho do PDF.
- O histórico e o arquivo expiram automaticamente, sem crescimento indefinido de linhas ou objetos.
- A API de analytics existente passa a compartilhar as views da `V44`, reduzindo SQL duplicado sem mudar os contratos de resposta.
- A MV introduz defasagem controlada apenas no bloco consolidado do PDF; os blocos principais continuam lidos ao vivo na fotografia `REPEATABLE READ`.
- O worker é single-flight por instância/banco (advisory lock + `SKIP LOCKED`), o que privilegia previsibilidade de memória em hosts pequenos; volume muito maior exigiria estudar paralelismo controlado.
