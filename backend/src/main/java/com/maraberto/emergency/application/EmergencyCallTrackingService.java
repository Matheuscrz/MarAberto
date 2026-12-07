package com.maraberto.emergency.application;

import com.maraberto.emergency.domain.EmergencyCall;
import com.maraberto.emergency.domain.EmergencyCallNotFoundException;
import com.maraberto.emergency.domain.EmergencyCallStatus;
import com.maraberto.emergency.infra.EmergencyCallRepository;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Acompanhamento e refinamento de posição do SOS pela vítima usando o
 * {@code clientRequestId} (UUID v4) como capability sem conta (ADR-001).
 */
@Service
public class EmergencyCallTrackingService {

    /**
     * Se a posição anterior tem mais de 15 s, aceita atualização mesmo que a
     * precisão nominal seja semelhante (a vítima pode estar à deriva ou em
     * deslocamento na faixa de areia).
     */
    private static final Duration STALE_FIX_THRESHOLD = Duration.ofSeconds(15);

    private final EmergencyCallRepository callRepository;

    public EmergencyCallTrackingService(EmergencyCallRepository callRepository) {
        this.callRepository = callRepository;
    }

    @Transactional(readOnly = true)
    public EmergencyCall getByClientRequestId(String clientRequestId) {
        return callRepository.findByClientRequestId(clientRequestId)
                .orElseThrow(EmergencyCallNotFoundException::new);
    }

    /**
     * Refina a posição do SOS enquanto o chamado estiver aberto
     * ({@code DISPATCHED} ou {@code ACKNOWLEDGED}).
     *
     * <p>Chamados já encerrados/cancelados são devolvidos sem erro para manter
     * o cliente idempotente.
     */
    @Transactional
    public EmergencyCall refineLocation(
            String clientRequestId,
            double latitude,
            double longitude,
            Double accuracyMeters) {
        EmergencyCall call = callRepository.findByClientRequestId(clientRequestId)
                .orElseThrow(EmergencyCallNotFoundException::new);

        if (call.getStatus() == EmergencyCallStatus.RESOLVED
                || call.getStatus() == EmergencyCallStatus.CANCELLED
                || call.getStatus() == EmergencyCallStatus.FALSE_ALARM) {
            return call;
        }

        if (shouldReplacePosition(call, accuracyMeters)) {
            call.setLatitude(latitude);
            call.setLongitude(longitude);
            call.setAccuracyMeters(accuracyMeters);
            call.setUpdatedAt(Instant.now());
            return callRepository.save(call);
        }
        return call;
    }

    private boolean shouldReplacePosition(EmergencyCall call, Double newAccuracy) {
        Double currentAccuracy = call.getAccuracyMeters();
        if (currentAccuracy == null) {
            return true;
        }
        if (newAccuracy != null && newAccuracy < currentAccuracy) {
            return true;
        }
        Instant updatedAt = call.getUpdatedAt();
        return updatedAt != null
                && Duration.between(updatedAt, Instant.now()).compareTo(STALE_FIX_THRESHOLD) >= 0;
    }
}
