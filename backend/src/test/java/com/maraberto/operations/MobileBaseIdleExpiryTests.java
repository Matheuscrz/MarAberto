package com.maraberto.operations;

import static org.assertj.core.api.Assertions.assertThat;

import com.maraberto.operations.application.StationService;
import com.maraberto.support.EmergencyTestData;
import com.maraberto.support.PostgisIntegrationTest;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Expiração automática de bases móveis ociosas (ADR-033).
 *
 * <p>A base móvel tem ciclo próprio e continua ativa ao encerrar o turno, mas
 * não pode ficar no mapa para sempre depois que a equipe vai embora. Sem
 * nenhum plantão aberto pelo prazo configurado, o job desativa a estrutura em
 * modo soft delete, preservando plantões e ocorrências.
 */
@SpringBootTest
class MobileBaseIdleExpiryTests extends PostgisIntegrationTest {

    private static final double LATITUDE = -18.5100;
    private static final double LONGITUDE = -54.1100;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private StationService stationService;

    @Test
    void deactivatesBaseWithoutAnyShiftAfterTheIdleTimeout() {
        UUID baseId = EmergencyTestData.createMobileBase(
                jdbcTemplate, LATITUDE, LONGITUDE, 500);
        ageBase(baseId, 25);

        int deactivated = stationService.deactivateIdleMobileBases();

        assertThat(deactivated).isPositive();
        Map<String, Object> base = jdbcTemplate.queryForMap(
                "SELECT active, deactivated_at, status_note FROM mobile_bases WHERE id = ?",
                baseId);
        assertThat(base.get("active")).isEqualTo(false);
        assertThat(base.get("deactivated_at")).isNotNull();
        assertThat((String) base.get("status_note"))
                .contains("Desativada automaticamente")
                .contains("24 h");
    }

    @Test
    void keepsBaseWithAnOpenShiftEvenAfterTheTimeout() {
        UUID operatorId = EmergencyTestData.createOperator(jdbcTemplate, "LIFEGUARD");
        UUID baseId = EmergencyTestData.createMobileBase(
                jdbcTemplate, LATITUDE, LONGITUDE, 500);
        EmergencyTestData.openMobileShift(
                jdbcTemplate, operatorId, baseId, LATITUDE, LONGITUDE);
        ageBase(baseId, 25);

        stationService.deactivateIdleMobileBases();

        assertThat(jdbcTemplate.queryForObject(
                "SELECT active FROM mobile_bases WHERE id = ?", Boolean.class, baseId))
                .as("a base em uso não pode ser expirada")
                .isTrue();
    }

    @Test
    void keepsBaseWhoseLastShiftEndedRecently() {
        UUID operatorId = EmergencyTestData.createOperator(jdbcTemplate, "LIFEGUARD");
        UUID baseId = EmergencyTestData.createMobileBase(
                jdbcTemplate, LATITUDE, LONGITUDE, 500);
        createClosedShift(operatorId, baseId, Instant.now().minusSeconds(3600));
        // A estrutura em si é antiga; o uso recente é o que mantém a base viva.
        ageBase(baseId, 25);

        stationService.deactivateIdleMobileBases();

        assertThat(jdbcTemplate.queryForObject(
                "SELECT active FROM mobile_bases WHERE id = ?", Boolean.class, baseId))
                .as("o prazo conta a partir do fim do último plantão")
                .isTrue();
    }

    @Test
    void deactivatesBaseWhoseLastShiftEndedBeforeTheTimeout() {
        UUID operatorId = EmergencyTestData.createOperator(jdbcTemplate, "LIFEGUARD");
        UUID baseId = EmergencyTestData.createMobileBase(
                jdbcTemplate, LATITUDE, LONGITUDE, 500);
        createClosedShift(operatorId, baseId, Instant.now().minusSeconds(25 * 3600));
        ageBase(baseId, 30);

        int deactivated = stationService.deactivateIdleMobileBases();

        assertThat(deactivated).isPositive();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT active FROM mobile_bases WHERE id = ?", Boolean.class, baseId))
                .isFalse();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT deactivated_at FROM mobile_bases WHERE id = ?", Instant.class, baseId))
                .isNotNull();
    }

    @Test
    void keepsRecentlyUpdatedBaseEvenIfTheLastShiftIsOld() {
        UUID operatorId = EmergencyTestData.createOperator(jdbcTemplate, "LIFEGUARD");
        UUID baseId = EmergencyTestData.createMobileBase(
                jdbcTemplate, LATITUDE, LONGITUDE, 500);
        createClosedShift(operatorId, baseId, Instant.now().minusSeconds(30 * 3600));
        // Reposicionar/reativar atualiza updated_at e reinicia o prazo.

        stationService.deactivateIdleMobileBases();

        assertThat(jdbcTemplate.queryForObject(
                "SELECT active FROM mobile_bases WHERE id = ?", Boolean.class, baseId))
                .isTrue();
    }

    private void ageBase(UUID baseId, int hours) {
        jdbcTemplate.update("""
                UPDATE mobile_bases
                SET created_at = NOW() - make_interval(hours => ?),
                    updated_at = NOW() - make_interval(hours => ?)
                WHERE id = ?
                """, hours, hours, baseId);
    }

    private void createClosedShift(UUID userId, UUID baseId, Instant endedAt) {
        java.sql.Timestamp ended = java.sql.Timestamp.from(endedAt);
        java.sql.Timestamp started = java.sql.Timestamp.from(endedAt.minusSeconds(3600));
        jdbcTemplate.update("""
                INSERT INTO shift_sessions
                    (id, user_id, mobile_base_id, started_at, last_seen_at,
                     ended_at, ended_reason)
                VALUES (?, ?, ?, ?, ?, ?, 'MANUAL')
                """,
                UUID.randomUUID(), userId, baseId, started, ended, ended);
    }
}
