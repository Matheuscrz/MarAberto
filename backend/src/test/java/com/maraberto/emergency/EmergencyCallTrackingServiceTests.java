package com.maraberto.emergency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.maraberto.emergency.application.EmergencyCallTrackingService;
import com.maraberto.emergency.domain.EmergencyCall;
import com.maraberto.emergency.domain.EmergencyCallNotFoundException;
import com.maraberto.emergency.domain.EmergencyCallStatus;
import com.maraberto.emergency.infra.EmergencyCallRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class EmergencyCallTrackingServiceTests {

    private EmergencyCallRepository repository;
    private EmergencyCallTrackingService service;

    @BeforeEach
    void setUp() {
        repository = mock(EmergencyCallRepository.class);
        service = new EmergencyCallTrackingService(repository);
    }

    @Test
    void returnsCallWhenClientRequestIdExists() {
        EmergencyCall call = openCall(120.0, Instant.now());
        when(repository.findByClientRequestId(call.getClientRequestId())).thenReturn(Optional.of(call));

        EmergencyCall found = service.getByClientRequestId(call.getClientRequestId());

        assertThat(found.getId()).isEqualTo(call.getId());
        assertThat(found.getStatus()).isEqualTo(EmergencyCallStatus.DISPATCHED);
    }

    @Test
    void throwsNotFoundWhenClientRequestIdDoesNotExist() {
        String id = UUID.randomUUID().toString();
        when(repository.findByClientRequestId(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getByClientRequestId(id))
                .isInstanceOf(EmergencyCallNotFoundException.class);
    }

    @Test
    void refinesLocationWhenNewFixIsMoreAccurate() {
        EmergencyCall call = openCall(150.0, Instant.now());
        when(repository.findByClientRequestId(call.getClientRequestId())).thenReturn(Optional.of(call));
        when(repository.save(any(EmergencyCall.class))).thenAnswer(inv -> inv.getArgument(0));

        EmergencyCall updated = service.refineLocation(call.getClientRequestId(), -10.95, -37.05, 8.0);

        assertThat(updated.getLatitude()).isEqualTo(-10.95);
        assertThat(updated.getLongitude()).isEqualTo(-37.05);
        assertThat(updated.getAccuracyMeters()).isEqualTo(8.0);
        verify(repository).save(call);
    }

    @Test
    void ignoresWorseRecentFixWithoutError() {
        EmergencyCall call = openCall(8.0, Instant.now());
        when(repository.findByClientRequestId(call.getClientRequestId())).thenReturn(Optional.of(call));

        EmergencyCall result = service.refineLocation(call.getClientRequestId(), -10.99, -37.09, 80.0);

        assertThat(result.getLatitude()).isEqualTo(-10.94);
        assertThat(result.getAccuracyMeters()).isEqualTo(8.0);
        verify(repository, never()).save(any());
    }

    @Test
    void acceptsNewFixWhenPreviousFixIsOlderThan15Seconds() {
        EmergencyCall call = openCall(10.0, Instant.now().minusSeconds(20));
        when(repository.findByClientRequestId(call.getClientRequestId())).thenReturn(Optional.of(call));
        when(repository.save(any(EmergencyCall.class))).thenAnswer(inv -> inv.getArgument(0));

        EmergencyCall updated = service.refineLocation(call.getClientRequestId(), -10.96, -37.06, 15.0);

        assertThat(updated.getLatitude()).isEqualTo(-10.96);
        verify(repository).save(call);
    }

    @Test
    void doesNotModifyClosedCall() {
        EmergencyCall call = openCall(50.0, Instant.now().minusSeconds(30));
        call.setStatus(EmergencyCallStatus.RESOLVED);
        when(repository.findByClientRequestId(call.getClientRequestId())).thenReturn(Optional.of(call));

        EmergencyCall result = service.refineLocation(call.getClientRequestId(), -10.96, -37.06, 5.0);

        assertThat(result.getStatus()).isEqualTo(EmergencyCallStatus.RESOLVED);
        assertThat(result.getLatitude()).isEqualTo(-10.94);
        verify(repository, never()).save(any());
    }

    private static EmergencyCall openCall(Double accuracyMeters, Instant updatedAt) {
        EmergencyCall call = new EmergencyCall();
        call.setId(UUID.randomUUID());
        call.setClientRequestId(UUID.randomUUID().toString());
        call.setLatitude(-10.94);
        call.setLongitude(-37.04);
        call.setAccuracyMeters(accuracyMeters);
        call.setStatus(EmergencyCallStatus.DISPATCHED);
        call.setUpdatedAt(updatedAt);
        return call;
    }
}
