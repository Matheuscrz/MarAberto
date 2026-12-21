package com.maraberto.analytics.application;

import com.maraberto.analytics.api.AnalyticsViews.CoverageGapsView;
import com.maraberto.analytics.api.AnalyticsViews.DailyRollupPoint;
import com.maraberto.analytics.api.AnalyticsViews.FlagsHistoryView;
import com.maraberto.analytics.api.AnalyticsViews.HeatmapView;
import com.maraberto.analytics.api.AnalyticsViews.OccupancyCurveView;
import com.maraberto.analytics.api.AnalyticsViews.OccurrencesAnalyticsView;
import com.maraberto.analytics.api.AnalyticsViews.OverviewView;
import com.maraberto.analytics.api.AnalyticsViews.SosResponseView;
import com.maraberto.analytics.domain.AnalyticsFilter;
import com.maraberto.analytics.domain.AnalyticsReport;
import com.maraberto.analytics.domain.TimeGranularity;
import com.maraberto.analytics.infra.AnalyticsQueryRepository;
import com.maraberto.analytics.infra.AnalyticsReportRepository;
import com.maraberto.audit.api.AuditActions;
import com.maraberto.audit.api.AuditEntityTypes;
import com.maraberto.audit.api.AuditEvent;
import com.maraberto.audit.api.AuditTrail;
import com.maraberto.media.api.ObjectStoragePort;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Worker assíncrono dos relatórios PDF da coordenação (issue #131).
 *
 * <p>Proteções deliberadas para não competir com o caminho crítico do SOS:
 * <ul>
 *   <li>processa um relatório por vez, com lock consultivo global
 *       ({@code pg_try_advisory_lock}) para impedir gerações simultâneas em
 *       múltiplas instâncias;</li>
 *   <li>captura todos os blocos em transação somente leitura
 *       {@code REPEATABLE READ} com {@code statement_timeout} curto;</li>
 *   <li>renderiza o PDF e sobe para o object storage fora da transação.</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(
        prefix = "maraberto.analytics",
        name = "report-worker-enabled",
        havingValue = "true",
        matchIfMissing = true)
public class AnalyticsReportWorker {

    private static final Logger log = LoggerFactory.getLogger(AnalyticsReportWorker.class);
    private static final long WORKER_ADVISORY_LOCK = 0x41525054L; // "ARPT"

    private final AnalyticsReportRepository repository;
    private final AnalyticsQueryRepository queryRepository;
    private final AnalyticsService analyticsService;
    private final AnalyticsReportPdfRenderer renderer;
    private final AnalyticsProperties properties;
    private final ObjectStoragePort storage;
    private final AuditTrail auditTrail;
    private final JdbcTemplate jdbc;
    private final DataSource dataSource;
    private final TransactionTemplate snapshotTransaction;

    public AnalyticsReportWorker(
            AnalyticsReportRepository repository,
            AnalyticsQueryRepository queryRepository,
            AnalyticsService analyticsService,
            AnalyticsReportPdfRenderer renderer,
            AnalyticsProperties properties,
            ObjectStoragePort storage,
            AuditTrail auditTrail,
            JdbcTemplate jdbc,
            DataSource dataSource,
            PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.queryRepository = queryRepository;
        this.analyticsService = analyticsService;
        this.renderer = renderer;
        this.properties = properties;
        this.storage = storage;
        this.auditTrail = auditTrail;
        this.jdbc = jdbc;
        this.dataSource = dataSource;
        this.snapshotTransaction = new TransactionTemplate(transactionManager);
        this.snapshotTransaction.setReadOnly(true);
        this.snapshotTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.snapshotTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.snapshotTransaction.setTimeout(
                (int) Math.max(1, properties.getReportSnapshotTimeout().toSeconds()));
    }

    @Scheduled(
            fixedDelayString = "${maraberto.analytics.report-worker-delay:PT15S}",
            initialDelayString = "${maraberto.analytics.report-worker-initial-delay:PT10S}")
    public void scheduledTick() {
        tick();
    }

    /**
     * Executa uma varredura da fila: recupera pedidos presos, processa até o
     * lote configurado e registra falhas. Público para testes determinísticos.
     */
    public void tick() {
        if (!properties.isReportWorkerEnabled()) {
            return;
        }
        recoverStale();
        try (Connection connection = dataSource.getConnection()) {
            if (!tryAdvisoryLock(connection, WORKER_ADVISORY_LOCK)) {
                log.debug("Worker de relatórios já está gerando outro PDF em outra sessão");
                return;
            }
            try {
                int batch = Math.max(1, properties.getReportBatchSize());
                for (int i = 0; i < batch; i++) {
                    Optional<AnalyticsReport> next = repository.claimNextPending();
                    if (next.isEmpty()) {
                        break;
                    }
                    process(next.get());
                }
            } finally {
                unlockAdvisory(connection, WORKER_ADVISORY_LOCK);
            }
        } catch (SQLException ex) {
            log.warn("Falha ao obter conexão/lock do worker de relatórios: {}", ex.getMessage());
        }
    }

    private void recoverStale() {
        try {
            Instant cutoff = Instant.now().minus(properties.getReportStaleProcessing());
            int recovered = repository.recoverStaleProcessing(cutoff, properties.getReportMaxAttempts());
            if (recovered > 0) {
                log.warn("Relatórios presos em PROCESSING recuperados para a fila: {}", recovered);
            }
        } catch (RuntimeException ex) {
            log.debug("Não foi possível recuperar relatórios presos: {}", ex.getMessage());
        }
    }

    private void process(AnalyticsReport report) {
        try {
            AnalyticsReportSnapshot snapshot = collectSnapshot(report);
            byte[] pdf = renderer.render(report, snapshot);
            long maxBytes = properties.getReportMaxPdfBytes();
            if (pdf.length > maxBytes) {
                throw new IllegalStateException(
                        "PDF gerado excede o limite de " + maxBytes + " bytes");
            }
            storage.put(report.storageBucket(), report.storageKey(), report.contentType(), pdf);
            repository.markReady(report.id(), pdf.length);
            auditTrail.record(AuditEvent.system(
                    AuditActions.ANALYTICS_REPORT_GENERATED,
                    AuditEntityTypes.ANALYTICS_REPORT,
                    report.id(),
                    Map.of(
                            "requestedBy", report.requestedBy().toString(),
                            "scope", report.scopeLabel(),
                            "sizeBytes", pdf.length,
                            "attempts", report.attempts())));
            log.info("Relatório PDF id={} gerado com {} bytes (tentativa {})",
                    report.id(), pdf.length, report.attempts());
        } catch (RuntimeException ex) {
            handleFailure(report, ex);
        }
    }

    private void handleFailure(AnalyticsReport report, RuntimeException ex) {
        String message = safeFailureMessage(ex);
        boolean terminal = repository.recordAttemptFailure(
                report.id(), message, properties.getReportMaxAttempts());
        log.warn("Falha ao gerar relatório id={} tentativa={} terminal={}: {}",
                report.id(), report.attempts(), terminal, message);
        if (terminal) {
            auditTrail.record(AuditEvent.system(
                    AuditActions.ANALYTICS_REPORT_FAILED,
                    AuditEntityTypes.ANALYTICS_REPORT,
                    report.id(),
                    Map.of(
                            "requestedBy", report.requestedBy().toString(),
                            "scope", report.scopeLabel(),
                            "error", message,
                            "attempts", report.attempts())));
        }
    }

    private AnalyticsReportSnapshot collectSnapshot(AnalyticsReport report) {
        AnalyticsFilter filter = new AnalyticsFilter(
                report.periodFrom(),
                report.periodTo(),
                report.beachId(),
                report.sectorId(),
                ZoneId.of(report.timezone()),
                report.requestedBy(),
                report.unrestricted());
        TimeGranularity granularity = report.granularity();

        AnalyticsReportSnapshot snapshot = snapshotTransaction.execute(status -> {
            applyStatementTimeouts();
            OverviewView overview = analyticsService.overview(filter);
            SosResponseView sos = analyticsService.sosResponse(filter, granularity);
            OccurrencesAnalyticsView occurrences = analyticsService.occurrences(filter, granularity);
            CoverageGapsView coverage = analyticsService.coverageGaps(filter);
            HeatmapView heatmap = analyticsService.heatmap(
                    filter,
                    report.heatmapLayer(),
                    report.heatmapNature(),
                    report.heatmapCellMeters());
            FlagsHistoryView flags = analyticsService.flagsHistory(filter);
            OccupancyCurveView occupancy = analyticsService.occupancyCurve(filter, granularity);
            List<DailyRollupPoint> dailyRollup = report.sectorId() == null
                    ? queryRepository.queryDailyRollup(filter)
                    : List.of();
            return new AnalyticsReportSnapshot(
                    overview,
                    sos,
                    occurrences,
                    coverage,
                    heatmap,
                    flags,
                    occupancy,
                    dailyRollup,
                    Instant.now());
        });
        if (snapshot == null) {
            throw new IllegalStateException("Snapshot do relatório não foi capturado");
        }
        return snapshot;
    }

    private void applyStatementTimeouts() {
        long statementMs = Math.max(1000, properties.getReportStatementTimeout().toMillis());
        long lockMs = Math.min(statementMs, 5_000L);
        jdbc.execute("SET LOCAL statement_timeout = " + statementMs);
        jdbc.execute("SET LOCAL lock_timeout = " + lockMs);
    }

    private static String safeFailureMessage(RuntimeException ex) {
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(ex);
        String combined = (ex.getMessage() == null ? "" : ex.getMessage()) + " "
                + (cause == null || cause.getMessage() == null ? "" : cause.getMessage());
        if (ex instanceof QueryTimeoutException
                || combined.contains("statement timeout")
                || combined.contains("canceling statement due to statement timeout")) {
            return "Tempo limite da consulta excedido; tente novamente com um período menor";
        }
        if (combined.contains("canceling statement due to lock timeout")) {
            return "Tempo limite de espera por lock excedido; tente novamente em instantes";
        }
        if (combined.contains("PDF gerado excede o limite")) {
            return "PDF gerado excede o limite de tamanho configurado";
        }
        if (ex.getClass().getSimpleName().contains("Storage")
                || ex.getClass().getSimpleName().contains("S3")
                || combined.toLowerCase().contains("garage")
                || combined.toLowerCase().contains("s3")) {
            return "Falha ao armazenar o PDF no object storage";
        }
        return "Falha ao gerar o relatório (" + ex.getClass().getSimpleName() + ")";
    }

    private static boolean tryAdvisoryLock(Connection connection, long key) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT pg_try_advisory_lock(?)")) {
            ps.setLong(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getBoolean(1);
            }
        }
    }

    private static void unlockAdvisory(Connection connection, long key) {
        try (PreparedStatement ps = connection.prepareStatement("SELECT pg_advisory_unlock(?)")) {
            ps.setLong(1, key);
            ps.executeQuery().close();
        } catch (SQLException ex) {
            log.debug("Falha ao liberar advisory lock do worker de relatórios: {}", ex.getMessage());
        }
    }
}
