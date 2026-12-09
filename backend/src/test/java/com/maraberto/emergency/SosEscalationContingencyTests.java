package com.maraberto.emergency;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.maraberto.emergency.application.SosDispatchNotifier;
import com.maraberto.emergency.application.SosEscalationPolicy;
import com.maraberto.emergency.application.SosEscalationService;
import com.maraberto.emergency.application.SosMetrics;
import com.maraberto.emergency.infra.EmergencyDispatchRepository;
import com.maraberto.identity.api.OperatorDirectory;
import com.maraberto.operations.api.EligibleRespondersPort;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

class SosEscalationContingencyTests {

    @Test
    @SuppressWarnings("unchecked")
    void reschedulesContingencyInsteadOfFinishingWhenNoCoordinatorIsActive() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        EligibleRespondersPort eligible = mock(EligibleRespondersPort.class);
        EmergencyDispatchRepository dispatchRepo = mock(EmergencyDispatchRepository.class);
        OperatorDirectory directory = mock(OperatorDirectory.class);
        SosDispatchNotifier notifier = mock(SosDispatchNotifier.class);
        SosEscalationPolicy policy = new SosEscalationPolicy("5000", Duration.ofSeconds(20));

        UUID callId = UUID.randomUUID();
        when(jdbc.query(any(String.class), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenAnswer(inv -> {
                    RowMapper<?> mapper = inv.getArgument(2);
                    java.sql.ResultSet rs = mock(java.sql.ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(callId);
                    when(rs.getDouble("latitude")).thenReturn(-10.94);
                    when(rs.getDouble("longitude")).thenReturn(-37.04);
                    when(rs.getInt("escalation_step")).thenReturn(1);
                    return List.of(mapper.mapRow(rs, 0));
                });
        when(dispatchRepo.findNotifiedUserIds(callId)).thenReturn(List.of());
        when(directory.activeCoordinationUserIds()).thenReturn(List.of());

        SosEscalationService service = new SosEscalationService(
                jdbc, eligible, dispatchRepo, directory, notifier, policy,
                mock(SosMetrics.class), 20);
        service.escalateDueCalls();

        verify(jdbc).update(contains("next_escalation_at = :nextAt"), any(MapSqlParameterSource.class));
        verify(jdbc, never()).update(contains("next_escalation_at = NULL"), any(MapSqlParameterSource.class));
    }
}
