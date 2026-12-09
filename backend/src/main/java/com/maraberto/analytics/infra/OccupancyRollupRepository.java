package com.maraberto.analytics.infra;

import com.maraberto.analytics.application.AnalyticsProperties;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consolida amostras anônimas ({@code occupancy_samples}) e observações de campo
 * ({@code occupancy_field_observations}) em {@code occupancy_hourly_rollups}.
 *
 * <p>Execução idempotente com {@code pg_try_advisory_xact_lock} e
 * {@code ON CONFLICT DO UPDATE}: nunca grava tokens nem coordenadas, e zera
 * {@code sample_count} abaixo do limiar {@code minimumSample} (k-anonimato).
 */
@Repository
public class OccupancyRollupRepository {

    /** Chave estável de advisory lock exclusiva para o rollup de ocupação. */
    private static final long ROLLUP_LOCK_KEY = 974_001_202_601L;

    private static final String ROLLUP_BEACH_SQL = """
            WITH sample_agg AS (
                SELECT beach_id,
                       date_trunc('hour', created_at) AS bucket_hour,
                       COUNT(DISTINCT anonymous_token)::int AS distinct_tokens
                  FROM occupancy_samples
                 WHERE created_at >= :windowStart
                   AND created_at < :windowEnd
                 GROUP BY beach_id, date_trunc('hour', created_at)
            ),
            obs_agg AS (
                SELECT DISTINCT ON (beach_id, date_trunc('hour', created_at))
                       beach_id,
                       date_trunc('hour', created_at) AS bucket_hour,
                       level AS field_level
                  FROM occupancy_field_observations
                 WHERE sector_id IS NULL
                   AND created_at >= :windowStart
                   AND created_at < :windowEnd
                 ORDER BY beach_id, date_trunc('hour', created_at), created_at DESC
            ),
            combined AS (
                SELECT COALESCE(s.beach_id, o.beach_id) AS beach_id,
                       COALESCE(s.bucket_hour, o.bucket_hour) AS bucket_hour,
                       COALESCE(s.distinct_tokens, 0) AS raw_samples,
                       o.field_level
                  FROM sample_agg s
                  FULL OUTER JOIN obs_agg o
                    ON o.beach_id = s.beach_id
                   AND o.bucket_hour = s.bucket_hour
            )
            INSERT INTO occupancy_hourly_rollups (
                beach_id, sector_id, bucket_hour, sample_count, level, source, updated_at
            )
            SELECT c.beach_id,
                   NULL::uuid,
                   c.bucket_hour,
                   CASE WHEN c.raw_samples >= :minSample THEN c.raw_samples ELSE 0 END,
                   CASE
                       WHEN c.field_level IS NOT NULL THEN c.field_level
                       WHEN c.raw_samples < :minSample THEN 'INSUFFICIENT_DATA'
                       WHEN c.raw_samples >= :extremeThreshold THEN 'EXTREME'
                       WHEN c.raw_samples >= :highThreshold THEN 'HIGH'
                       WHEN c.raw_samples >= :moderateThreshold THEN 'MODERATE'
                       ELSE 'LOW'
                   END,
                   CASE
                       WHEN c.field_level IS NOT NULL AND c.raw_samples >= :minSample THEN 'HYBRID'
                       WHEN c.field_level IS NOT NULL THEN 'FIELD_OBSERVATION'
                       ELSE 'ANONYMOUS_SAMPLES'
                   END,
                   NOW()
              FROM combined c
             WHERE c.field_level IS NOT NULL OR c.raw_samples >= :minSample
            ON CONFLICT (
                beach_id,
                COALESCE(sector_id, '00000000-0000-0000-0000-000000000000'::uuid),
                bucket_hour
            )
            DO UPDATE SET
                sample_count = EXCLUDED.sample_count,
                level = EXCLUDED.level,
                source = EXCLUDED.source,
                updated_at = NOW()
            """;

    private static final String ROLLUP_SECTOR_SQL = """
            WITH sample_agg AS (
                SELECT beach_id,
                       sector_id,
                       date_trunc('hour', created_at) AS bucket_hour,
                       COUNT(DISTINCT anonymous_token)::int AS distinct_tokens
                  FROM occupancy_samples
                 WHERE created_at >= :windowStart
                   AND created_at < :windowEnd
                 GROUP BY beach_id, sector_id, date_trunc('hour', created_at)
            ),
            obs_agg AS (
                SELECT DISTINCT ON (beach_id, sector_id, date_trunc('hour', created_at))
                       beach_id,
                       sector_id,
                       date_trunc('hour', created_at) AS bucket_hour,
                       level AS field_level
                  FROM occupancy_field_observations
                 WHERE sector_id IS NOT NULL
                   AND created_at >= :windowStart
                   AND created_at < :windowEnd
                 ORDER BY beach_id, sector_id, date_trunc('hour', created_at), created_at DESC
            ),
            combined AS (
                SELECT COALESCE(s.beach_id, o.beach_id) AS beach_id,
                       COALESCE(s.sector_id, o.sector_id) AS sector_id,
                       COALESCE(s.bucket_hour, o.bucket_hour) AS bucket_hour,
                       COALESCE(s.distinct_tokens, 0) AS raw_samples,
                       o.field_level
                  FROM sample_agg s
                  FULL OUTER JOIN obs_agg o
                    ON o.beach_id = s.beach_id
                   AND o.sector_id = s.sector_id
                   AND o.bucket_hour = s.bucket_hour
            )
            INSERT INTO occupancy_hourly_rollups (
                beach_id, sector_id, bucket_hour, sample_count, level, source, updated_at
            )
            SELECT c.beach_id,
                   c.sector_id,
                   c.bucket_hour,
                   CASE WHEN c.raw_samples >= :minSample THEN c.raw_samples ELSE 0 END,
                   CASE
                       WHEN c.field_level IS NOT NULL THEN c.field_level
                       WHEN c.raw_samples < :minSample THEN 'INSUFFICIENT_DATA'
                       WHEN c.raw_samples >= :extremeThreshold THEN 'EXTREME'
                       WHEN c.raw_samples >= :highThreshold THEN 'HIGH'
                       WHEN c.raw_samples >= :moderateThreshold THEN 'MODERATE'
                       ELSE 'LOW'
                   END,
                   CASE
                       WHEN c.field_level IS NOT NULL AND c.raw_samples >= :minSample THEN 'HYBRID'
                       WHEN c.field_level IS NOT NULL THEN 'FIELD_OBSERVATION'
                       ELSE 'ANONYMOUS_SAMPLES'
                   END,
                   NOW()
              FROM combined c
             WHERE c.field_level IS NOT NULL OR c.raw_samples >= :minSample
            ON CONFLICT (
                beach_id,
                COALESCE(sector_id, '00000000-0000-0000-0000-000000000000'::uuid),
                bucket_hour
            )
            DO UPDATE SET
                sample_count = EXCLUDED.sample_count,
                level = EXCLUDED.level,
                source = EXCLUDED.source,
                updated_at = NOW()
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final AnalyticsProperties properties;

    public OccupancyRollupRepository(NamedParameterJdbcTemplate jdbc, AnalyticsProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    /**
     * Consolida as horas no intervalo {@code [windowStart, windowEnd)}.
     *
     * @return número total de linhas inseridas/atualizadas, ou {@code 0} se outra
     *         réplica estiver executando o rollup simultaneamente
     */
    @Transactional
    public int rollupWindow(Instant windowStart, Instant windowEnd) {
        Boolean locked = jdbc.getJdbcTemplate().queryForObject(
                "SELECT pg_try_advisory_xact_lock(?)",
                Boolean.class,
                ROLLUP_LOCK_KEY);
        if (!Boolean.TRUE.equals(locked)) {
            return 0;
        }
        Instant alignedStart = windowStart.truncatedTo(ChronoUnit.HOURS);
        Instant alignedEnd = windowEnd.truncatedTo(ChronoUnit.HOURS).plus(1, ChronoUnit.HOURS);

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("windowStart", alignedStart.atOffset(ZoneOffset.UTC))
                .addValue("windowEnd", alignedEnd.atOffset(ZoneOffset.UTC))
                .addValue("minSample", properties.getOccupancyMinimumSample())
                .addValue("moderateThreshold", properties.getOccupancyModerateThreshold())
                .addValue("highThreshold", properties.getOccupancyHighThreshold())
                .addValue("extremeThreshold", properties.getOccupancyExtremeThreshold());

        int beachRows = jdbc.update(ROLLUP_BEACH_SQL, params);
        int sectorRows = jdbc.update(ROLLUP_SECTOR_SQL, params);
        return beachRows + sectorRows;
    }
}
