package com.maraberto.analytics.infra;

import com.maraberto.analytics.domain.AnalyticsReport;
import com.maraberto.analytics.domain.HeatmapLayer;
import com.maraberto.analytics.domain.ReportStatus;
import com.maraberto.analytics.domain.TimeGranularity;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fila e histórico dos relatórios PDF da coordenação.
 *
 * <p>O claim usa {@code FOR UPDATE SKIP LOCKED} para que instâncias ou
 * varreduras concorrentes nunca peguem o mesmo pedido. O worker fica por conta
 * de {@code AnalyticsReportWorker}.
 */
@Repository
public class AnalyticsReportRepository {

    private static final String COLUMNS = """
            id, requested_by, status, period_from, period_to, timezone,
            beach_id, sector_id, scope_label, unrestricted, granularity,
            heatmap_layer, heatmap_nature, heatmap_cell_meters,
            storage_bucket, storage_key, content_type, size_bytes, filename,
            attempts, error_message, created_at, started_at, completed_at, expires_at
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public AnalyticsReportRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public AnalyticsReport insert(AnalyticsReport report) {
        jdbc.update("""
                INSERT INTO analytics_reports (
                    id, requested_by, status, period_from, period_to, timezone,
                    beach_id, sector_id, scope_label, unrestricted, granularity,
                    heatmap_layer, heatmap_nature, heatmap_cell_meters,
                    storage_bucket, storage_key, content_type, size_bytes, filename,
                    attempts, error_message, created_at, started_at, completed_at, expires_at
                ) VALUES (
                    :id, :requestedBy, :status, :periodFrom, :periodTo, :timezone,
                    :beachId, :sectorId, :scopeLabel, :unrestricted, :granularity,
                    :heatmapLayer, :heatmapNature, :heatmapCellMeters,
                    :storageBucket, :storageKey, :contentType, :sizeBytes, :filename,
                    :attempts, :errorMessage, :createdAt, :startedAt, :completedAt, :expiresAt
                )
                """, params(report));
        return report;
    }

    public Optional<AnalyticsReport> findById(UUID id) {
        List<AnalyticsReport> rows = jdbc.query(
                "SELECT " + COLUMNS + " FROM analytics_reports WHERE id = :id",
                new MapSqlParameterSource("id", id),
                AnalyticsReportRepository::map);
        return rows.stream().findFirst();
    }

    public List<AnalyticsReport> listForUser(UUID requesterId, boolean admin, int limit) {
        String sql = "SELECT " + COLUMNS + " FROM analytics_reports "
                + " WHERE (:admin = TRUE OR requested_by = :requesterId) "
                + " ORDER BY created_at DESC, id DESC LIMIT :limit";
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("admin", admin)
                .addValue("requesterId", requesterId)
                .addValue("limit", Math.max(1, limit));
        return jdbc.query(sql, params, AnalyticsReportRepository::map);
    }

    public int countActiveByRequester(UUID requesterId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM analytics_reports "
                        + "WHERE requested_by = :requesterId AND status IN ('PENDING', 'PROCESSING')",
                new MapSqlParameterSource("requesterId", requesterId),
                Integer.class);
        return count == null ? 0 : count;
    }

    public int countActiveGlobal() {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM analytics_reports WHERE status IN ('PENDING', 'PROCESSING')",
                Map.of(),
                Integer.class);
        return count == null ? 0 : count;
    }

    /**
     * Reivindica o pedido pendente mais antigo. A linha fica em PROCESSING e o
     * contador de tentativas sobe antes de qualquer consulta pesada.
     */
    @Transactional
    public Optional<AnalyticsReport> claimNextPending() {
        List<AnalyticsReport> rows = jdbc.query("""
                WITH next AS (
                    SELECT id
                      FROM analytics_reports
                     WHERE status = 'PENDING'
                     ORDER BY created_at ASC, id ASC
                     LIMIT 1
                     FOR UPDATE SKIP LOCKED
                )
                UPDATE analytics_reports r
                   SET status = 'PROCESSING',
                       started_at = NOW(),
                       attempts = r.attempts + 1,
                       error_message = NULL
                  FROM next
                 WHERE r.id = next.id
                RETURNING r.id, r.requested_by, r.status, r.period_from, r.period_to, r.timezone,
                          r.beach_id, r.sector_id, r.scope_label, r.unrestricted, r.granularity,
                          r.heatmap_layer, r.heatmap_nature, r.heatmap_cell_meters,
                          r.storage_bucket, r.storage_key, r.content_type, r.size_bytes, r.filename,
                          r.attempts, r.error_message, r.created_at, r.started_at, r.completed_at,
                          r.expires_at
                """, Map.of(), AnalyticsReportRepository::map);
        return rows.stream().findFirst();
    }

    @Transactional
    public void markReady(UUID id, long sizeBytes) {
        jdbc.update("""
                UPDATE analytics_reports
                   SET status = 'READY',
                       size_bytes = :sizeBytes,
                       completed_at = NOW(),
                       error_message = NULL
                 WHERE id = :id
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("sizeBytes", sizeBytes));
    }

    /**
     * Registra falha de tentativa. Enquanto houver tentativas restantes o
     * relatório volta para PENDING; na última, vira FAILED terminal.
     *
     * @return {@code true} quando o relatório foi marcado como FAILED
     */
    @Transactional
    public boolean recordAttemptFailure(UUID id, String errorMessage, int maxAttempts) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("errorMessage", truncate(errorMessage))
                .addValue("maxAttempts", Math.max(1, maxAttempts));
        Integer updated = jdbc.queryForObject("""
                WITH updated AS (
                    UPDATE analytics_reports
                       SET status = CASE WHEN attempts >= :maxAttempts THEN 'FAILED' ELSE 'PENDING' END,
                           error_message = :errorMessage,
                           started_at = CASE WHEN attempts >= :maxAttempts THEN started_at ELSE NULL END,
                           completed_at = CASE WHEN attempts >= :maxAttempts THEN NOW() ELSE NULL END
                     WHERE id = :id
                    RETURNING status
                )
                SELECT COUNT(*) FROM updated WHERE status = 'FAILED'
                """, params, Integer.class);
        return updated != null && updated > 0;
    }

    /** Devolve à fila pedidos presos em PROCESSING por queda do processo. */
    @Transactional
    public int recoverStaleProcessing(Instant cutoff, int maxAttempts) {
        return jdbc.update("""
                UPDATE analytics_reports
                   SET status = CASE WHEN attempts >= :maxAttempts THEN 'FAILED' ELSE 'PENDING' END,
                       started_at = CASE WHEN attempts >= :maxAttempts THEN started_at ELSE NULL END,
                       completed_at = CASE WHEN attempts >= :maxAttempts THEN NOW() ELSE completed_at END,
                       error_message = COALESCE(error_message, 'Processamento interrompido; nova tentativa agendada')
                 WHERE status = 'PROCESSING'
                   AND started_at < :cutoff
                """, new MapSqlParameterSource()
                .addValue("cutoff", cutoff.atOffset(java.time.ZoneOffset.UTC))
                .addValue("maxAttempts", Math.max(1, maxAttempts)));
    }

    public List<AnalyticsReport> findExpiredReady(Instant now, int limit) {
        String sql = "SELECT " + COLUMNS
                + " FROM analytics_reports"
                + " WHERE status = 'READY' AND expires_at IS NOT NULL AND expires_at <= :now"
                + " ORDER BY expires_at ASC LIMIT :limit";
        return jdbc.query(sql, new MapSqlParameterSource()
                .addValue("now", now.atOffset(java.time.ZoneOffset.UTC))
                .addValue("limit", Math.max(1, limit)), AnalyticsReportRepository::map);
    }

    @Transactional
    public void markExpired(UUID id) {
        jdbc.update("""
                UPDATE analytics_reports
                   SET status = 'EXPIRED',
                       size_bytes = NULL,
                       completed_at = COALESCE(completed_at, NOW())
                 WHERE id = :id
                   AND status = 'READY'
                """, new MapSqlParameterSource("id", id));
    }

    @Transactional
    public int deleteTerminalBefore(Instant cutoff) {
        return jdbc.update("""
                DELETE FROM analytics_reports
                 WHERE status IN ('EXPIRED', 'FAILED')
                   AND COALESCE(completed_at, created_at) < :cutoff
                """, new MapSqlParameterSource("cutoff", cutoff.atOffset(java.time.ZoneOffset.UTC)));
    }

    private static MapSqlParameterSource params(AnalyticsReport r) {
        return new MapSqlParameterSource()
                .addValue("id", r.id())
                .addValue("requestedBy", r.requestedBy())
                .addValue("status", r.status().name())
                .addValue("periodFrom", r.periodFrom().atOffset(java.time.ZoneOffset.UTC))
                .addValue("periodTo", r.periodTo().atOffset(java.time.ZoneOffset.UTC))
                .addValue("timezone", r.timezone())
                .addValue("beachId", r.beachId())
                .addValue("sectorId", r.sectorId())
                .addValue("scopeLabel", r.scopeLabel())
                .addValue("unrestricted", r.unrestricted())
                .addValue("granularity", r.granularity().name())
                .addValue("heatmapLayer", r.heatmapLayer().name())
                .addValue("heatmapNature", r.heatmapNature())
                .addValue("heatmapCellMeters", r.heatmapCellMeters())
                .addValue("storageBucket", r.storageBucket())
                .addValue("storageKey", r.storageKey())
                .addValue("contentType", r.contentType())
                .addValue("sizeBytes", r.sizeBytes())
                .addValue("filename", r.filename())
                .addValue("attempts", r.attempts())
                .addValue("errorMessage", r.errorMessage())
                .addValue("createdAt", r.createdAt().atOffset(java.time.ZoneOffset.UTC))
                .addValue("startedAt", r.startedAt() == null ? null : r.startedAt().atOffset(java.time.ZoneOffset.UTC))
                .addValue("completedAt", r.completedAt() == null ? null : r.completedAt().atOffset(java.time.ZoneOffset.UTC))
                .addValue("expiresAt", r.expiresAt() == null ? null : r.expiresAt().atOffset(java.time.ZoneOffset.UTC));
    }

    private static AnalyticsReport map(ResultSet rs, int rowNum) throws SQLException {
        return new AnalyticsReport(
                rs.getObject("id", UUID.class),
                rs.getObject("requested_by", UUID.class),
                ReportStatus.valueOf(rs.getString("status")),
                instant(rs, "period_from"),
                instant(rs, "period_to"),
                rs.getString("timezone"),
                rs.getObject("beach_id", UUID.class),
                rs.getObject("sector_id", UUID.class),
                rs.getString("scope_label"),
                rs.getBoolean("unrestricted"),
                TimeGranularity.valueOf(rs.getString("granularity")),
                HeatmapLayer.valueOf(rs.getString("heatmap_layer")),
                rs.getString("heatmap_nature"),
                rs.getInt("heatmap_cell_meters"),
                rs.getString("storage_bucket"),
                rs.getString("storage_key"),
                rs.getString("content_type"),
                rs.getObject("size_bytes") == null ? null : rs.getLong("size_bytes"),
                rs.getString("filename"),
                rs.getInt("attempts"),
                rs.getString("error_message"),
                instant(rs, "created_at"),
                instant(rs, "started_at"),
                instant(rs, "completed_at"),
                instant(rs, "expires_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime odt = rs.getObject(column, OffsetDateTime.class);
        return odt == null ? null : odt.toInstant();
    }

    private static String truncate(String message) {
        if (message == null || message.isBlank()) {
            return "Falha ao gerar o relatório";
        }
        String singleLine = message.replaceAll("[\\r\\n\\t]+", " ").trim();
        return singleLine.length() <= 250 ? singleLine : singleLine.substring(0, 250);
    }
}
