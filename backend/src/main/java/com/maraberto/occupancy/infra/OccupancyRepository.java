package com.maraberto.occupancy.infra;

import com.maraberto.occupancy.domain.OccupancyLevel;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Persistência das amostras anônimas de ocupação.
 *
 * <p>A tabela nunca recebe coordenada: a posição é resolvida em setor no
 * momento da escrita e o que fica é {@code setor + janela + HMAC do token}.
 */
@Repository
public class OccupancyRepository {

    private final JdbcTemplate jdbc;

    public OccupancyRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Setor ativo que contém o ponto, se houver. */
    public Optional<SectorLocation> findSectorAt(double latitude, double longitude) {
        List<SectorLocation> found = jdbc.query("""
                        SELECT id AS sector_id, beach_id
                          FROM beach_sectors
                         WHERE active
                           AND ST_Contains(geometry, ST_SetSRID(ST_MakePoint(?, ?), 4326))
                         ORDER BY display_order
                         LIMIT 1
                        """,
                (rs, rowNum) -> new SectorLocation(
                        rs.getObject("sector_id", UUID.class),
                        rs.getObject("beach_id", UUID.class)),
                longitude, latitude);
        return found.stream().findFirst();
    }

    /** Uma linha por token/setor/janela: repetir a amostra não infla o contador. */
    public void insertSample(
            UUID beachId, UUID sectorId, OffsetDateTime bucketStart, String tokenHash) {
        jdbc.update("""
                        INSERT INTO occupancy_samples
                            (beach_id, sector_id, anonymous_token, bucket_start)
                        VALUES (?, ?, ?, ?)
                        ON CONFLICT (anonymous_token, sector_id, bucket_start) DO NOTHING
                        """,
                beachId, sectorId, tokenHash, bucketStart);
    }

    public int countDistinctTokens(UUID beachId, OffsetDateTime since) {
        Integer count = jdbc.queryForObject("""
                        SELECT count(DISTINCT anonymous_token)
                          FROM occupancy_samples
                         WHERE beach_id = ?
                           AND created_at >= ?
                        """,
                Integer.class, beachId, since);
        return count == null ? 0 : count;
    }

    /** Área total da área de banho em metros quadrados (pré-calculada via trigger V35). */
    public Optional<Double> findAreaSquareMeters(UUID beachId) {
        List<Double> rows = jdbc.query("""
                        SELECT area_sqm
                          FROM beaches
                         WHERE id = ?
                        """,
                (rs, rowNum) -> rs.getDouble("area_sqm"),
                beachId);
        return rows.stream().findFirst();
    }

    /** Área total da área de banho em metros quadrados (0.0 se inexistente). */
    public double areaSquareMeters(UUID beachId) {
        return findAreaSquareMeters(beachId).orElse(0.0);
    }

    /**
     * Amostras distintas e área disponível (m²) por setor ativo da área, na
     * ordem do mapeamento.
     *
     * <p>O {@code LEFT JOIN} devolve também os setores sem nenhuma amostra
     * (contagem zero), para o cliente mostrar "dados insuficientes" no setor
     * certo em vez de omiti-lo. As contagens por setor <strong>não</strong> são
     * somadas: quem está na fronteira de dois setores conta nos dois, e a área
     * usa a contagem própria (união, não soma).
     */
    public List<SectorSample> countDistinctTokensBySector(UUID beachId, OffsetDateTime since) {
        return jdbc.query("""
                        SELECT s.id AS sector_id,
                               count(DISTINCT o.anonymous_token) AS samples,
                               s.area_sqm AS area_sqm
                          FROM beach_sectors s
                          LEFT JOIN occupancy_samples o
                                 ON o.sector_id = s.id
                                AND o.beach_id = ?
                                AND o.created_at >= ?
                         WHERE s.beach_id = ?
                           AND s.active
                         GROUP BY s.id, s.display_order, s.area_sqm
                         ORDER BY s.display_order, s.id
                        """,
                (rs, rowNum) -> new SectorSample(
                        rs.getObject("sector_id", UUID.class),
                        rs.getInt("samples"),
                        rs.getDouble("area_sqm")),
                beachId, since, beachId);
    }

    public void purgeOlderThan(OffsetDateTime cutoff) {
        jdbc.update("DELETE FROM occupancy_samples WHERE created_at < ?", cutoff);
    }

    /** Registra uma observação de lotação em campo (praia inteira ou setor). */
    public void insertFieldObservation(
            UUID beachId,
            UUID sectorId,
            OccupancyLevel level,
            UUID recordedBy,
            OffsetDateTime expiresAt) {
        jdbc.update("""
                        INSERT INTO occupancy_field_observations
                            (beach_id, sector_id, level, recorded_by, expires_at)
                        VALUES (?, ?, ?, ?, ?)
                        """,
                beachId, sectorId, level.name(), recordedBy, expiresAt);
    }

    /** Observação de campo vigente mais recente para a área de banho (escopo geral). */
    public Optional<OccupancyLevel> findActiveBeachObservation(UUID beachId, OffsetDateTime now) {
        List<OccupancyLevel> rows = jdbc.query("""
                        SELECT level
                          FROM occupancy_field_observations
                         WHERE beach_id = ?
                           AND sector_id IS NULL
                           AND expires_at > ?
                         ORDER BY created_at DESC
                         LIMIT 1
                        """,
                (rs, rowNum) -> OccupancyLevel.valueOf(rs.getString("level")),
                beachId, now);
        return rows.stream().findFirst();
    }

    /** Observações de campo vigentes mais recentes por setor da área de banho. */
    public Map<UUID, OccupancyLevel> findActiveSectorObservations(UUID beachId, OffsetDateTime now) {
        Map<UUID, OccupancyLevel> map = new HashMap<>();
        jdbc.query("""
                        SELECT DISTINCT ON (sector_id) sector_id, level
                          FROM occupancy_field_observations
                         WHERE beach_id = ?
                           AND sector_id IS NOT NULL
                           AND expires_at > ?
                         ORDER BY sector_id, created_at DESC
                        """,
                rs -> {
                    map.put(
                            rs.getObject("sector_id", UUID.class),
                            OccupancyLevel.valueOf(rs.getString("level")));
                },
                beachId, now);
        return map;
    }

    public void purgeObservationsOlderThan(OffsetDateTime cutoff) {
        jdbc.update("DELETE FROM occupancy_field_observations WHERE expires_at < ?", cutoff);
    }

    public record SectorLocation(UUID sectorId, UUID beachId) {
    }

    /** Contagem distinta de aparelhos e área (m²) de um setor. */
    public record SectorSample(UUID sectorId, int samples, double areaSqm) {
    }
}
