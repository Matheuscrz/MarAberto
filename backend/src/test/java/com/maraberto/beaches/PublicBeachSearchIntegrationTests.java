package com.maraberto.beaches;

import static com.maraberto.support.KmlFixtures.feature;
import static com.maraberto.support.KmlFixtures.kml;
import static org.assertj.core.api.Assertions.assertThat;

import com.maraberto.beaches.api.PublicSearchHit;
import com.maraberto.beaches.api.PublicSearchResponse;
import com.maraberto.beaches.api.SearchResultKind;
import com.maraberto.beaches.application.BathingAreaImportService;
import com.maraberto.beaches.application.BathingAreaImportService.ImportCommand;
import com.maraberto.beaches.application.ImportMode;
import com.maraberto.support.PostgisIntegrationTest;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Busca pública tolerante a acentuação e erros de digitação (ADR-014, RF37).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PublicBeachSearchIntegrationTests extends PostgisIntegrationTest {

    private static final String PREFIX = "se-areas-banho:";

    @Autowired
    private BathingAreaImportService importService;

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    @AfterEach
    void cleanImportedMap() {
        jdbcTemplate.update("DELETE FROM beach_sectors WHERE external_id LIKE ?", PREFIX + "%");
        jdbcTemplate.update("DELETE FROM import_batches WHERE state_code = 'SE'");
        jdbcTemplate.update("DELETE FROM beaches WHERE external_id LIKE ?", PREFIX + "%");
    }

    @Test
    void findsBeachesAndSectorsIgnoringAccentsAndTypos() {
        importFile(kml(
                feature("1", "Praia dos Artistas", "Passarela do Caranguejo", "Aracaju", "SE", -37.040, -10.975),
                feature("2", "Lagoa São Cristóvão", "Setor Histórico", "São Cristóvão", "SE", -37.205, -11.015),
                feature("3", "Praia do Mosqueiro", "Orla Sul", "Aracaju", "SE", -37.145, -11.125)));

        // Typo clássico da ADR-014: "prais dos artitas" -> Praia dos Artistas
        PublicSearchResponse artists = search("/api/v1/beaches/search?q=prais%20dos%20artitas");
        assertThat(artists.results()).isNotEmpty();
        assertThat(artists.results().getFirst().title()).isEqualTo("Praia dos Artistas");
        assertThat(artists.results().getFirst().kind()).isEqualTo(SearchResultKind.BEACH);

        // Sem acento e com erro de digitação: "sao cristvao" -> Lagoa São Cristóvão
        PublicSearchResponse lagoon = search("/api/v1/beaches/search?q=sao%20cristvao");
        assertThat(lagoon.results()).extracting(PublicSearchHit::title)
                .contains("Lagoa São Cristóvão");

        // Busca por setor com typo: "pasarela carangejo" -> Passarela do Caranguejo
        PublicSearchResponse sector = search("/api/v1/beaches/search?q=pasarela%20carangejo");
        assertThat(sector.results()).isNotEmpty();
        PublicSearchHit sectorHit = sector.results().stream()
                .filter(hit -> hit.kind() == SearchResultKind.SECTOR)
                .findFirst()
                .orElseThrow();
        assertThat(sectorHit.title()).isEqualTo("Passarela do Caranguejo");
        assertThat(sectorHit.sectorId()).isNotNull();
        assertThat(sectorHit.beachId()).isNotNull();

        // Prefixo curto (< 3 caracteres)
        PublicSearchResponse prefix = search("/api/v1/beaches/search?q=mo");
        assertThat(prefix.results()).extracting(PublicSearchHit::title)
                .contains("Praia do Mosqueiro");

        // Com coordenadas, devolve distância calculada
        PublicSearchResponse withCoords = search(
                "/api/v1/beaches/search?q=mosqueiro&lat=-11.125&lon=-37.145");
        assertThat(withCoords.results()).isNotEmpty();
        assertThat(withCoords.results().getFirst().distanceMeters()).isNotNull();
        assertThat(withCoords.results().getFirst().distanceMeters()).isLessThan(1000L);
    }

    private PublicSearchResponse search(String url) {
        ResponseEntity<PublicSearchResponse> response =
                restTemplate.getForEntity(URI.create(url), PublicSearchResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        return response.getBody();
    }

    private void importFile(String kmlXml) {
        importService.importKml(new ImportCommand(
                kmlXml.getBytes(StandardCharsets.UTF_8),
                "search-test.kml",
                "SE",
                false,
                ImportMode.UPSERT,
                null));
    }
}
