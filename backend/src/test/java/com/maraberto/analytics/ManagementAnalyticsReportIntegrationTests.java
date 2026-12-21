package com.maraberto.analytics;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maraberto.analytics.application.AnalyticsReportService;
import com.maraberto.analytics.application.AnalyticsReportWorker;
import com.maraberto.analytics.domain.ReportStatus;
import com.maraberto.analytics.infra.AnalyticsReportRepository;
import com.maraberto.identity.application.AuthenticationService;
import com.maraberto.media.api.ObjectStoragePort;
import com.maraberto.support.EmergencyTestData;
import com.maraberto.support.PostgisIntegrationTest;
import com.maraberto.support.TestOperatorAuth;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Fluxo completo dos relatórios PDF assíncronos (issue #131): enfileirar,
 * processar pelo worker, baixar do storage, aplicar escopo/perfil, validar
 * erros RFC 9457, expirar e auditar.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ManagementAnalyticsReportIntegrationTests extends PostgisIntegrationTest {

    private static final double LAT_A = -14.5500;
    private static final double LON_A = -39.0500;
    private static final double LAT_B = -14.7000;
    private static final double LON_B = -39.1500;

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private AuthenticationService authenticationService;

    @Autowired
    private AnalyticsReportWorker worker;

    @Autowired
    private AnalyticsReportService reportService;

    @Autowired
    private AnalyticsReportRepository reportRepository;

    @Autowired
    private ObjectStoragePort storage;

    private TestOperatorAuth.Session coordinator;
    private TestOperatorAuth.Session admin;
    private TestOperatorAuth.Session lifeguard;
    private UUID postA;
    private UUID beachA;
    private UUID sectorA;
    private UUID postB;
    private UUID beachB;

    @BeforeEach
    void setUp() {
        cleanTestState();
        coordinator = TestOperatorAuth.registerAndLogin(
                authenticationService, restTemplate, objectMapper, "COORDINATOR");
        admin = TestOperatorAuth.registerAndLogin(
                authenticationService, restTemplate, objectMapper, "ADMIN");
        lifeguard = TestOperatorAuth.registerAndLogin(
                authenticationService, restTemplate, objectMapper, "LIFEGUARD");

        beachA = createBeach(LAT_A, LON_A, "Praia Relatório A");
        postA = createPost(beachA, LAT_A, LON_A, "Posto Relatório A");
        sectorA = createSector(beachA, LAT_A, LON_A, "Setor Norte");

        beachB = createBeach(LAT_B, LON_B, "Praia Relatório B");
        postB = createPost(beachB, LAT_B, LON_B, "Posto Relatório B");
    }

    @AfterEach
    void tearDown() {
        cleanTestState();
    }

    private void cleanTestState() {
        jdbcTemplate.update("DELETE FROM analytics_reports");
        jdbcTemplate.update("DELETE FROM occupancy_hourly_rollups");
        jdbcTemplate.update("DELETE FROM occupancy_samples");
        jdbcTemplate.update("DELETE FROM flag_updates");
        EmergencyTestData.clearDispatchState(jdbcTemplate);
        jdbcTemplate.update("DELETE FROM user_beach_scopes");
        jdbcTemplate.update("DELETE FROM beach_sectors");
        jdbcTemplate.update("DELETE FROM lifeguard_posts");
        jdbcTemplate.update("DELETE FROM beaches");
        jdbcTemplate.update("DELETE FROM auth_sessions");
        jdbcTemplate.update("DELETE FROM operational_users");
    }

    @Test
    void coordinatorRequestsGeneratesAndDownloadsPdfWithAudit() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant twoHoursAgo = now.minus(2, ChronoUnit.HOURS);
        UUID call = insertSosCall(LAT_A, LON_A, twoHoursAgo, twoHoursAgo.plusSeconds(45),
                twoHoursAgo.plusSeconds(225), "RESOLVED", 0, false);
        insertOccurrence(call, "SOS_CITIZEN", "RESCUE", "CLOSED", "RESOLVED",
                "REGISTERED", twoHoursAgo.plusSeconds(45), beachA, sectorA, LAT_A, LON_A);

        Map<String, Object> request = Map.of(
                "from", twoHoursAgo.toString(),
                "to", now.plusSeconds(60).toString(),
                "beachId", beachA.toString(),
                "tz", "America/Sao_Paulo",
                "heatmapLayer", "OCCURRENCES",
                "cellMeters", 150);
        ResponseEntity<String> created = post("/api/v1/management/analytics/reports",
                coordinator.accessToken(), request);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(created.getHeaders().getCacheControl()).contains("no-store");
        JsonNode body = objectMapper.readTree(created.getBody());
        UUID reportId = UUID.fromString(body.get("id").asText());
        assertThat(body.get("status").asText()).isEqualTo("PENDING");
        assertThat(body.get("scopeLabel").asText()).isEqualTo("Praia Relatório A");
        assertThat(body.get("downloadUrl").isNull()).isTrue();

        // Ainda não pronto: download responde 409 RFC 9457
        ResponseEntity<String> early = getRaw("/api/v1/management/analytics/reports/" + reportId + "/download",
                coordinator.accessToken());
        assertThat(early.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(early.getHeaders().getContentType().toString()).contains("application/problem+json");
        assertThat(early.getBody()).contains("analytics-report-not-ready");

        worker.tick();

        ResponseEntity<String> status = getRaw("/api/v1/management/analytics/reports/" + reportId,
                coordinator.accessToken());
        assertThat(status.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode ready = objectMapper.readTree(status.getBody());
        assertThat(ready.get("status").asText()).isEqualTo("READY");
        assertThat(ready.get("downloadUrl").asText())
                .isEqualTo("/api/v1/management/analytics/reports/" + reportId + "/download");
        assertThat(ready.get("sizeBytes").asLong()).isGreaterThan(1000L);
        assertThat(ready.get("filename").asText()).startsWith("relatorio-operacional-");

        ResponseEntity<byte[]> download = restTemplate.exchange(
                "/api/v1/management/analytics/reports/" + reportId + "/download",
                HttpMethod.GET,
                new HttpEntity<>(bearer(coordinator.accessToken())),
                byte[].class);
        assertThat(download.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(download.getHeaders().getContentType().toString()).isEqualTo("application/pdf");
        assertThat(download.getHeaders().getCacheControl()).contains("no-store");
        assertThat(download.getHeaders().getContentDisposition().getFilename())
                .startsWith("relatorio-operacional-")
                .endsWith(".pdf");
        assertThat(download.getBody()).isNotNull();
        assertThat(new String(download.getBody(), 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        assertThat(download.getBody().length).isEqualTo(ready.get("sizeBytes").asLong());

        Integer requestedAudit = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM audit_log
                 WHERE action = 'ANALYTICS_REPORT_REQUESTED' AND entity_id = ?
                """, Integer.class, reportId.toString());
        Integer generatedAudit = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM audit_log
                 WHERE action = 'ANALYTICS_REPORT_GENERATED' AND entity_id = ?
                """, Integer.class, reportId.toString());
        Integer downloadedAudit = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM audit_log
                 WHERE action = 'ANALYTICS_REPORT_DOWNLOADED' AND entity_id = ?
                """, Integer.class, reportId.toString());
        assertThat(requestedAudit).isEqualTo(1);
        assertThat(generatedAudit).isEqualTo(1);
        assertThat(downloadedAudit).isEqualTo(1);

        // Lista traz o pedido e ADMIN enxerga o relatório de outro usuário
        ResponseEntity<String> list = getRaw("/api/v1/management/analytics/reports",
                admin.accessToken());
        assertThat(list.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(list.getBody()).contains(reportId.toString());
    }

    @Test
    void lifeguardCannotRequestOrListReports() {
        ResponseEntity<String> post = post("/api/v1/management/analytics/reports",
                lifeguard.accessToken(), Map.of());
        assertThat(post.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        ResponseEntity<String> list = getRaw("/api/v1/management/analytics/reports",
                lifeguard.accessToken());
        assertThat(list.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void invalidFiltersReturnProblemDetail() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        ResponseEntity<String> inverted = post("/api/v1/management/analytics/reports",
                coordinator.accessToken(),
                Map.of("from", now.toString(), "to", now.minusSeconds(3600).toString()));
        assertThat(inverted.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(inverted.getHeaders().getContentType().toString()).contains("application/problem+json");
        assertThat(inverted.getBody()).contains("invalid-analytics-query");

        ResponseEntity<String> badCell = post("/api/v1/management/analytics/reports",
                coordinator.accessToken(),
                Map.of("cellMeters", 10));
        assertThat(badCell.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badCell.getBody()).contains("invalid-analytics-query");

        ResponseEntity<String> badNature = post("/api/v1/management/analytics/reports",
                coordinator.accessToken(),
                Map.of("heatmapNature", "NOT_A_NATURE"));
        assertThat(badNature.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badNature.getBody()).contains("invalid-analytics-query");
    }

    @Test
    void otherCoordinatorCannotSeeOrDownloadReport() throws Exception {
        TestOperatorAuth.Session other = TestOperatorAuth.registerAndLogin(
                authenticationService, restTemplate, objectMapper, "COORDINATOR");
        ResponseEntity<String> created = post("/api/v1/management/analytics/reports",
                coordinator.accessToken(), Map.of());
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        UUID reportId = UUID.fromString(objectMapper.readTree(created.getBody()).get("id").asText());
        worker.tick();

        ResponseEntity<String> get = getRaw("/api/v1/management/analytics/reports/" + reportId,
                other.accessToken());
        assertThat(get.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        ResponseEntity<String> download = getRaw(
                "/api/v1/management/analytics/reports/" + reportId + "/download",
                other.accessToken());
        assertThat(download.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        ResponseEntity<String> list = getRaw("/api/v1/management/analytics/reports",
                other.accessToken());
        assertThat(list.getBody()).doesNotContain(reportId.toString());
    }

    @Test
    void restrictedCoordinatorScopeIsFrozenInReportLabel() throws Exception {
        jdbcTemplate.update(
                "INSERT INTO user_beach_scopes (user_id, beach_id) VALUES (?, ?)",
                coordinator.userId(), beachB);
        ResponseEntity<String> created = post("/api/v1/management/analytics/reports",
                coordinator.accessToken(), Map.of());
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        JsonNode body = objectMapper.readTree(created.getBody());
        assertThat(body.get("scopeLabel").asText()).isEqualTo("Áreas de banho autorizadas");
    }

    @Test
    void expiredReportIsRemovedFromStorageAndReturnsGone() throws Exception {
        ResponseEntity<String> created = post("/api/v1/management/analytics/reports",
                coordinator.accessToken(),
                Map.of("beachId", beachA.toString()));
        UUID reportId = UUID.fromString(objectMapper.readTree(created.getBody()).get("id").asText());
        worker.tick();

        var ready = reportRepository.findById(reportId).orElseThrow();
        assertThat(ready.status()).isEqualTo(ReportStatus.READY);
        assertThat(storage.head(ready.storageBucket(), ready.storageKey())).isPresent();

        jdbcTemplate.update("UPDATE analytics_reports SET expires_at = NOW() - INTERVAL '1 minute' WHERE id = ?",
                reportId);
        var result = reportService.cleanupExpired();
        assertThat(result.expired()).isGreaterThanOrEqualTo(1);
        assertThat(result.removedObjects()).isGreaterThanOrEqualTo(1);

        var expired = reportRepository.findById(reportId).orElseThrow();
        assertThat(expired.status()).isEqualTo(ReportStatus.EXPIRED);
        assertThat(storage.head(expired.storageBucket(), expired.storageKey())).isEmpty();

        ResponseEntity<String> download = getRaw(
                "/api/v1/management/analytics/reports/" + reportId + "/download",
                coordinator.accessToken());
        assertThat(download.getStatusCode()).isEqualTo(HttpStatus.GONE);
        assertThat(download.getBody()).contains("analytics-report-expired");
    }

    private HttpHeaders bearer(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return headers;
    }

    private ResponseEntity<String> post(String path, String accessToken, Object body) {
        HttpHeaders headers = bearer(accessToken);
        headers.setContentType(MediaType.APPLICATION_JSON);
        try {
            String json = objectMapper.writeValueAsString(body);
            return restTemplate.exchange(path, HttpMethod.POST, new HttpEntity<>(json, headers), String.class);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private ResponseEntity<String> getRaw(String path, String accessToken) {
        return restTemplate.exchange(path, HttpMethod.GET,
                new HttpEntity<>(bearer(accessToken)), String.class);
    }

    private UUID createBeach(double lat, double lon, String name) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO beaches (id, name, state_code, boundary)
                VALUES (?, ?, 'BA', ST_Multi(ST_GeomFromText(?, 4326)))
                """, id, name, squareWkt(lat, lon, 0.01));
        return id;
    }

    private UUID createPost(UUID beachId, double lat, double lon, String name) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO lifeguard_posts (id, beach_id, name, location, active, coverage_radius_m)
                VALUES (?, ?, ?, CAST(ST_SetSRID(ST_MakePoint(?, ?), 4326) AS geography), TRUE, 900)
                """, id, beachId, name, lon, lat);
        return id;
    }

    private UUID createSector(UUID beachId, double lat, double lon, String name) {
        String uid = UUID.randomUUID().toString();
        return jdbcTemplate.queryForObject("""
                INSERT INTO beach_sectors (beach_id, external_id, name, geometry, geometry_hash, display_order, active)
                VALUES (
                    ?, ?, ?,
                    ST_Multi(ST_GeomFromText(?, 4326)),
                    ?, 1, TRUE
                )
                RETURNING id
                """,
                UUID.class,
                beachId,
                "test-sector-" + uid,
                name,
                squareWkt(lat, lon, 0.005),
                uid);
    }

    private UUID insertSosCall(
            double lat,
            double lon,
            Instant createdAt,
            Instant ackedAt,
            Instant resolvedAt,
            String status,
            int escalationStep,
            boolean synthetic) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO emergency_calls (
                    client_request_id, latitude, longitude, status,
                    created_at, acknowledged_at, resolved_at, escalation_step, synthetic
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING id
                """,
                UUID.class,
                UUID.randomUUID().toString(),
                lat,
                lon,
                status,
                OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC),
                ackedAt == null ? null : OffsetDateTime.ofInstant(ackedAt, ZoneOffset.UTC),
                resolvedAt == null ? null : OffsetDateTime.ofInstant(resolvedAt, ZoneOffset.UTC),
                escalationStep,
                synthetic);
    }

    private void insertOccurrence(
            UUID emergencyCallId,
            String origin,
            String nature,
            String status,
            String outcomeType,
            String ciospStatus,
            Instant occurredAt,
            UUID beachId,
            UUID sectorId,
            double lat,
            double lon) {
        UUID registeredBy = "SOS_CITIZEN".equals(origin) ? null : lifeguard.userId();
        jdbcTemplate.update("""
                INSERT INTO occurrences (
                    origin, emergency_call_id, nature, status, outcome_type,
                    ciosp_status, occurred_at, location, beach_id, beach_sector_id,
                    registered_by, responder_id
                )
                VALUES (
                    ?, ?, ?, ?, ?,
                    ?, ?, CAST(ST_SetSRID(ST_MakePoint(?, ?), 4326) AS geography), ?, ?,
                    ?, ?
                )
                """,
                origin,
                emergencyCallId,
                nature,
                status,
                outcomeType,
                ciospStatus,
                OffsetDateTime.ofInstant(occurredAt, ZoneOffset.UTC),
                lon,
                lat,
                beachId,
                sectorId,
                registeredBy,
                lifeguard.userId());
    }

    private static String squareWkt(double lat, double lon, double d) {
        return String.format(java.util.Locale.ROOT,
                "POLYGON((%f %f, %f %f, %f %f, %f %f, %f %f))",
                lon - d, lat - d,
                lon + d, lat - d,
                lon + d, lat + d,
                lon - d, lat + d,
                lon - d, lat - d);
    }
}
