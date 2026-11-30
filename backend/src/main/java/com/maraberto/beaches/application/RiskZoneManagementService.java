package com.maraberto.beaches.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.maraberto.beaches.api.RiskZoneRequest;
import com.maraberto.beaches.api.RiskZoneView;
import com.maraberto.beaches.domain.RiskPersistence;
import com.maraberto.beaches.domain.RiskZoneInvalidException;
import com.maraberto.beaches.domain.RiskZoneNotFoundException;
import com.maraberto.beaches.infra.RiskZoneManagementRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cadastro e manutenção operacional de zonas de risco.
 *
 * <p>Valida a coerência entre persistência temporal ({@code PERMANENT} sem
 * validade vs. {@code SEMI_PERMANENT} com validade futura) e garante que a
 * geometria GeoJSON forme um polígono WGS 84 fechado e válido antes de gravar.
 */
@Service
public class RiskZoneManagementService {

    private static final GeometryFactory GEOMETRY_FACTORY =
            new GeometryFactory(new PrecisionModel(), 4326);
    private static final int MAX_RING_POINTS = 500;

    private final RiskZoneManagementRepository repository;

    public RiskZoneManagementService(RiskZoneManagementRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public List<RiskZoneView> list(UUID beachId) {
        return repository.findAll(beachId);
    }

    @Transactional
    public RiskZoneView create(RiskZoneRequest request) {
        ValidatedZone validated = validate(request);
        UUID id = repository.insert(
                request.beachId(),
                validated.name(),
                request.riskType(),
                validated.description(),
                request.persistence(),
                request.validUntil(),
                validated.polygon());
        return repository.findById(id)
                .orElseThrow(() -> new RiskZoneNotFoundException(id));
    }

    @Transactional
    public RiskZoneView update(UUID id, RiskZoneRequest request) {
        ValidatedZone validated = validate(request);
        int updated = repository.update(
                id,
                request.beachId(),
                validated.name(),
                request.riskType(),
                validated.description(),
                request.persistence(),
                request.validUntil(),
                validated.polygon());
        if (updated == 0) {
            throw new RiskZoneNotFoundException(id);
        }
        return repository.findById(id)
                .orElseThrow(() -> new RiskZoneNotFoundException(id));
    }

    @Transactional
    public RiskZoneView setActive(UUID id, boolean active) {
        if (repository.setActive(id, active) == 0) {
            throw new RiskZoneNotFoundException(id);
        }
        return repository.findById(id)
                .orElseThrow(() -> new RiskZoneNotFoundException(id));
    }

    @Transactional
    public RiskZoneView confirm(UUID id) {
        if (repository.confirm(id) == 0) {
            throw new RiskZoneNotFoundException(id);
        }
        return repository.findById(id)
                .orElseThrow(() -> new RiskZoneNotFoundException(id));
    }

    @Transactional
    public void delete(UUID id) {
        if (repository.delete(id) == 0) {
            throw new RiskZoneNotFoundException(id);
        }
    }

    private ValidatedZone validate(RiskZoneRequest request) {
        if (!repository.activeBeachExists(request.beachId())) {
            throw new BeachNotFoundException(request.beachId());
        }
        validatePersistence(request.persistence(), request.validUntil());
        String name = request.name().trim();
        if (name.isEmpty()) {
            throw new RiskZoneInvalidException("Informe o nome da zona de risco.");
        }
        String description = request.description() == null || request.description().isBlank()
                ? null
                : request.description().trim();
        Polygon polygon = parsePolygon(request.geometry());
        return new ValidatedZone(name, description, polygon);
    }

    private static void validatePersistence(RiskPersistence persistence, Instant validUntil) {
        if (persistence == RiskPersistence.PERMANENT && validUntil != null) {
            throw new RiskZoneInvalidException(
                    "Zona permanente não deve ter data de validade.");
        }
        if (persistence == RiskPersistence.SEMI_PERMANENT) {
            if (validUntil == null) {
                throw new RiskZoneInvalidException(
                        "Zona semipermanente exige data de validade.");
            }
            if (!validUntil.isAfter(Instant.now())) {
                throw new RiskZoneInvalidException(
                        "A validade da zona semipermanente precisa ser futura.");
            }
        }
    }

    private static Polygon parsePolygon(JsonNode geometry) {
        if (geometry == null || !geometry.isObject()) {
            throw new RiskZoneInvalidException("Geometria GeoJSON inválida.");
        }
        String type = geometry.path("type").asText("");
        if (!"Polygon".equals(type)) {
            throw new RiskZoneInvalidException("A geometria da zona deve ser do tipo Polygon.");
        }
        JsonNode rings = geometry.path("coordinates");
        if (!rings.isArray() || rings.isEmpty()) {
            throw new RiskZoneInvalidException("O polígono precisa ter ao menos o anel externo.");
        }
        LinearRing shell = parseRing(rings.get(0));
        LinearRing[] holes = new LinearRing[rings.size() - 1];
        for (int i = 1; i < rings.size(); i++) {
            holes[i - 1] = parseRing(rings.get(i));
        }
        Polygon polygon = GEOMETRY_FACTORY.createPolygon(shell, holes);
        if (!polygon.isValid() || polygon.getArea() <= 0) {
            throw new RiskZoneInvalidException(
                    "O polígono não é válido (verifique cruzamentos ou área nula).");
        }
        return polygon;
    }

    private static LinearRing parseRing(JsonNode ringNode) {
        if (ringNode == null || !ringNode.isArray() || ringNode.size() < 4) {
            throw new RiskZoneInvalidException(
                    "O anel do polígono precisa ter no mínimo 4 posições.");
        }
        if (ringNode.size() > MAX_RING_POINTS) {
            throw new RiskZoneInvalidException(
                    "O polígono excede o limite de " + MAX_RING_POINTS + " vértices.");
        }
        Coordinate[] coords = new Coordinate[ringNode.size()];
        for (int i = 0; i < ringNode.size(); i++) {
            JsonNode point = ringNode.get(i);
            if (!point.isArray() || point.size() < 2
                    || !point.get(0).isNumber() || !point.get(1).isNumber()) {
                throw new RiskZoneInvalidException(
                        "Cada vértice do polígono precisa ter [longitude, latitude].");
            }
            double lon = point.get(0).asDouble();
            double lat = point.get(1).asDouble();
            if (!Double.isFinite(lon) || !Double.isFinite(lat)
                    || lon < -180 || lon > 180 || lat < -90 || lat > 90) {
                throw new RiskZoneInvalidException(
                        "Coordenada fora dos limites WGS 84: [" + lon + ", " + lat + "].");
            }
            coords[i] = new Coordinate(lon, lat);
        }
        Coordinate first = coords[0];
        Coordinate last = coords[coords.length - 1];
        if (!first.equals2D(last)) {
            throw new RiskZoneInvalidException(
                    "O anel do polígono precisa ser fechado (primeiro e último pontos iguais).");
        }
        return GEOMETRY_FACTORY.createLinearRing(coords);
    }

    private record ValidatedZone(String name, String description, Polygon polygon) {}
}
