package com.maraberto.analytics.application;

import com.maraberto.analytics.api.AnalyticsReportView;
import com.maraberto.analytics.api.CreateAnalyticsReportRequest;
import com.maraberto.analytics.domain.AnalyticsFilter;
import com.maraberto.analytics.domain.AnalyticsReport;
import com.maraberto.analytics.domain.AnalyticsReportNotReadyException;
import com.maraberto.analytics.domain.AnalyticsReportNotFoundException;
import com.maraberto.analytics.domain.AnalyticsReportRateLimitException;
import com.maraberto.analytics.domain.HeatmapLayer;
import com.maraberto.analytics.domain.InvalidAnalyticsQueryException;
import com.maraberto.analytics.domain.ReportStatus;
import com.maraberto.analytics.domain.TimeGranularity;
import com.maraberto.analytics.infra.AnalyticsQueryRepository;
import com.maraberto.analytics.infra.AnalyticsReportRepository;
import com.maraberto.audit.api.AuditActions;
import com.maraberto.audit.api.AuditEntityTypes;
import com.maraberto.audit.api.AuditEvent;
import com.maraberto.audit.api.AuditTrail;
import com.maraberto.media.api.ObjectStoragePort;
import com.maraberto.shared.ratelimit.LocalTokenBucketRateLimiter;
import com.maraberto.shared.ratelimit.RateLimitResult;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Casos de uso dos relatórios PDF assíncronos da coordenação (issue #131).
 *
 * <p>A requisição apenas valida filtros, enfileira o pedido e grava auditoria:
 * nenhuma consulta analítica pesada acontece no request HTTP. A geração fica no
 * {@link AnalyticsReportWorker}, fora da transação e com teto de tempo no banco.
 */
@Service
public class AnalyticsReportService {

    private static final Logger log = LoggerFactory.getLogger(AnalyticsReportService.class);
    private static final int LIST_LIMIT = 50;
    private static final int MAX_ACTIVE_REPORTS_PER_USER = 3;
    private static final int MAX_ACTIVE_REPORTS_GLOBAL = 30;
    private static final int REPORT_RATE_LIMIT_CAPACITY = 5;
    private static final Duration REPORT_RATE_LIMIT_WINDOW = Duration.ofMinutes(10);
    private static final String PDF_CONTENT_TYPE = "application/pdf";
    private static final DateTimeFormatter KEY_MONTH = DateTimeFormatter.ofPattern("yyyy/MM")
            .withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("yyyyMMdd")
            .withZone(ZoneOffset.UTC);

    private final AnalyticsReportRepository repository;
    private final AnalyticsQueryRepository queryRepository;
    private final AnalyticsService analyticsService;
    private final AnalyticsProperties properties;
    private final ObjectStoragePort storage;
    private final AuditTrail auditTrail;
    private final Clock clock;
    private final LocalTokenBucketRateLimiter requestRateLimiter = new LocalTokenBucketRateLimiter();

    public AnalyticsReportService(
            AnalyticsReportRepository repository,
            AnalyticsQueryRepository queryRepository,
            AnalyticsService analyticsService,
            AnalyticsProperties properties,
            ObjectStoragePort storage,
            AuditTrail auditTrail) {
        this.repository = repository;
        this.queryRepository = queryRepository;
        this.analyticsService = analyticsService;
        this.properties = properties;
        this.storage = storage;
        this.auditTrail = auditTrail;
        this.clock = Clock.systemUTC();
    }

    @Transactional
    public AnalyticsReportView request(
            CreateAnalyticsReportRequest request,
            UUID requesterId,
            boolean admin) {
        AnalyticsFilter filter = analyticsService.resolveFilter(
                request.from(),
                request.to(),
                request.beachId(),
                request.sectorId(),
                request.tz(),
                requesterId,
                admin);
        TimeGranularity granularity = analyticsService.effectiveGranularity(filter, request.granularity());
        HeatmapLayer layer = analyticsService.resolveLayer(request.heatmapLayer());
        String nature = analyticsService.normalizeNature(request.heatmapNature());
        int cellMeters = analyticsService.resolveCellMeters(request.cellMeters());
        String scopeLabel = resolveAuthorizedScopeLabel(filter);

        enforceReportQuotas(requesterId);

        Instant now = clock.instant();
        UUID id = UUID.randomUUID();
        String bucket = properties.getReportBucket();
        String key = normalizePrefix(properties.getReportPrefix())
                + "/" + KEY_MONTH.format(now) + "/" + id + ".pdf";
        String filename = "relatorio-operacional-" + FILE_DATE.format(now) + "-"
                + id.toString().substring(0, 8) + ".pdf";

        AnalyticsReport report = new AnalyticsReport(
                id,
                requesterId,
                ReportStatus.PENDING,
                filter.from(),
                filter.to(),
                filter.timezoneId(),
                filter.beachId(),
                filter.sectorId(),
                scopeLabel,
                filter.unrestricted(),
                granularity,
                layer,
                nature,
                cellMeters,
                bucket,
                key,
                PDF_CONTENT_TYPE,
                null,
                filename,
                0,
                null,
                now,
                null,
                null,
                now.plus(properties.getReportRetention()));

        repository.insert(report);
        auditTrail.record(AuditEvent.of(
                requesterId,
                AuditActions.ANALYTICS_REPORT_REQUESTED,
                AuditEntityTypes.ANALYTICS_REPORT,
                id,
                Map.of(
                        "from", filter.from().toString(),
                        "to", filter.to().toString(),
                        "scope", scopeLabel,
                        "granularity", granularity.name(),
                        "heatmapLayer", layer.name())));
        return AnalyticsReportView.from(report);
    }

    @Transactional(readOnly = true)
    public List<AnalyticsReportView> list(UUID requesterId, boolean admin) {
        return repository.listForUser(requesterId, admin, LIST_LIMIT).stream()
                .map(AnalyticsReportView::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public AnalyticsReportView get(UUID id, UUID requesterId, boolean admin) {
        return AnalyticsReportView.from(findVisible(id, requesterId, admin));
    }

    public ReportDownload download(UUID id, UUID requesterId, boolean admin) {
        AnalyticsReport report = findVisible(id, requesterId, admin);
        if (report.status() == ReportStatus.EXPIRED
                || (report.expiresAt() != null && !report.expiresAt().isAfter(clock.instant()))) {
            throw new AnalyticsReportNotReadyException(
                    "O relatório expirou e o arquivo foi removido do armazenamento.", true);
        }
        if (report.status() != ReportStatus.READY) {
            throw new AnalyticsReportNotReadyException(
                    "O relatório ainda não está pronto para download (status " + report.status() + ").",
                    false);
        }
        byte[] content = storage.get(report.storageBucket(), report.storageKey())
                .orElseThrow(() -> new AnalyticsReportNotFoundException(
                        "O arquivo do relatório não está mais disponível no armazenamento."));
        auditTrail.record(AuditEvent.of(
                requesterId,
                AuditActions.ANALYTICS_REPORT_DOWNLOADED,
                AuditEntityTypes.ANALYTICS_REPORT,
                report.id(),
                Map.of("scope", report.scopeLabel(), "sizeBytes", content.length)));
        return new ReportDownload(report.filename(), report.contentType(), content);
    }

    /** Remove PDFs vencidos do storage e expurga o histórico terminal antigo. */
    public CleanupResult cleanupExpired() {
        Instant now = clock.instant();
        List<AnalyticsReport> expired = repository.findExpiredReady(now, 100);
        int removedObjects = 0;
        for (AnalyticsReport report : expired) {
            try {
                storage.delete(report.storageBucket(), report.storageKey());
                removedObjects++;
            } catch (RuntimeException ex) {
                log.warn("Falha ao remover objeto de relatório expirado id={}: {}",
                        report.id(), ex.getMessage());
            }
            repository.markExpired(report.id());
            auditTrail.record(AuditEvent.system(
                    AuditActions.ANALYTICS_REPORT_EXPIRED,
                    AuditEntityTypes.ANALYTICS_REPORT,
                    report.id(),
                    Map.of("scope", report.scopeLabel())));
        }
        Instant terminalCutoff = now.minus(properties.getReportTerminalRetention());
        int purgedRows = repository.deleteTerminalBefore(terminalCutoff);
        if (!expired.isEmpty() || purgedRows > 0) {
            log.info("Limpeza de relatórios: expired={}, purgedRows={}", expired.size(), purgedRows);
        }
        return new CleanupResult(expired.size(), removedObjects, purgedRows);
    }

    private AnalyticsReport findVisible(UUID id, UUID requesterId, boolean admin) {
        AnalyticsReport report = repository.findById(id)
                .orElseThrow(() -> new AnalyticsReportNotFoundException("Relatório não encontrado."));
        if (!admin && !report.requestedBy().equals(requesterId)) {
            throw new AnalyticsReportNotFoundException("Relatório não encontrado.");
        }
        return report;
    }

    private void enforceReportQuotas(UUID requesterId) {
        if (repository.countActiveByRequester(requesterId) >= MAX_ACTIVE_REPORTS_PER_USER) {
            throw new AnalyticsReportRateLimitException(
                    "Você já atingiu o limite de relatórios em processamento. Aguarde a conclusão antes de solicitar outro.",
                    60);
        }
        if (repository.countActiveGlobal() >= MAX_ACTIVE_REPORTS_GLOBAL) {
            throw new AnalyticsReportRateLimitException(
                    "A fila de geração de relatórios está temporariamente cheia. Tente novamente em instantes.",
                    60);
        }
        RateLimitResult rate = requestRateLimiter.tryConsume(
                "analytics-report:" + requesterId,
                REPORT_RATE_LIMIT_CAPACITY,
                REPORT_RATE_LIMIT_WINDOW);
        if (!rate.allowed()) {
            throw new AnalyticsReportRateLimitException(
                    "Muitas solicitações de relatório em sequência. Aguarde antes de gerar um novo PDF.",
                    rate.retryAfterSeconds());
        }
    }

    private String resolveAuthorizedScopeLabel(AnalyticsFilter filter) {
        if (filter.beachId() != null) {
            String beach = queryRepository
                    .findAuthorizedBeachName(filter.beachId(), filter.requesterId(), filter.unrestricted())
                    .orElseThrow(() -> new InvalidAnalyticsQueryException(
                            "Área de banho não encontrada no escopo autorizado."));
            if (filter.sectorId() != null) {
                String sector = queryRepository
                        .findAuthorizedSectorName(
                                filter.sectorId(), filter.beachId(), filter.requesterId(), filter.unrestricted())
                        .orElseThrow(() -> new InvalidAnalyticsQueryException(
                                "Setor não encontrado no escopo autorizado."));
                return beach + " · " + sector;
            }
            return beach;
        }
        if (filter.sectorId() != null) {
            String sector = queryRepository
                    .findAuthorizedSectorName(
                            filter.sectorId(), null, filter.requesterId(), filter.unrestricted())
                    .orElseThrow(() -> new InvalidAnalyticsQueryException(
                            "Setor não encontrado no escopo autorizado."));
            return "Setor " + sector;
        }
        if (filter.unrestricted() || queryRepository.countBeachScopes(filter.requesterId()) == 0) {
            return "Todas as áreas de banho";
        }
        return "Áreas de banho autorizadas";
    }

    private static String normalizePrefix(String prefix) {
        String raw = prefix == null || prefix.isBlank() ? "analytics-reports" : prefix.trim();
        int start = 0;
        int end = raw.length();
        while (start < end && raw.charAt(start) == '/') {
            start++;
        }
        while (end > start && raw.charAt(end - 1) == '/') {
            end--;
        }
        return start < end ? raw.substring(start, end) : "analytics-reports";
    }

    public record ReportDownload(String filename, String contentType, byte[] content) {
    }

    public record CleanupResult(int expired, int removedObjects, int purgedRows) {
    }
}
