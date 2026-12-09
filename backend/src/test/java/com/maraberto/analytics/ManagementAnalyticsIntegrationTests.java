package com.maraberto.analytics;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maraberto.analytics.infra.OccupancyRollupRepository;
import com.maraberto.identity.application.AuthenticationService;
import com.maraberto.support.EmergencyTestData;
import com.maraberto.support.PostgisIntegrationTest;
import com.maraberto.support.TestOperatorAuth;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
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
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Testes de integração do módulo {@code com.maraberto.analytics} sobre PostgreSQL/PostGIS real.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ManagementAnalyticsIntegrationTests extends PostgisIntegrationTest {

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
    private OccupancyRollupRepository rollupRepository;

    private TestOperatorAuth.Session coordinator;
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
        lifeguard = TestOperatorAuth.registerAndLogin(
                authenticationService, restTemplate, objectMapper, "LIFEGUARD");

        beachA = createBeach(LAT_A, LON_A, "Praia Analytics A");
        postA = createPost(beachA, LAT_A, LON_A, "Posto Analytics A");
        sectorA = createSector(beachA, LAT_A, LON_A, "Setor Norte");

        beachB = createBeach(LAT_B, LON_B, "Praia Analytics B");
        postB = createPost(beachB, LAT_B, LON_B, "Posto Analytics B");
    }

    @AfterEach
    void tearDown() {
        cleanTestState();
    }

    private void cleanTestState() {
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

    @Test
    void lifeguardCannotAccessAnalyticsEndpoints() {
        ResponseEntity<String> response = get("/api/v1/management/analytics/overview", lifeguard.accessToken());
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void computesSosResponseOccurrencesCoverageGapsHeatmapFlagsAndOccupancyCurve() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant twoHoursAgo = now.minus(2, ChronoUnit.HOURS);

        UUID sosAcked = insertSosCall(LAT_A, LON_A, twoHoursAgo, twoHoursAgo.plusSeconds(45),
                twoHoursAgo.plusSeconds(225), "RESOLVED", 0, false);
        insertSosCall(LAT_A + 0.0002, LON_A + 0.0002, twoHoursAgo.plusSeconds(300), null,
                null, "DISPATCHED", 2, false);
        insertSosCall(LAT_A, LON_A, twoHoursAgo.plusSeconds(60), twoHoursAgo.plusSeconds(65),
                twoHoursAgo.plusSeconds(70), "RESOLVED", 0, true);

        insertOccurrence(sosAcked, "SOS_CITIZEN", "RESCUE", "CLOSED", "RESOLVED",
                "REGISTERED", twoHoursAgo.plusSeconds(45), beachA, sectorA, LAT_A, LON_A);
        insertOccurrence(null, "FIELD_ATTENDED", "DROWNING", "OPEN", null,
                "PENDING", twoHoursAgo.plusSeconds(600), beachA, sectorA, LAT_A + 0.0001, LON_A + 0.0001);

        jdbcTemplate.update("""
                INSERT INTO shift_sessions (user_id, post_id, beach_id, started_at, ended_at, last_seen_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                lifeguard.userId(),
                postB,
                beachB,
                OffsetDateTime.ofInstant(twoHoursAgo, ZoneOffset.UTC),
                OffsetDateTime.ofInstant(now, ZoneOffset.UTC),
                OffsetDateTime.ofInstant(now, ZoneOffset.UTC));

        jdbcTemplate.update("""
                INSERT INTO flag_updates (beach_id, sector_id, post_id, flag, set_by, valid_until, created_at)
                VALUES (?, ?, ?, 'RED', ?, ?, ?)
                """,
                beachA,
                sectorA,
                postA,
                lifeguard.userId(),
                OffsetDateTime.ofInstant(now.plus(4, ChronoUnit.HOURS), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(twoHoursAgo, ZoneOffset.UTC));

        Instant sampleTime = now.minus(30, ChronoUnit.MINUTES);
        for (int i = 0; i < 12; i++) {
            jdbcTemplate.update("""
                    INSERT INTO occupancy_samples (beach_id, sector_id, anonymous_token, bucket_start, created_at)
                    VALUES (?, ?, ?, ?, ?)
                    """,
                    beachA,
                    sectorA,
                    "tok-" + beachA + "-" + i,
                    OffsetDateTime.ofInstant(sampleTime.truncatedTo(ChronoUnit.HOURS), ZoneOffset.UTC),
                    OffsetDateTime.ofInstant(sampleTime, ZoneOffset.UTC));
        }
        int rolled = rollupRepository.rollupWindow(now.minus(2, ChronoUnit.HOURS), now);
        assertThat(rolled).isGreaterThanOrEqualTo(2);

        String query = "?from=" + now.minus(4, ChronoUnit.HOURS) + "&to=" + now.plus(1, ChronoUnit.MINUTES);

        ResponseEntity<String> overviewRes = get("/api/v1/management/analytics/overview" + query + "&beachId=" + beachA,
                coordinator.accessToken());
        assertThat(overviewRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(overviewRes.getHeaders().getCacheControl()).contains("no-store");
        JsonNode overview = objectMapper.readTree(overviewRes.getBody());
        assertThat(overview.get("totalSosCalls").asLong()).isEqualTo(2L);
        assertThat(overview.get("ackedSosCalls").asLong()).isEqualTo(1L);
        assertThat(overview.get("unackedSosCalls").asLong()).isEqualTo(1L);
        assertThat(overview.get("escalatedSosCalls").asLong()).isEqualTo(1L);
        assertThat(overview.get("avgSosAckSeconds").asDouble()).isEqualTo(45.0);
        assertThat(overview.get("totalOccurrences").asLong()).isEqualTo(2L);
        assertThat(overview.get("severeOccurrences").asLong()).isEqualTo(2L);
        assertThat(overview.get("ciospPendingOccurrences").asLong()).isEqualTo(1L);

        ResponseEntity<String> sosRes = get("/api/v1/management/analytics/sos-response" + query + "&beachId=" + beachA,
                coordinator.accessToken());
        assertThat(sosRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode sosJson = objectMapper.readTree(sosRes.getBody());
        assertThat(sosJson.get("summary").get("totalCalls").asLong()).isEqualTo(2L);
        assertThat(sosJson.get("summary").get("avgAckSeconds").asDouble()).isEqualTo(45.0);
        assertThat(sosJson.get("summary").get("avgResolutionSeconds").asDouble()).isEqualTo(180.0);

        ResponseEntity<String> occRes = get("/api/v1/management/analytics/occurrences" + query + "&beachId=" + beachA,
                coordinator.accessToken());
        assertThat(occRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode occJson = objectMapper.readTree(occRes.getBody());
        assertThat(occJson.get("total").asLong()).isEqualTo(2L);
        assertThat(occJson.get("byNature")).hasSize(2);

        ResponseEntity<String> gapsRes = get("/api/v1/management/analytics/coverage-gaps" + query,
                coordinator.accessToken());
        assertThat(gapsRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode gapsJson = objectMapper.readTree(gapsRes.getBody());
        JsonNode beaches = gapsJson.get("beaches");
        assertThat(beaches.size()).isGreaterThanOrEqualTo(2);
        JsonNode beachAGap = findByBeachId(beaches, beachA);
        JsonNode beachBGap = findByBeachId(beaches, beachB);
        assertThat(beachAGap).isNotNull();
        assertThat(beachBGap).isNotNull();
        assertThat(beachAGap.get("pressureIndex").asDouble())
                .isGreaterThan(beachBGap.get("pressureIndex").asDouble());
        assertThat(beachBGap.get("shiftHours").asDouble()).isGreaterThanOrEqualTo(1.9);

        ResponseEntity<String> heatRes = get(
                "/api/v1/management/analytics/heatmap" + query + "&beachId=" + beachA + "&layer=OCCURRENCES&cellMeters=200",
                coordinator.accessToken());
        assertThat(heatRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode heatJson = objectMapper.readTree(heatRes.getBody());
        assertThat(heatJson.get("totalEvents").asLong()).isEqualTo(2L);
        assertThat(heatJson.get("cells").size()).isGreaterThanOrEqualTo(1);

        ResponseEntity<String> flagsRes = get("/api/v1/management/analytics/flags-history" + query + "&beachId=" + beachA,
                coordinator.accessToken());
        assertThat(flagsRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode flagsJson = objectMapper.readTree(flagsRes.getBody());
        assertThat(flagsJson.get("totalTrackedHours").asDouble()).isGreaterThanOrEqualTo(1.9);
        assertThat(flagsJson.get("byFlag").get(0).get("flag").asText()).isEqualTo("RED");

        ResponseEntity<String> curveRes = get(
                "/api/v1/management/analytics/occupancy-curve" + query + "&beachId=" + beachA,
                coordinator.accessToken());
        assertThat(curveRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode curveJson = objectMapper.readTree(curveRes.getBody());
        assertThat(curveJson.get("series").size()).isGreaterThanOrEqualTo(1);
        assertThat(curveJson.get("series").get(0).get("dominantLevel").asText()).isEqualTo("MODERATE");
        assertThat(curveJson.get("byHourOfDay").size()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void respectsCoordinatorBeachScope() throws Exception {
        jdbcTemplate.update(
                "INSERT INTO user_beach_scopes (user_id, beach_id) VALUES (?, ?)",
                coordinator.userId(),
                beachB);

        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        insertOccurrence(null, "FIELD_ATTENDED", "RESCUE", "CLOSED", "RESOLVED",
                "REGISTERED", now.minus(30, ChronoUnit.MINUTES), beachA, sectorA, LAT_A, LON_A);

        String query = "?from=" + now.minus(2, ChronoUnit.HOURS) + "&to=" + now.plus(1, ChronoUnit.MINUTES);
        ResponseEntity<String> occRes = get("/api/v1/management/analytics/occurrences" + query,
                coordinator.accessToken());
        assertThat(occRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode occJson = objectMapper.readTree(occRes.getBody());
        assertThat(occJson.get("total").asLong()).isEqualTo(0L);
    }

    @Test
    void returnsProblemDetailForInvalidRange() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        ResponseEntity<String> response = get(
                "/api/v1/management/analytics/overview?from=" + now + "&to=" + now.minus(1, ChronoUnit.HOURS),
                coordinator.accessToken());
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        JsonNode problem = objectMapper.readTree(response.getBody());
        assertThat(problem.get("type").asText()).contains("invalid-analytics-query");
    }

    private ResponseEntity<String> get(String path, String accessToken) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(accessToken);
        return restTemplate.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), String.class);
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

    private static JsonNode findByBeachId(JsonNode array, UUID beachId) {
        String target = beachId.toString();
        for (JsonNode node : array) {
            if (target.equals(node.get("beachId").asText())) {
                return node;
            }
        }
        return null;
    }
}
