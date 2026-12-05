package com.maraberto.beaches;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maraberto.audit.api.AuditTrail;
import com.maraberto.beaches.api.RiskZoneRequest;
import com.maraberto.beaches.api.RiskZoneView;
import com.maraberto.beaches.application.BeachNotFoundException;
import com.maraberto.beaches.application.RiskZoneManagementService;
import com.maraberto.beaches.domain.RiskPersistence;
import com.maraberto.beaches.domain.RiskType;
import com.maraberto.beaches.domain.RiskZoneInvalidException;
import com.maraberto.beaches.domain.RiskZoneNotFoundException;
import com.maraberto.beaches.infra.RiskZoneManagementRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Polygon;
import org.springframework.security.access.AccessDeniedException;

class RiskZoneManagementServiceTests {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private RiskZoneManagementRepository repository;
    private RiskZoneManagementService service;

    @BeforeEach
    void setUp() {
        repository = mock(RiskZoneManagementRepository.class);
        service = new RiskZoneManagementService(repository);
    }

    @Test
    void createsPermanentZoneWithValidPolygon() throws Exception {
        UUID beachId = UUID.randomUUID();
        UUID zoneId = UUID.randomUUID();
        JsonNode polygon = validPolygon();
        when(repository.activeBeachExists(beachId)).thenReturn(true);
        when(repository.insert(
                eq(beachId),
                eq("Corrente da Passarela"),
                eq(RiskType.RIP_CURRENT),
                eq("Evitar banho"),
                eq(RiskPersistence.PERMANENT),
                eq(null),
                any(Polygon.class))).thenReturn(zoneId);
        RiskZoneView expected = new RiskZoneView(
                zoneId, beachId, "Atalaia", "Corrente da Passarela",
                RiskType.RIP_CURRENT, RiskPersistence.PERMANENT, "Evitar banho",
                "#ef4444", Instant.now(), null, Instant.now(), true, polygon);
        when(repository.findById(zoneId)).thenReturn(Optional.of(expected));

        RiskZoneView created = service.create(new RiskZoneRequest(
                beachId, "  Corrente da Passarela  ", RiskType.RIP_CURRENT,
                "  Evitar banho  ", RiskPersistence.PERMANENT, null, polygon));

        assertThat(created).isEqualTo(expected);
        verify(repository).insert(
                eq(beachId),
                eq("Corrente da Passarela"),
                eq(RiskType.RIP_CURRENT),
                eq("Evitar banho"),
                eq(RiskPersistence.PERMANENT),
                eq(null),
                any(Polygon.class));
    }

    @Test
    void rejectsPermanentZoneWithValidUntil() throws Exception {
        UUID beachId = UUID.randomUUID();
        when(repository.activeBeachExists(beachId)).thenReturn(true);

        assertThatThrownBy(() -> service.create(new RiskZoneRequest(
                beachId, "Píer", RiskType.ROCKS_AND_PIERS, null,
                RiskPersistence.PERMANENT, Instant.now().plus(1, ChronoUnit.DAYS),
                validPolygon())))
                .isInstanceOf(RiskZoneInvalidException.class)
                .hasMessageContaining("permanente");
    }

    @Test
    void rejectsSemiPermanentZoneWithoutFutureExpiry() throws Exception {
        UUID beachId = UUID.randomUUID();
        when(repository.activeBeachExists(beachId)).thenReturn(true);

        assertThatThrownBy(() -> service.create(new RiskZoneRequest(
                beachId, "Buraco", RiskType.SUBMERGED_DROP_OFF, null,
                RiskPersistence.SEMI_PERMANENT, null, validPolygon())))
                .isInstanceOf(RiskZoneInvalidException.class);

        assertThatThrownBy(() -> service.create(new RiskZoneRequest(
                beachId, "Buraco", RiskType.SUBMERGED_DROP_OFF, null,
                RiskPersistence.SEMI_PERMANENT, Instant.now().minus(1, ChronoUnit.HOURS),
                validPolygon())))
                .isInstanceOf(RiskZoneInvalidException.class);
    }

    @Test
    void rejectsUnclosedPolygon() throws Exception {
        UUID beachId = UUID.randomUUID();
        when(repository.activeBeachExists(beachId)).thenReturn(true);
        JsonNode unclosed = MAPPER.readTree("""
                {"type":"Polygon","coordinates":[[[-37.05,-10.98],[-37.04,-10.98],[-37.04,-10.99],[-37.05,-10.99]]]}
                """);

        assertThatThrownBy(() -> service.create(new RiskZoneRequest(
                beachId, "Corrente", RiskType.RIP_CURRENT, null,
                RiskPersistence.PERMANENT, null, unclosed)))
                .isInstanceOf(RiskZoneInvalidException.class)
                .hasMessageContaining("fechado");
    }

    @Test
    void rejectsUnknownBeach() throws Exception {
        UUID beachId = UUID.randomUUID();
        when(repository.activeBeachExists(beachId)).thenReturn(false);

        assertThatThrownBy(() -> service.create(new RiskZoneRequest(
                beachId, "Corrente", RiskType.RIP_CURRENT, null,
                RiskPersistence.PERMANENT, null, validPolygon())))
                .isInstanceOf(BeachNotFoundException.class);
    }

    @Test
    void throwsWhenUpdatingOrDeletingMissingZone() {
        UUID missing = UUID.randomUUID();
        when(repository.findById(missing)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.setActive(missing, false))
                .isInstanceOf(RiskZoneNotFoundException.class);
        assertThatThrownBy(() -> service.delete(missing))
                .isInstanceOf(RiskZoneNotFoundException.class);
    }

    @Test
    void blocksLifeguardWithoutOpenShiftAndBlocksDelete() throws Exception {
        UUID beachId = UUID.randomUUID();
        UUID zoneId = UUID.randomUUID();
        UUID lifeguardId = UUID.randomUUID();
        var lifeguard = new RiskZoneManagementService.Actor(lifeguardId, false, false);
        RiskZoneView existing = new RiskZoneView(
                zoneId, beachId, "Atalaia", "Corrente",
                RiskType.RIP_CURRENT, RiskPersistence.PERMANENT, null,
                "#ef4444", Instant.now(), null, Instant.now(), true, validPolygon());

        when(repository.hasOpenShift(lifeguardId)).thenReturn(false);
        assertThatThrownBy(() -> service.create(new RiskZoneRequest(
                beachId, "Corrente", RiskType.RIP_CURRENT, null,
                RiskPersistence.PERMANENT, null, validPolygon()), lifeguard))
                .isInstanceOf(AccessDeniedException.class);

        when(repository.findById(zoneId)).thenReturn(Optional.of(existing));
        when(repository.hasOpenShift(lifeguardId)).thenReturn(true);
        assertThatThrownBy(() -> service.delete(zoneId, lifeguard))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void blocksCoordinatorOutsideTerritorialScopeAndAuditsAdminDelete() throws Exception {
        UUID beachId = UUID.randomUUID();
        UUID zoneId = UUID.randomUUID();
        UUID coordinatorId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        AuditTrail auditTrail = mock(AuditTrail.class);
        RiskZoneManagementService auditedService =
                new RiskZoneManagementService(repository, auditTrail);
        RiskZoneView existing = new RiskZoneView(
                zoneId, beachId, "Atalaia", "Corrente",
                RiskType.RIP_CURRENT, RiskPersistence.PERMANENT, null,
                "#ef4444", Instant.now(), null, Instant.now(), true, validPolygon());

        when(repository.findById(zoneId)).thenReturn(Optional.of(existing));
        when(repository.isBeachInScope(coordinatorId, beachId)).thenReturn(false);
        var coordinator = new RiskZoneManagementService.Actor(coordinatorId, false, true);
        assertThatThrownBy(() -> auditedService.delete(zoneId, coordinator))
                .isInstanceOf(AccessDeniedException.class);

        when(repository.delete(zoneId)).thenReturn(1);
        var admin = new RiskZoneManagementService.Actor(adminId, true, false);
        auditedService.delete(zoneId, admin);
        verify(auditTrail).record(any());
    }

    private static JsonNode validPolygon() throws Exception {
        return MAPPER.readTree("""
                {
                  "type": "Polygon",
                  "coordinates": [[
                    [-37.050, -10.980],
                    [-37.048, -10.980],
                    [-37.048, -10.982],
                    [-37.050, -10.982],
                    [-37.050, -10.980]
                  ]]
                }
                """);
    }
}
