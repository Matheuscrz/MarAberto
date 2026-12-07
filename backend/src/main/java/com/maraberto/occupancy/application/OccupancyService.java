package com.maraberto.occupancy.application;

import com.maraberto.occupancy.domain.OccupancyBeachNotFoundException;
import com.maraberto.occupancy.domain.OccupancyLevel;
import com.maraberto.occupancy.domain.OccupancyStatus;
import com.maraberto.occupancy.infra.OccupancyRepository;
import com.maraberto.shared.security.crypto.BlindIndexer;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Indicador de ocupação anônimo (RF10/RN06/RNF04).
 *
 * <p>O caminho é: posição atual → setor que a contém → amostra anônima com o
 * HMAC de um token efêmero. A coordenada é descartada ali; o banco guarda
 * apenas setor, janela de 15 min e HMAC. A janela é móvel e as amostras velhas
 * são apagadas na escrita, então não sobra trilha para reconstruir circulação.
 *
 * <p>O número de amostras **não** sai da API: abaixo do mínimo a resposta é
 * "dados insuficientes"; acima, apenas a faixa. Na leitura por área e por setor
 * vale a mesma regra, e a área é sempre a união das amostras — somar os setores
 * contaria duas vezes quem está na fronteira.
 */
@Service
public class OccupancyService {

    private static final long BUCKET_SECONDS = 900;

    private final OccupancyRepository repository;
    private final BlindIndexer blindIndexer;
    private final OccupancyProperties properties;

    public OccupancyService(
            OccupancyRepository repository,
            BlindIndexer blindIndexer,
            OccupancyProperties properties) {
        this.repository = repository;
        this.blindIndexer = blindIndexer;
        this.properties = properties;
    }

    /**
     * Registra a presença do aparelho, se ele estiver dentro de um setor ativo.
     *
     * @return a estimativa atualizada, ou vazio quando o ponto não é uma área
     *         de banho mapeada (nada é gravado nesse caso)
     */
    @Transactional
    public Optional<OccupancyEstimate> record(double latitude, double longitude, String token) {
        Optional<OccupancyRepository.SectorLocation> sector =
                repository.findSectorAt(latitude, longitude);
        if (sector.isEmpty()) {
            return Optional.empty();
        }

        Instant now = Instant.now();
        repository.insertSample(
                sector.get().beachId(),
                sector.get().sectorId(),
                bucketStart(now),
                blindIndexer.index(token));
        repository.purgeOlderThan(
                now.minus(properties.getRetention()).atOffset(ZoneOffset.UTC));

        return Optional.of(estimate(sector.get().beachId(), now));
    }

    public OccupancyEstimate estimate(UUID beachId) {
        return estimate(beachId, Instant.now());
    }

    /**
     * Faixa da área e de cada setor ativo. A área usa a contagem própria
     * (união das amostras), nunca a soma das faixas por setor.
     */
    public BeachOccupancy occupancy(UUID beachId) {
        double beachAreaSqm = repository.findAreaSquareMeters(beachId)
                .orElseThrow(() -> new OccupancyBeachNotFoundException(beachId));
        OffsetDateTime since =
                Instant.now().minus(properties.getWindow()).atOffset(ZoneOffset.UTC);
        int windowMinutes = (int) properties.getWindow().toMinutes();
        int samples = repository.countDistinctTokens(beachId, since);

        List<OccupancySector> sectors = repository
                .countDistinctTokensBySector(beachId, since).stream()
                .map(sector -> band(sector.sectorId(), sector.samples(), sector.areaSqm()))
                .toList();

        OccupancyStatus status = statusOf(samples);
        return new BeachOccupancy(
                beachId,
                status,
                status == OccupancyStatus.ESTIMATE ? level(samples, beachAreaSqm) : null,
                windowMinutes,
                sectors);
    }

    private OccupancyEstimate estimate(UUID beachId, Instant now) {
        int samples = repository.countDistinctTokens(
                beachId,
                now.minus(properties.getWindow()).atOffset(ZoneOffset.UTC));
        int windowMinutes = (int) properties.getWindow().toMinutes();

        OccupancyStatus status = statusOf(samples);
        if (status == OccupancyStatus.INSUFFICIENT) {
            return new OccupancyEstimate(beachId, status, null, windowMinutes);
        }
        double beachAreaSqm = repository.areaSquareMeters(beachId);
        return new OccupancyEstimate(
                beachId, status, level(samples, beachAreaSqm), windowMinutes);
    }

    private OccupancyStatus statusOf(int samples) {
        return samples < properties.getMinimumSample()
                ? OccupancyStatus.INSUFFICIENT
                : OccupancyStatus.ESTIMATE;
    }

    private OccupancySector band(UUID sectorId, int samples, double areaSqm) {
        OccupancyStatus status = statusOf(samples);
        return new OccupancySector(
                sectorId, status, status == OccupancyStatus.ESTIMATE ? level(samples, areaSqm) : null);
    }

    private OccupancyLevel level(int samples, double areaSqm) {
        if (areaSqm > 0 && properties.getSpacePerPersonSqm() > 0) {
            double occupancyRatio = (samples * properties.getSpacePerPersonSqm()) / areaSqm;
            if (occupancyRatio < properties.getModerateRatio()) {
                return OccupancyLevel.LOW;
            }
            if (occupancyRatio < properties.getHighRatio()) {
                return OccupancyLevel.MODERATE;
            }
            if (occupancyRatio < properties.getExtremeRatio()) {
                return OccupancyLevel.HIGH;
            }
            return OccupancyLevel.EXTREME;
        }
        if (samples < properties.getModerateThreshold()) {
            return OccupancyLevel.LOW;
        }
        if (samples < properties.getHighThreshold()) {
            return OccupancyLevel.MODERATE;
        }
        if (samples < properties.getExtremeThreshold()) {
            return OccupancyLevel.HIGH;
        }
        return OccupancyLevel.EXTREME;
    }

    /** Início da janela de 15 min em que a amostra cai (UTC). */
    private static OffsetDateTime bucketStart(Instant now) {
        long epochSeconds = now.getEpochSecond();
        return Instant.ofEpochSecond(epochSeconds - epochSeconds % BUCKET_SECONDS)
                .atOffset(ZoneOffset.UTC);
    }
}
