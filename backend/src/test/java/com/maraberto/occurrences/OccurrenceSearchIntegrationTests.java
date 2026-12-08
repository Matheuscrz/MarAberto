package com.maraberto.occurrences;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maraberto.identity.application.AuthenticationService;
import com.maraberto.support.PostgisIntegrationTest;
import com.maraberto.support.TestOperatorAuth;
import java.net.URI;
import java.util.UUID;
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
 * Busca tolerante a acentuação e erros de digitação em ocorrências (pg_trgm + unaccent).
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "maraberto.emergency.outbox.sweep-initial-delay=PT1H",
                "maraberto.dispatch.max-recipients=3"
        })
class OccurrenceSearchIntegrationTests extends PostgisIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private AuthenticationService authenticationService;

    @Test
    void searchesOccurrencesIgnoringAccentsAndTypos() throws Exception {
        UUID beachId = UUID.randomUUID();
        UUID sectorId = UUID.randomUUID();
        String suffix = beachId.toString().substring(0, 6);

        jdbcTemplate.update("""
                INSERT INTO beaches (id, external_id, state_code, kind, name, municipality, boundary, active)
                VALUES (?, ?, 'SE', 'BEACH', ?, 'São Cristóvão',
                        ST_Buffer(ST_SetSRID(ST_MakePoint(-37.450, -11.450), 4326), 0.002), true)
                """, beachId, "occ-search-b-" + suffix, "Praia São José " + suffix);

        jdbcTemplate.update("""
                INSERT INTO beach_sectors (id, beach_id, external_id, name, display_order, geometry, geometry_hash, active)
                VALUES (?, ?, ?, 'Setor Correnteza Norte', 1,
                        ST_Buffer(ST_SetSRID(ST_MakePoint(-37.450, -11.450), 4326), 0.001), ?, true)
                """, sectorId, beachId, "occ-search-s-" + suffix, "hash-" + suffix);

        TestOperatorAuth.Session guard = TestOperatorAuth.registerAndLogin(
                authenticationService, restTemplate, objectMapper, "COORDINATOR");

        String body = """
                {
                  "clientRequestId": "%s",
                  "origin": "CBM_193",
                  "nature": "RESCUE",
                  "occurredAt": "2026-11-20T14:00:00Z",
                  "beachId": "%s",
                  "sectorId": "%s",
                  "referenceText": "Próximo ao Quiosque Beira Mar",
                  "summary": "Resgate realizado com sucesso.",
                  "externalProtocol": "CIOSP-2026-9988"
                }
                """.formatted(UUID.randomUUID(), beachId, sectorId);

        ResponseEntity<String> created = restTemplate.exchange(
                "/api/v1/occurrences",
                HttpMethod.POST,
                new HttpEntity<>(body, jsonHeaders(guard.accessToken())),
                String.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode createdNode = objectMapper.readTree(created.getBody())
                .get("detail").get("occurrence");
        String occId = createdNode.get("id").asText();
        long occNumber = createdNode.get("number").asLong();

        // 1. Busca por praia sem acento e com typo: "sao jse" -> "Praia São José ..."
        JsonNode byBeachTypo = searchOccurrences(guard.accessToken(), "sao%20jse");
        assertThat(extractIds(byBeachTypo)).contains(occId);

        // 2. Busca por referência sem acento e com typo: "quiosqe beira"
        JsonNode byRefTypo = searchOccurrences(guard.accessToken(), "quiosqe%20beira");
        assertThat(extractIds(byRefTypo)).contains(occId);

        // 3. Busca por setor com typo: "correnteza nrte"
        JsonNode bySectorTypo = searchOccurrences(guard.accessToken(), "correnteza%20nrte");
        assertThat(extractIds(bySectorTypo)).contains(occId);

        // 4. Busca pelo número da ocorrência
        JsonNode byNumber = searchOccurrences(guard.accessToken(), String.valueOf(occNumber));
        assertThat(extractIds(byNumber)).contains(occId);
    }

    private JsonNode searchOccurrences(String token, String q) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        ResponseEntity<String> response = restTemplate.exchange(
                URI.create("/api/v1/occurrences?q=" + q),
                HttpMethod.GET,
                new HttpEntity<>(headers),
                String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return objectMapper.readTree(response.getBody());
    }

    private static java.util.List<String> extractIds(JsonNode page) {
        java.util.List<String> ids = new java.util.ArrayList<>();
        for (JsonNode item : page.get("items")) {
            ids.add(item.get("id").asText());
        }
        return ids;
    }

    private static HttpHeaders jsonHeaders(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }
}
