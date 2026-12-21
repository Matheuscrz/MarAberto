package com.maraberto.analytics.infra;

import com.maraberto.analytics.api.AnalyticsViews.BeachFlagSummary;
import com.maraberto.analytics.api.AnalyticsViews.BeachOccurrenceCount;
import com.maraberto.analytics.api.AnalyticsViews.CategoryCount;
import com.maraberto.analytics.api.AnalyticsViews.CoverageGapItem;
import com.maraberto.analytics.api.AnalyticsViews.DailyRollupPoint;
import com.maraberto.analytics.api.AnalyticsViews.FlagColorDuration;
import com.maraberto.analytics.api.AnalyticsViews.FlagDailyPoint;
import com.maraberto.analytics.api.AnalyticsViews.FlagHotspot;
import com.maraberto.analytics.api.AnalyticsViews.HeatmapCell;
import com.maraberto.analytics.api.AnalyticsViews.OccupancyHourProfile;
import com.maraberto.analytics.api.AnalyticsViews.OccupancySeriesPoint;
import com.maraberto.analytics.api.AnalyticsViews.OccupancyWeekdayProfile;
import com.maraberto.analytics.api.AnalyticsViews.OccurrenceSeriesPoint;
import com.maraberto.analytics.api.AnalyticsViews.SectorHotspot;
import com.maraberto.analytics.api.AnalyticsViews.SosResponseByBeach;
import com.maraberto.analytics.api.AnalyticsViews.SosResponsePoint;
import com.maraberto.analytics.api.AnalyticsViews.SosResponseSummary;
import com.maraberto.analytics.domain.AnalyticsFilter;
import com.maraberto.analytics.domain.HeatmapLayer;
import com.maraberto.analytics.domain.TimeGranularity;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Consultas agregadas somente leitura do módulo {@code analytics} em PostgreSQL/PostGIS.
 *
 * <p>Regras invariantes em todas as consultas:
 * <ul>
 *   <li>Chamados sintéticos da sonda de observabilidade ({@code synthetic = TRUE})
 *       são sempre excluídos.</li>
 *   <li>O escopo territorial ({@code user_beach_scopes}) é aplicado via CTE
 *       {@code allowed_beaches} para coordenadores restritos.</li>
 *   <li>Mapas de calor usam {@code ST_SnapToGrid} (grade agregada, RF16) e nunca
 *       expõem coordenadas individuais.</li>
 * </ul>
 */
@Repository
public class AnalyticsQueryRepository {

    /** 1 grau de latitude ≈ 111.320 m no elipsoide WGS84. */
    private static final double METERS_PER_DEGREE = 111_320.0;

    /**
     * CTE reutilizada em todas as consultas para aplicar o escopo de coordenação
     * e o filtro opcional de área de banho.
     */
    private static final String ALLOWED_BEACHES_CTE = """
            WITH allowed_beaches AS (
                SELECT b.id, b.name, b.municipality
                  FROM beaches b
                 WHERE b.active
                   AND (CAST(:beachId AS uuid) IS NULL OR b.id = CAST(:beachId AS uuid))
                   AND (
                       :unrestricted = TRUE
                       OR NOT EXISTS (
                           SELECT 1 FROM user_beach_scopes ubs WHERE ubs.user_id = :requesterId
                       )
                       OR b.id IN (
                           SELECT ubs.beach_id FROM user_beach_scopes ubs WHERE ubs.user_id = :requesterId
                       )
                   )
            )
            """;

    /**
     * CTE que resolve os chamados SOS reais (não sintéticos) no período e os
     * associa à área de banho via ocorrência ou contenção espacial PostGIS.
     */
    private static final String SCOPED_SOS_CTE = ALLOWED_BEACHES_CTE + """
            , scoped_sos AS (
                SELECT c.id,
                       c.created_at,
                       c.acknowledged_at,
                       c.resolved_at,
                       c.status,
                       c.escalation_step,
                       c.location,
                       c.beach_id,
                       c.sector_id,
                       c.ack_seconds,
                       c.resolution_seconds,
                       c.total_seconds,
                       c.unacked,
                       c.escalated
                  FROM analytics_sos_calls_v c
                 WHERE c.created_at >= :from
                   AND c.created_at < :to
                   AND (CAST(:sectorId AS uuid) IS NULL OR c.sector_id = CAST(:sectorId AS uuid))
                   AND (
                       c.beach_id IN (SELECT id FROM allowed_beaches)
                       OR (
                           c.beach_id IS NULL
                           AND CAST(:beachId AS uuid) IS NULL
                           AND (
                               :unrestricted = TRUE
                               OR NOT EXISTS (
                                   SELECT 1 FROM user_beach_scopes ubs WHERE ubs.user_id = :requesterId
                               )
                           )
                       )
                   )
            )
            """;

    private static final String SCOPED_OCCURRENCES_CTE = ALLOWED_BEACHES_CTE + """
            , scoped_occurrences AS (
                SELECT o.id,
                       o.occurred_at,
                       o.beach_id,
                       o.beach_sector_id,
                       o.nature,
                       o.status,
                       o.outcome_type,
                       o.origin,
                       o.ciosp_status,
                       o.location,
                       o.severe
                  FROM analytics_occurrences_v o
                 WHERE o.occurred_at >= :from
                   AND o.occurred_at < :to
                   AND (CAST(:sectorId AS uuid) IS NULL OR o.beach_sector_id = CAST(:sectorId AS uuid))
                   AND (
                       o.beach_id IN (SELECT id FROM allowed_beaches)
                       OR (
                           o.beach_id IS NULL
                           AND CAST(:beachId AS uuid) IS NULL
                           AND (
                               :unrestricted = TRUE
                               OR NOT EXISTS (
                                   SELECT 1 FROM user_beach_scopes ubs WHERE ubs.user_id = :requesterId
                               )
                           )
                       )
                   )
            )
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public AnalyticsQueryRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public SosResponseSummary querySosSummary(AnalyticsFilter filter) {
        String sql = SCOPED_SOS_CTE + """
                SELECT COUNT(*) AS total_calls,
                       COUNT(*) FILTER (WHERE acknowledged_at IS NOT NULL) AS acked_calls,
                       COUNT(*) FILTER (WHERE resolved_at IS NOT NULL) AS resolved_calls,
                       COUNT(*) FILTER (WHERE acknowledged_at IS NULL AND status <> 'CANCELLED') AS unacked_calls,
                       COUNT(*) FILTER (WHERE escalation_step > 0) AS escalated_calls,
                       AVG(EXTRACT(EPOCH FROM (acknowledged_at - created_at)))
                           FILTER (WHERE acknowledged_at IS NOT NULL) AS avg_ack_s,
                       percentile_cont(0.50) WITHIN GROUP (ORDER BY EXTRACT(EPOCH FROM (acknowledged_at - created_at)))
                           FILTER (WHERE acknowledged_at IS NOT NULL) AS p50_ack_s,
                       percentile_cont(0.90) WITHIN GROUP (ORDER BY EXTRACT(EPOCH FROM (acknowledged_at - created_at)))
                           FILTER (WHERE acknowledged_at IS NOT NULL) AS p90_ack_s,
                       percentile_cont(0.95) WITHIN GROUP (ORDER BY EXTRACT(EPOCH FROM (acknowledged_at - created_at)))
                           FILTER (WHERE acknowledged_at IS NOT NULL) AS p95_ack_s,
                       AVG(EXTRACT(EPOCH FROM (resolved_at - acknowledged_at)))
                           FILTER (WHERE resolved_at IS NOT NULL AND acknowledged_at IS NOT NULL) AS avg_res_s,
                       AVG(EXTRACT(EPOCH FROM (resolved_at - created_at)))
                           FILTER (WHERE resolved_at IS NOT NULL) AS avg_total_s
                  FROM scoped_sos
                """;
        return jdbc.queryForObject(sql, baseParams(filter), (rs, rowNum) -> {
            long total = rs.getLong("total_calls");
            long acked = rs.getLong("acked_calls");
            long resolved = rs.getLong("resolved_calls");
            long unacked = rs.getLong("unacked_calls");
            long escalated = rs.getLong("escalated_calls");
            return new SosResponseSummary(
                    total,
                    acked,
                    resolved,
                    unacked,
                    escalated,
                    percent(acked, total),
                    percent(escalated, total),
                    roundNullable(rs, "avg_ack_s"),
                    roundNullable(rs, "p50_ack_s"),
                    roundNullable(rs, "p90_ack_s"),
                    roundNullable(rs, "p95_ack_s"),
                    roundNullable(rs, "avg_res_s"),
                    roundNullable(rs, "avg_total_s"));
        });
    }

    public List<SosResponseByBeach> querySosByBeach(AnalyticsFilter filter) {
        String sql = SCOPED_SOS_CTE + """
                SELECT s.beach_id,
                       COALESCE(b.name, 'Área não mapeada') AS beach_name,
                       COUNT(*) AS total_calls,
                       COUNT(*) FILTER (WHERE s.acknowledged_at IS NOT NULL) AS acked_calls,
                       COUNT(*) FILTER (WHERE s.acknowledged_at IS NULL AND s.status <> 'CANCELLED') AS unacked_calls,
                       COUNT(*) FILTER (WHERE s.escalation_step > 0) AS escalated_calls,
                       AVG(EXTRACT(EPOCH FROM (s.acknowledged_at - s.created_at)))
                           FILTER (WHERE s.acknowledged_at IS NOT NULL) AS avg_ack_s,
                       percentile_cont(0.90) WITHIN GROUP (ORDER BY EXTRACT(EPOCH FROM (s.acknowledged_at - s.created_at)))
                           FILTER (WHERE s.acknowledged_at IS NOT NULL) AS p90_ack_s
                  FROM scoped_sos s
                  LEFT JOIN beaches b ON b.id = s.beach_id
                 GROUP BY s.beach_id, b.name
                 ORDER BY total_calls DESC, beach_name ASC
                """;
        return jdbc.query(sql, baseParams(filter), (rs, rowNum) -> new SosResponseByBeach(
                rs.getObject("beach_id", UUID.class),
                rs.getString("beach_name"),
                rs.getLong("total_calls"),
                rs.getLong("acked_calls"),
                rs.getLong("unacked_calls"),
                rs.getLong("escalated_calls"),
                roundNullable(rs, "avg_ack_s"),
                roundNullable(rs, "p90_ack_s")));
    }

    public List<SosResponsePoint> querySosSeries(AnalyticsFilter filter, TimeGranularity granularity) {
        String sql = SCOPED_SOS_CTE + """
                SELECT date_trunc(:granularity, created_at AT TIME ZONE :tz) AT TIME ZONE :tz AS bucket,
                       COUNT(*) AS total_calls,
                       COUNT(*) FILTER (WHERE acknowledged_at IS NOT NULL) AS acked_calls,
                       COUNT(*) FILTER (WHERE escalation_step > 0) AS escalated_calls,
                       AVG(EXTRACT(EPOCH FROM (acknowledged_at - created_at)))
                           FILTER (WHERE acknowledged_at IS NOT NULL) AS avg_ack_s,
                       percentile_cont(0.90) WITHIN GROUP (ORDER BY EXTRACT(EPOCH FROM (acknowledged_at - created_at)))
                           FILTER (WHERE acknowledged_at IS NOT NULL) AS p90_ack_s
                  FROM scoped_sos
                 GROUP BY bucket
                 ORDER BY bucket ASC
                """;
        MapSqlParameterSource params = baseParams(filter)
                .addValue("granularity", granularity.pgTruncUnit());
        return jdbc.query(sql, params, (rs, rowNum) -> new SosResponsePoint(
                instant(rs, "bucket"),
                rs.getLong("total_calls"),
                rs.getLong("acked_calls"),
                rs.getLong("escalated_calls"),
                roundNullable(rs, "avg_ack_s"),
                roundNullable(rs, "p90_ack_s")));
    }

    public OccurrenceTotals queryOccurrenceTotals(AnalyticsFilter filter) {
        String sql = SCOPED_OCCURRENCES_CTE + """
                SELECT COUNT(*) AS total,
                       COUNT(*) FILTER (WHERE nature IN ('DROWNING', 'RESCUE')) AS severe_count,
                       COUNT(*) FILTER (WHERE status IN ('OPEN', 'IN_PROGRESS')) AS open_count,
                       COUNT(*) FILTER (WHERE ciosp_status = 'PENDING') AS ciosp_pending_count
                  FROM scoped_occurrences
                """;
        return jdbc.queryForObject(sql, baseParams(filter), (rs, rowNum) -> new OccurrenceTotals(
                rs.getLong("total"),
                rs.getLong("severe_count"),
                rs.getLong("open_count"),
                rs.getLong("ciosp_pending_count")));
    }

    public List<CategoryCount> queryOccurrenceByCategory(AnalyticsFilter filter, String column, long total) {
        String expr = switch (column) {
            case "nature" -> "nature";
            case "outcome_type" -> "COALESCE(outcome_type, 'PENDING')";
            case "origin" -> "origin";
            default -> throw new IllegalArgumentException("Unsupported category column: " + column);
        };
        String sql = SCOPED_OCCURRENCES_CTE
                + " SELECT " + expr + " AS key, COUNT(*) AS cnt "
                + "   FROM scoped_occurrences "
                + "  GROUP BY 1 "
                + "  ORDER BY cnt DESC, key ASC";
        return jdbc.query(sql, baseParams(filter), (rs, rowNum) -> {
            long count = rs.getLong("cnt");
            return new CategoryCount(rs.getString("key"), count, percent(count, total));
        });
    }

    public List<BeachOccurrenceCount> queryOccurrencesByBeach(AnalyticsFilter filter) {
        String sql = SCOPED_OCCURRENCES_CTE + """
                SELECT o.beach_id,
                       COALESCE(b.name, 'Área não mapeada') AS beach_name,
                       o.beach_sector_id AS sector_id,
                       s.name AS sector_name,
                       COUNT(*) AS total,
                       COUNT(*) FILTER (WHERE o.nature IN ('DROWNING', 'RESCUE')) AS severe_count,
                       COUNT(*) FILTER (WHERE o.origin = 'SOS_CITIZEN') AS sos_origin_count,
                       COUNT(*) FILTER (WHERE o.ciosp_status = 'PENDING') AS ciosp_pending_count
                  FROM scoped_occurrences o
                  LEFT JOIN beaches b ON b.id = o.beach_id
                  LEFT JOIN beach_sectors s ON s.id = o.beach_sector_id
                 GROUP BY o.beach_id, b.name, o.beach_sector_id, s.name
                 ORDER BY total DESC, beach_name ASC, sector_name ASC NULLS FIRST
                """;
        return jdbc.query(sql, baseParams(filter), (rs, rowNum) -> new BeachOccurrenceCount(
                rs.getObject("beach_id", UUID.class),
                rs.getString("beach_name"),
                rs.getObject("sector_id", UUID.class),
                rs.getString("sector_name"),
                rs.getLong("total"),
                rs.getLong("severe_count"),
                rs.getLong("sos_origin_count"),
                rs.getLong("ciosp_pending_count")));
    }

    public List<OccurrenceSeriesPoint> queryOccurrenceSeries(
            AnalyticsFilter filter,
            TimeGranularity granularity) {
        String sql = SCOPED_OCCURRENCES_CTE + """
                SELECT date_trunc(:granularity, occurred_at AT TIME ZONE :tz) AT TIME ZONE :tz AS bucket,
                       COUNT(*) AS total,
                       COUNT(*) FILTER (WHERE nature IN ('DROWNING', 'RESCUE')) AS severe_count,
                       COUNT(*) FILTER (WHERE origin = 'SOS_CITIZEN') AS sos_origin_count
                  FROM scoped_occurrences
                 GROUP BY bucket
                 ORDER BY bucket ASC
                """;
        MapSqlParameterSource params = baseParams(filter)
                .addValue("granularity", granularity.pgTruncUnit());
        return jdbc.query(sql, params, (rs, rowNum) -> new OccurrenceSeriesPoint(
                instant(rs, "bucket"),
                rs.getLong("total"),
                rs.getLong("severe_count"),
                rs.getLong("sos_origin_count")));
    }

    /**
     * Cruza horas-homem de plantão, efetivo atual, ocorrências e gargalos de SOS
     * por praia para identificar onde há déficit de guarda-vidas.
     */
    public List<CoverageGapItem> queryCoverageGaps(AnalyticsFilter filter, long leaseTimeoutSeconds) {
        String sql = ALLOWED_BEACHES_CTE + """
                , shift_per_beach AS (
                    SELECT s.beach_id,
                           SUM(
                               GREATEST(
                                   0.0,
                                   EXTRACT(EPOCH FROM (
                                       LEAST(COALESCE(s.ended_at, NOW()), :to)
                                       - GREATEST(s.started_at, :from)
                                   )) / 3600.0
                               )
                           ) AS shift_hours,
                           COUNT(*) FILTER (
                               WHERE s.ended_at IS NULL
                                 AND s.last_seen_at >= NOW() - make_interval(secs => :leaseSeconds)
                           ) AS active_now
                      FROM analytics_shift_coverage_v s
                     WHERE s.beach_id IN (SELECT id FROM allowed_beaches)
                       AND s.started_at < :to
                       AND (s.ended_at IS NULL OR s.ended_at > :from)
                     GROUP BY s.beach_id
                ),
                occ_per_beach AS (
                    SELECT o.beach_id,
                           COUNT(*) AS occurrences_count,
                           COUNT(*) FILTER (WHERE o.nature IN ('DROWNING', 'RESCUE')) AS severe_count
                      FROM occurrences o
                     WHERE o.beach_id IN (SELECT id FROM allowed_beaches)
                       AND o.occurred_at >= :from
                       AND o.occurred_at < :to
                     GROUP BY o.beach_id
                ),
                sos_per_beach AS (
                    SELECT c.beach_id,
                           COUNT(*) AS sos_total,
                           COUNT(*) FILTER (WHERE c.escalated OR c.unacked) AS sos_gaps,
                           AVG(c.ack_seconds) AS avg_ack_s
                      FROM analytics_sos_calls_v c
                     WHERE c.created_at >= :from
                       AND c.created_at < :to
                       AND c.beach_id IN (SELECT id FROM allowed_beaches)
                     GROUP BY c.beach_id
                ),
                posts_per_beach AS (
                    SELECT p.beach_id, COUNT(*)::int AS active_posts
                      FROM lifeguard_posts p
                     WHERE p.active
                       AND p.beach_id IN (SELECT id FROM allowed_beaches)
                     GROUP BY p.beach_id
                ),
                risks_per_beach AS (
                    SELECT z.beach_id,
                           COUNT(*)::int AS active_risk_zones,
                           COUNT(*) FILTER (WHERE z.persistence = 'PERMANENT')::int AS permanent_risk_zones
                      FROM critical_zones z
                     WHERE z.active
                       AND z.beach_id IN (SELECT id FROM allowed_beaches)
                       AND z.valid_from < :to
                       AND (z.valid_until IS NULL OR z.valid_until > :from)
                     GROUP BY z.beach_id
                )
                SELECT ab.id AS beach_id,
                       ab.name AS beach_name,
                       ab.municipality,
                       COALESCE(pp.active_posts, 0) AS active_posts,
                       COALESCE(rp.active_risk_zones, 0) AS active_risk_zones,
                       COALESCE(rp.permanent_risk_zones, 0) AS permanent_risk_zones,
                       COALESCE(sp.active_now, 0) AS active_now,
                       COALESCE(sp.shift_hours, 0.0) AS shift_hours,
                       COALESCE(op.occurrences_count, 0) AS occurrences_count,
                       COALESCE(op.severe_count, 0) AS severe_count,
                       COALESCE(sos.sos_total, 0) AS sos_total,
                       COALESCE(sos.sos_gaps, 0) AS sos_gaps,
                       sos.avg_ack_s
                  FROM allowed_beaches ab
                  LEFT JOIN posts_per_beach pp ON pp.beach_id = ab.id
                  LEFT JOIN risks_per_beach rp ON rp.beach_id = ab.id
                  LEFT JOIN shift_per_beach sp ON sp.beach_id = ab.id
                  LEFT JOIN occ_per_beach op ON op.beach_id = ab.id
                  LEFT JOIN sos_per_beach sos ON sos.beach_id = ab.id
                """;
        double periodHours = Math.max(1.0,
                (filter.to().toEpochMilli() - filter.from().toEpochMilli()) / 3_600_000.0);
        MapSqlParameterSource params = baseParams(filter)
                .addValue("leaseSeconds", leaseTimeoutSeconds);

        List<CoverageGapItem> items = jdbc.query(sql, params, (rs, rowNum) -> {
            double shiftHours = round2(rs.getDouble("shift_hours"));
            int activeRisks = rs.getInt("active_risk_zones");
            int permanentRisks = rs.getInt("permanent_risk_zones");
            long occurrences = rs.getLong("occurrences_count");
            long severe = rs.getLong("severe_count");
            long sosTotal = rs.getLong("sos_total");
            long sosGaps = rs.getLong("sos_gaps");
            Double avgAck = roundNullable(rs, "avg_ack_s");
            double avgConcurrent = round2(shiftHours / periodHours);
            Double occPer100h = shiftHours > 0.0
                    ? round2((occurrences * 100.0) / shiftHours)
                    : null;
            double pressure = computePressureIndex(
                    occurrences, severe, sosGaps, shiftHours, avgAck, activeRisks, permanentRisks);
            String priority = classifyPriority(pressure, occurrences, sosGaps, shiftHours, permanentRisks);
            return new CoverageGapItem(
                    rs.getObject("beach_id", UUID.class),
                    rs.getString("beach_name"),
                    rs.getString("municipality"),
                    rs.getInt("active_posts"),
                    activeRisks,
                    permanentRisks,
                    rs.getLong("active_now"),
                    shiftHours,
                    avgConcurrent,
                    occurrences,
                    severe,
                    sosTotal,
                    sosGaps,
                    avgAck,
                    occPer100h,
                    pressure,
                    priority);
        });

        items.sort((a, b) -> {
            int cmp = Double.compare(b.pressureIndex(), a.pressureIndex());
            if (cmp != 0) {
                return cmp;
            }
            cmp = Long.compare(b.occurrencesCount(), a.occurrencesCount());
            return cmp != 0 ? cmp : a.beachName().compareToIgnoreCase(b.beachName());
        });
        return items;
    }

    /**
     * Grade espacial agregada (RF16): discretiza pontos em células de {@code cellMeters}
     * via {@code ST_SnapToGrid}, nunca expondo coordenadas individuais.
     */
    public List<HeatmapCell> queryHeatmap(
            AnalyticsFilter filter,
            HeatmapLayer layer,
            String nature,
            int cellMeters,
            int maxCells) {
        double cellDeg = cellMeters / METERS_PER_DEGREE;
        MapSqlParameterSource params = baseParams(filter)
                .addValue("cellDeg", cellDeg)
                .addValue("maxCells", maxCells);

        String sql = switch (layer) {
            case OCCURRENCES -> {
                params.addValue("nature", nature, Types.VARCHAR);
                yield SCOPED_OCCURRENCES_CTE + """
                        SELECT ST_Y(cell) AS lat,
                               ST_X(cell) AS lon,
                               COUNT(*) AS cnt,
                               NULL::double precision AS avg_response_s
                          FROM (
                              SELECT ST_SnapToGrid(CAST(location AS geometry), :cellDeg) AS cell
                                FROM scoped_occurrences
                               WHERE location IS NOT NULL
                                 AND (:nature IS NULL OR nature = :nature)
                          ) pts
                         GROUP BY cell
                         ORDER BY cnt DESC
                         LIMIT :maxCells
                        """;
            }
            case SOS_CALLS, SOS_GAPS -> {
                String gapClause = layer == HeatmapLayer.SOS_GAPS
                        ? " AND (escalation_step > 0 OR (acknowledged_at IS NULL AND status <> 'CANCELLED')) "
                        : "";
                yield SCOPED_SOS_CTE + """
                        SELECT ST_Y(cell) AS lat,
                               ST_X(cell) AS lon,
                               COUNT(*) AS cnt,
                               AVG(ack_s) AS avg_response_s
                          FROM (
                              SELECT ST_SnapToGrid(CAST(location AS geometry), :cellDeg) AS cell,
                                     CASE WHEN acknowledged_at IS NOT NULL
                                          THEN EXTRACT(EPOCH FROM (acknowledged_at - created_at))
                                          ELSE NULL
                                     END AS ack_s
                                FROM scoped_sos
                               WHERE location IS NOT NULL
                        """ + gapClause + """
                          ) pts
                         GROUP BY cell
                         ORDER BY cnt DESC
                         LIMIT :maxCells
                        """;
            }
            case UNMAPPED_SIGNALS -> """
                    SELECT ST_Y(cell) AS lat,
                           ST_X(cell) AS lon,
                           COUNT(*) AS cnt,
                           NULL::double precision AS avg_response_s
                      FROM (
                          SELECT ST_SnapToGrid(CAST(u.location AS geometry), :cellDeg) AS cell
                            FROM unmapped_signals u
                           WHERE u.created_at >= :from
                             AND u.created_at < :to
                             AND u.status <> 'DISCARDED'
                             AND (
                                 :unrestricted = TRUE
                                 OR NOT EXISTS (
                                     SELECT 1 FROM user_beach_scopes ubs WHERE ubs.user_id = :requesterId
                                 )
                                 OR u.beach_id IN (
                                     SELECT ubs.beach_id FROM user_beach_scopes ubs WHERE ubs.user_id = :requesterId
                                 )
                             )
                      ) pts
                     GROUP BY cell
                     ORDER BY cnt DESC
                     LIMIT :maxCells
                    """;
            case RISK_ZONES -> ALLOWED_BEACHES_CTE + """
                    SELECT ST_Y(cell) AS lat,
                           ST_X(cell) AS lon,
                           COUNT(*) AS cnt,
                           NULL::double precision AS avg_response_s
                      FROM (
                          SELECT ST_SnapToGrid(ST_PointOnSurface(z.geometry), :cellDeg) AS cell
                            FROM critical_zones z
                           WHERE z.active
                             AND z.beach_id IN (SELECT id FROM allowed_beaches)
                             AND z.valid_from < :to
                             AND (z.valid_until IS NULL OR z.valid_until > :from)
                      ) pts
                     GROUP BY cell
                     ORDER BY cnt DESC
                     LIMIT :maxCells
                    """;
        };

        List<RawCell> raw = jdbc.query(sql, params, (rs, rowNum) -> new RawCell(
                round5(rs.getDouble("lat")),
                round5(rs.getDouble("lon")),
                rs.getLong("cnt"),
                roundNullable(rs, "avg_response_s")));

        long maxCount = raw.stream().mapToLong(RawCell::count).max().orElse(1L);
        List<HeatmapCell> cells = new ArrayList<>(raw.size());
        for (RawCell c : raw) {
            double weight = round4((double) c.count() / (double) maxCount);
            cells.add(new HeatmapCell(c.lat(), c.lon(), c.count(), weight, c.avgResponseSeconds()));
        }
        return cells;
    }

    public List<FlagColorDuration> queryFlagsByColor(AnalyticsFilter filter) {
        String sql = ALLOWED_BEACHES_CTE + """
                , scoped_flags AS (
                    SELECT f.flag,
                           GREATEST(
                               0.0,
                               EXTRACT(EPOCH FROM (
                                   LEAST(f.ends_at, :to)
                                   - GREATEST(f.created_at, :from)
                               )) / 3600.0
                           ) AS hours
                      FROM analytics_flag_intervals_v f
                     WHERE f.beach_id IN (SELECT id FROM allowed_beaches)
                       AND (CAST(:sectorId AS uuid) IS NULL OR f.sector_id = CAST(:sectorId AS uuid))
                       AND f.created_at < :to
                       AND f.ends_at > :from
                )
                SELECT flag,
                       COUNT(*) AS updates_count,
                       SUM(hours) AS total_hours
                  FROM scoped_flags
                 WHERE hours > 0
                 GROUP BY flag
                 ORDER BY total_hours DESC, flag ASC
                """;
        List<RawFlagColor> rows = jdbc.query(sql, baseParams(filter), (rs, rowNum) -> new RawFlagColor(
                rs.getString("flag"),
                rs.getLong("updates_count"),
                rs.getDouble("total_hours")));
        double totalHours = rows.stream().mapToDouble(RawFlagColor::hours).sum();
        return rows.stream()
                .map(r -> new FlagColorDuration(
                        r.flag(),
                        r.updatesCount(),
                        round2(r.hours()),
                        totalHours > 0 ? round2((r.hours() * 100.0) / totalHours) : 0.0))
                .toList();
    }

    public List<BeachFlagSummary> queryFlagsByBeach(AnalyticsFilter filter) {
        String sql = ALLOWED_BEACHES_CTE + """
                , scoped_flags AS (
                    SELECT f.beach_id,
                           f.flag,
                           GREATEST(
                               0.0,
                               EXTRACT(EPOCH FROM (
                                   LEAST(f.ends_at, :to)
                                   - GREATEST(f.created_at, :from)
                               )) / 3600.0
                           ) AS hours
                      FROM analytics_flag_intervals_v f
                     WHERE f.beach_id IN (SELECT id FROM allowed_beaches)
                       AND (CAST(:sectorId AS uuid) IS NULL OR f.sector_id = CAST(:sectorId AS uuid))
                       AND f.created_at < :to
                       AND f.ends_at > :from
                )
                SELECT ab.id AS beach_id,
                       ab.name AS beach_name,
                       COUNT(sf.flag) AS updates_count,
                       COALESCE(SUM(sf.hours), 0.0) AS covered_hours,
                       COALESCE(SUM(sf.hours) FILTER (WHERE sf.flag = 'GREEN'), 0.0) AS green_hours,
                       COALESCE(SUM(sf.hours) FILTER (WHERE sf.flag = 'YELLOW'), 0.0) AS yellow_hours,
                       COALESCE(SUM(sf.hours) FILTER (WHERE sf.flag = 'RED'), 0.0) AS red_hours,
                       COALESCE(SUM(sf.hours) FILTER (WHERE sf.flag = 'PURPLE'), 0.0) AS purple_hours,
                       COALESCE(SUM(sf.hours) FILTER (WHERE sf.flag = 'BLACK'), 0.0) AS black_hours
                  FROM allowed_beaches ab
                  LEFT JOIN scoped_flags sf ON sf.beach_id = ab.id AND sf.hours > 0
                 GROUP BY ab.id, ab.name
                 ORDER BY updates_count DESC, ab.name ASC
                """;
        double periodHours = Math.max(1.0,
                (filter.to().toEpochMilli() - filter.from().toEpochMilli()) / 3_600_000.0);
        return jdbc.query(sql, baseParams(filter), (rs, rowNum) -> {
            double covered = rs.getDouble("covered_hours");
            double coveragePct = Math.min(100.0, round2((covered * 100.0) / periodHours));
            return new BeachFlagSummary(
                    rs.getObject("beach_id", UUID.class),
                    rs.getString("beach_name"),
                    rs.getLong("updates_count"),
                    round2(covered),
                    coveragePct,
                    round2(rs.getDouble("green_hours")),
                    round2(rs.getDouble("yellow_hours")),
                    round2(rs.getDouble("red_hours")),
                    round2(rs.getDouble("purple_hours")),
                    round2(rs.getDouble("black_hours")));
        });
    }

    public List<FlagDailyPoint> queryFlagsDailySeries(AnalyticsFilter filter) {
        String sql = ALLOWED_BEACHES_CTE + """
                , scoped_flags AS (
                    SELECT date_trunc('day', GREATEST(f.created_at, :from) AT TIME ZONE :tz) AT TIME ZONE :tz AS day_bucket,
                           f.flag,
                           GREATEST(
                               0.0,
                               EXTRACT(EPOCH FROM (
                                   LEAST(f.ends_at, :to)
                                   - GREATEST(f.created_at, :from)
                               )) / 3600.0
                           ) AS hours
                      FROM analytics_flag_intervals_v f
                     WHERE f.beach_id IN (SELECT id FROM allowed_beaches)
                       AND (CAST(:sectorId AS uuid) IS NULL OR f.sector_id = CAST(:sectorId AS uuid))
                       AND f.created_at < :to
                       AND f.ends_at > :from
                )
                SELECT day_bucket,
                       COALESCE(SUM(hours) FILTER (WHERE flag = 'GREEN'), 0.0) AS green_hours,
                       COALESCE(SUM(hours) FILTER (WHERE flag = 'YELLOW'), 0.0) AS yellow_hours,
                       COALESCE(SUM(hours) FILTER (WHERE flag = 'RED'), 0.0) AS red_hours,
                       COALESCE(SUM(hours) FILTER (WHERE flag = 'PURPLE'), 0.0) AS purple_hours,
                       COALESCE(SUM(hours) FILTER (WHERE flag = 'BLACK'), 0.0) AS black_hours
                  FROM scoped_flags
                 WHERE hours > 0
                 GROUP BY day_bucket
                 ORDER BY day_bucket ASC
                """;
        return jdbc.query(sql, baseParams(filter), (rs, rowNum) -> new FlagDailyPoint(
                instant(rs, "day_bucket"),
                round2(rs.getDouble("green_hours")),
                round2(rs.getDouble("yellow_hours")),
                round2(rs.getDouble("red_hours")),
                round2(rs.getDouble("purple_hours")),
                round2(rs.getDouble("black_hours"))));
    }

    public List<OccupancySeriesPoint> queryOccupancySeries(
            AnalyticsFilter filter,
            TimeGranularity granularity) {
        String sql = ALLOWED_BEACHES_CTE + """
                , scoped_occ AS (
                    SELECT r.bucket_hour,
                           r.sample_count,
                           CASE r.level
                               WHEN 'LOW' THEN 1.0
                               WHEN 'MODERATE' THEN 2.0
                               WHEN 'HIGH' THEN 3.0
                               WHEN 'EXTREME' THEN 4.0
                               ELSE NULL
                           END AS score
                      FROM occupancy_hourly_rollups r
                     WHERE r.beach_id IN (SELECT id FROM allowed_beaches)
                       AND (
                           (CAST(:sectorId AS uuid) IS NULL AND r.sector_id IS NULL)
                           OR r.sector_id = CAST(:sectorId AS uuid)
                       )
                       AND r.bucket_hour >= :from
                       AND r.bucket_hour < :to
                )
                SELECT date_trunc(:granularity, bucket_hour AT TIME ZONE :tz) AT TIME ZONE :tz AS bucket,
                       AVG(score) FILTER (WHERE score IS NOT NULL) AS avg_score,
                       COALESCE(SUM(sample_count), 0) AS total_samples,
                       COUNT(*) FILTER (WHERE score IS NOT NULL) AS buckets_with_data
                  FROM scoped_occ
                 GROUP BY bucket
                 ORDER BY bucket ASC
                """;
        MapSqlParameterSource params = baseParams(filter)
                .addValue("granularity", granularity.pgTruncUnit());
        return jdbc.query(sql, params, (rs, rowNum) -> {
            Double avg = roundNullable(rs, "avg_score");
            double score = avg == null ? 0.0 : avg;
            return new OccupancySeriesPoint(
                    instant(rs, "bucket"),
                    score,
                    scoreToLevel(avg),
                    rs.getLong("total_samples"),
                    rs.getLong("buckets_with_data"));
        });
    }

    public List<OccupancyHourProfile> queryOccupancyByHourOfDay(AnalyticsFilter filter) {
        String sql = ALLOWED_BEACHES_CTE + """
                SELECT EXTRACT(HOUR FROM r.bucket_hour AT TIME ZONE :tz)::int AS hour_of_day,
                       AVG(CASE r.level
                           WHEN 'LOW' THEN 1.0
                           WHEN 'MODERATE' THEN 2.0
                           WHEN 'HIGH' THEN 3.0
                           WHEN 'EXTREME' THEN 4.0
                           ELSE NULL
                       END) AS avg_score,
                       COUNT(*) FILTER (WHERE r.level <> 'INSUFFICIENT_DATA') AS observations
                  FROM occupancy_hourly_rollups r
                 WHERE r.beach_id IN (SELECT id FROM allowed_beaches)
                   AND (
                       (CAST(:sectorId AS uuid) IS NULL AND r.sector_id IS NULL)
                       OR r.sector_id = CAST(:sectorId AS uuid)
                   )
                   AND r.bucket_hour >= :from
                   AND r.bucket_hour < :to
                 GROUP BY hour_of_day
                 ORDER BY hour_of_day ASC
                """;
        return jdbc.query(sql, baseParams(filter), (rs, rowNum) -> {
            Double avg = roundNullable(rs, "avg_score");
            return new OccupancyHourProfile(
                    rs.getInt("hour_of_day"),
                    avg == null ? 0.0 : avg,
                    scoreToLevel(avg),
                    rs.getLong("observations"));
        });
    }

    public List<OccupancyWeekdayProfile> queryOccupancyByDayOfWeek(AnalyticsFilter filter) {
        String sql = ALLOWED_BEACHES_CTE + """
                SELECT EXTRACT(DOW FROM r.bucket_hour AT TIME ZONE :tz)::int AS dow,
                       AVG(CASE r.level
                           WHEN 'LOW' THEN 1.0
                           WHEN 'MODERATE' THEN 2.0
                           WHEN 'HIGH' THEN 3.0
                           WHEN 'EXTREME' THEN 4.0
                           ELSE NULL
                       END) AS avg_score,
                       COUNT(*) FILTER (WHERE r.level <> 'INSUFFICIENT_DATA') AS observations
                  FROM occupancy_hourly_rollups r
                 WHERE r.beach_id IN (SELECT id FROM allowed_beaches)
                   AND (
                       (CAST(:sectorId AS uuid) IS NULL AND r.sector_id IS NULL)
                       OR r.sector_id = CAST(:sectorId AS uuid)
                   )
                   AND r.bucket_hour >= :from
                   AND r.bucket_hour < :to
                 GROUP BY dow
                 ORDER BY dow ASC
                """;
        return jdbc.query(sql, baseParams(filter), (rs, rowNum) -> {
            Double avg = roundNullable(rs, "avg_score");
            return new OccupancyWeekdayProfile(
                    rs.getInt("dow"),
                    avg == null ? 0.0 : avg,
                    scoreToLevel(avg),
                    rs.getLong("observations"));
        });
    }

    /** Nome da área de banho dentro do escopo autorizado do solicitante. */
    public java.util.Optional<String> findAuthorizedBeachName(
            java.util.UUID beachId,
            java.util.UUID requesterId,
            boolean unrestricted) {
        if (beachId == null) {
            return java.util.Optional.empty();
        }
        String sql = ALLOWED_BEACHES_CTE + """
                SELECT b.name
                  FROM beaches b
                  JOIN allowed_beaches ab ON ab.id = b.id
                 WHERE b.id = :beachId
                """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("beachId", beachId)
                .addValue("requesterId", requesterId)
                .addValue("unrestricted", unrestricted);
        List<String> rows = jdbc.query(sql, params, (rs, rowNum) -> rs.getString("name"));
        return rows.stream().findFirst();
    }

    /** Nome do setor dentro do escopo autorizado do solicitante. */
    public java.util.Optional<String> findAuthorizedSectorName(
            java.util.UUID sectorId,
            java.util.UUID beachId,
            java.util.UUID requesterId,
            boolean unrestricted) {
        if (sectorId == null) {
            return java.util.Optional.empty();
        }
        String sql = ALLOWED_BEACHES_CTE + """
                SELECT bs.name
                  FROM beach_sectors bs
                  JOIN allowed_beaches ab ON ab.id = bs.beach_id
                 WHERE bs.id = :sectorId
                   AND (CAST(:beachId AS uuid) IS NULL OR bs.beach_id = CAST(:beachId AS uuid))
                """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("sectorId", sectorId)
                .addValue("beachId", beachId)
                .addValue("requesterId", requesterId)
                .addValue("unrestricted", unrestricted);
        List<String> rows = jdbc.query(sql, params, (rs, rowNum) -> rs.getString("name"));
        return rows.stream().findFirst();
    }

    /** Nome da área de banho, mesmo inativa, para rotular o escopo congelado do relatório. */
    public java.util.Optional<String> findBeachName(java.util.UUID beachId) {
        if (beachId == null) {
            return java.util.Optional.empty();
        }
        List<String> rows = jdbc.query(
                "SELECT name FROM beaches WHERE id = :id",
                new MapSqlParameterSource("id", beachId),
                (rs, rowNum) -> rs.getString("name"));
        return rows.stream().findFirst();
    }

    /** Nome do setor para rotular o escopo congelado do relatório. */
    public java.util.Optional<String> findSectorName(java.util.UUID sectorId) {
        if (sectorId == null) {
            return java.util.Optional.empty();
        }
        List<String> rows = jdbc.query(
                "SELECT name FROM beach_sectors WHERE id = :id",
                new MapSqlParameterSource("id", sectorId),
                (rs, rowNum) -> rs.getString("name"));
        return rows.stream().findFirst();
    }

    /** Quantidade de escopos explícitos do coordenador (zero = enxerga todas as áreas). */
    public int countBeachScopes(java.util.UUID userId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM user_beach_scopes WHERE user_id = :id",
                new MapSqlParameterSource("id", userId),
                Integer.class);
        return count == null ? 0 : count;
    }

    /**
     * Consolidado diário lido da materialized view {@code analytics_hourly_mv}.
     *
     * <p>A MV agrega SOS e ocorrências por hora UTC e praia, sem recorte de
     * setor. É usada apenas nos relatórios PDF quando não há filtro de setor e
     * pode ter defasagem de alguns minutos frente às views ao vivo.
     */
    public List<DailyRollupPoint> queryDailyRollup(AnalyticsFilter filter) {
        String sql = ALLOWED_BEACHES_CTE + """
                , scoped_rollup AS (
                    SELECT m.bucket_hour,
                           m.sos_total,
                           m.sos_acked,
                           m.sos_escalated,
                           m.sos_unacked,
                           m.occurrences_total,
                           m.occurrences_severe
                      FROM analytics_hourly_mv m
                     WHERE m.bucket_hour >= :from
                       AND m.bucket_hour < :to
                       AND (
                           m.beach_id IN (SELECT id FROM allowed_beaches)
                           OR (
                               m.beach_id IS NULL
                               AND CAST(:beachId AS uuid) IS NULL
                               AND (
                                   :unrestricted = TRUE
                                   OR NOT EXISTS (
                                       SELECT 1 FROM user_beach_scopes ubs WHERE ubs.user_id = :requesterId
                                   )
                               )
                           )
                       )
                )
                SELECT date_trunc('day', r.bucket_hour AT TIME ZONE :tz) AT TIME ZONE :tz AS day,
                       COALESCE(SUM(r.sos_total), 0) AS sos_total,
                       COALESCE(SUM(r.sos_acked), 0) AS sos_acked,
                       COALESCE(SUM(r.sos_escalated), 0) AS sos_escalated,
                       COALESCE(SUM(r.sos_unacked), 0) AS sos_unacked,
                       COALESCE(SUM(r.occurrences_total), 0) AS occurrences_total,
                       COALESCE(SUM(r.occurrences_severe), 0) AS occurrences_severe
                  FROM scoped_rollup r
                 GROUP BY 1
                 ORDER BY 1 ASC
                """;
        return jdbc.query(sql, baseParams(filter), (rs, rowNum) -> new DailyRollupPoint(
                instant(rs, "day"),
                rs.getLong("sos_total"),
                rs.getLong("sos_acked"),
                rs.getLong("sos_escalated"),
                rs.getLong("sos_unacked"),
                rs.getLong("occurrences_total"),
                rs.getLong("occurrences_severe")));
    }

    public long countUnmappedSignals(AnalyticsFilter filter) {
        String sql = """
                SELECT COUNT(*)
                  FROM unmapped_signals u
                 WHERE u.created_at >= :from
                   AND u.created_at < :to
                   AND u.status <> 'DISCARDED'
                   AND (
                       :unrestricted = TRUE
                       OR NOT EXISTS (
                           SELECT 1 FROM user_beach_scopes ubs WHERE ubs.user_id = :requesterId
                       )
                       OR u.beach_id IN (
                           SELECT ubs.beach_id FROM user_beach_scopes ubs WHERE ubs.user_id = :requesterId
                       )
                   )
                """;
        Long count = jdbc.queryForObject(sql, baseParams(filter), Long.class);
        return count == null ? 0L : count;
    }

    public List<SectorHotspot> queryTopSectorHotspots(AnalyticsFilter filter, int limit) {
        String sql = SCOPED_OCCURRENCES_CTE + """
                SELECT o.beach_id,
                       COALESCE(b.name, 'Área não mapeada') AS beach_name,
                       o.beach_sector_id AS sector_id,
                       COALESCE(s.name, 'Geral (sem setor)') AS sector_name,
                       COUNT(*) AS occurrences_count,
                       COUNT(*) FILTER (WHERE o.nature IN ('DROWNING', 'RESCUE')) AS severe_count,
                       COUNT(*) FILTER (WHERE o.origin = 'SOS_CITIZEN') AS sos_origin_count
                  FROM scoped_occurrences o
                  LEFT JOIN beaches b ON b.id = o.beach_id
                  LEFT JOIN beach_sectors s ON s.id = o.beach_sector_id
                 GROUP BY o.beach_id, b.name, o.beach_sector_id, s.name
                 ORDER BY occurrences_count DESC, severe_count DESC, beach_name ASC
                 LIMIT :limit
                """;
        MapSqlParameterSource params = baseParams(filter).addValue("limit", limit);
        return jdbc.query(sql, params, (rs, rowNum) -> new SectorHotspot(
                rs.getObject("beach_id", UUID.class),
                rs.getString("beach_name"),
                rs.getObject("sector_id", UUID.class),
                rs.getString("sector_name"),
                rs.getLong("occurrences_count"),
                rs.getLong("severe_count"),
                rs.getLong("sos_origin_count")));
    }

    public List<FlagHotspot> queryTopFlagHotspots(AnalyticsFilter filter, int limit) {
        String sql = ALLOWED_BEACHES_CTE + """
                , scoped_flags AS (
                    SELECT f.beach_id,
                           f.flag,
                           GREATEST(
                               0.0,
                               EXTRACT(EPOCH FROM (
                                   LEAST(f.ends_at, :to)
                                   - GREATEST(f.created_at, :from)
                               )) / 3600.0
                           ) AS hours
                      FROM analytics_flag_intervals_v f
                     WHERE f.beach_id IN (SELECT id FROM allowed_beaches)
                       AND (CAST(:sectorId AS uuid) IS NULL OR f.sector_id = CAST(:sectorId AS uuid))
                       AND f.created_at < :to
                       AND f.ends_at > :from
                )
                SELECT ab.id AS beach_id,
                       ab.name AS beach_name,
                       COUNT(sf.flag) AS updates_count,
                       COALESCE(SUM(sf.hours) FILTER (WHERE sf.flag IN ('RED', 'PURPLE', 'BLACK')), 0.0)
                           AS high_risk_hours,
                       COALESCE(SUM(sf.hours), 0.0) AS total_hours
                  FROM allowed_beaches ab
                  JOIN scoped_flags sf ON sf.beach_id = ab.id AND sf.hours > 0
                 GROUP BY ab.id, ab.name
                 ORDER BY high_risk_hours DESC, updates_count DESC, ab.name ASC
                 LIMIT :limit
                """;
        MapSqlParameterSource params = baseParams(filter).addValue("limit", limit);
        return jdbc.query(sql, params, (rs, rowNum) -> new FlagHotspot(
                rs.getObject("beach_id", UUID.class),
                rs.getString("beach_name"),
                rs.getLong("updates_count"),
                round2(rs.getDouble("high_risk_hours")),
                round2(rs.getDouble("total_hours"))));
    }

    private MapSqlParameterSource baseParams(AnalyticsFilter filter) {
        return new MapSqlParameterSource()
                .addValue("from", filter.from().atOffset(ZoneOffset.UTC))
                .addValue("to", filter.to().atOffset(ZoneOffset.UTC))
                .addValue("tz", filter.timezoneId())
                .addValue("beachId", filter.beachId(), Types.OTHER)
                .addValue("sectorId", filter.sectorId(), Types.OTHER)
                .addValue("requesterId", filter.requesterId(), Types.OTHER)
                .addValue("unrestricted", filter.unrestricted(), Types.BOOLEAN);
    }

    /**
     * Índice heurístico de pressão operacional (0–100) para ordenar áreas que
     * precisam de reforço de guarda-vidas: combina ocorrências graves, taxa por
     * hora de plantão, SOS escalonados/sem ACK, tempo médio de resposta e zonas
     * de risco ativas (permanentes ou semipermanentes).
     */
    static double computePressureIndex(
            long occurrences,
            long severe,
            long sosGaps,
            double shiftHours,
            Double avgAckSeconds,
            int activeRiskZones,
            int permanentRiskZones) {
        if (occurrences == 0 && sosGaps == 0 && activeRiskZones == 0) {
            return 0.0;
        }
        double coveragePenalty = shiftHours <= 0.0
                ? Math.min(45.0, (occurrences + sosGaps) * 15.0 + (activeRiskZones > 0 ? 10.0 : 0.0))
                : Math.min(40.0, ((occurrences * 100.0) / shiftHours) * 2.0);
        double severityScore = Math.min(25.0, severe * 6.0);
        double sosGapScore = Math.min(25.0, sosGaps * 8.0);
        double ackScore = avgAckSeconds == null ? 0.0 : Math.min(10.0, Math.max(0.0, (avgAckSeconds - 30.0) / 15.0));
        int semiPermanentRisks = Math.max(0, activeRiskZones - permanentRiskZones);
        double riskZoneScore = Math.min(15.0, permanentRiskZones * 5.0 + semiPermanentRisks * 2.5);
        return round2(Math.min(100.0, coveragePenalty + severityScore + sosGapScore + ackScore + riskZoneScore));
    }

    static String classifyPriority(
            double pressureIndex,
            long occurrences,
            long sosGaps,
            double shiftHours,
            int permanentRiskZones) {
        if (pressureIndex >= 65.0 || (shiftHours <= 0.0 && (occurrences >= 3 || sosGaps >= 2))) {
            return "CRITICAL";
        }
        if (pressureIndex >= 35.0 || (shiftHours <= 0.0 && permanentRiskZones > 0)) {
            return "HIGH";
        }
        if (pressureIndex > 0.0) {
            return "MODERATE";
        }
        return "LOW";
    }

    static String scoreToLevel(Double score) {
        if (score == null || score <= 0.0) {
            return "INSUFFICIENT_DATA";
        }
        if (score < 1.5) {
            return "LOW";
        }
        if (score < 2.5) {
            return "MODERATE";
        }
        if (score < 3.5) {
            return "HIGH";
        }
        return "EXTREME";
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime odt = rs.getObject(column, OffsetDateTime.class);
        return odt == null ? null : odt.toInstant();
    }

    private static Double roundNullable(ResultSet rs, String column) throws SQLException {
        Object raw = rs.getObject(column);
        if (raw == null) {
            return null;
        }
        return round2(((Number) raw).doubleValue());
    }

    private static double percent(long part, long total) {
        if (total <= 0) {
            return 0.0;
        }
        return round2((part * 100.0) / total);
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static double round4(double v) {
        return Math.round(v * 10_000.0) / 10_000.0;
    }

    private static double round5(double v) {
        return Math.round(v * 100_000.0) / 100_000.0;
    }

    public record OccurrenceTotals(long total, long severeCount, long openCount, long ciospPendingCount) {
    }

    private record RawCell(double lat, double lon, long count, Double avgResponseSeconds) {
    }

    private record RawFlagColor(String flag, long updatesCount, double hours) {
    }
}
