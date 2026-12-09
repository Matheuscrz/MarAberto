package com.maraberto.emergency.application;

import com.maraberto.emergency.domain.EmergencyCall;
import com.maraberto.emergency.infra.EmergencyCallRepository;
import com.maraberto.shared.observability.CorrelationContext;
import io.swagger.v3.oas.annotations.media.Schema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Criação idempotente do SOS.
 *
 * <p>A RN05/ADR-018 exige que o mesmo {@code clientRequestId} nunca gere dois
 * chamados. A busca antes de criar cobre o caso comum; a corrida entre dois
 * pedidos simultâneos é decidida pela constraint única de
 * {@code emergency_calls.client_request_id}. Quando a violação acontece, o
 * chamado que venceu é devolvido em vez de virar erro 500 para o banhista.
 *
 * <p>Não é transacional de propósito: a gravação acontece em
 * {@link EmergencyCallRegistrar}, e a leitura de recuperação precisa rodar depois
 * do rollback da tentativa perdedora.
 */
@Service
public class CreateEmergencyCallService {

    private static final Logger log = LoggerFactory.getLogger(CreateEmergencyCallService.class);

    private final EmergencyCallRepository callRepository;
    private final EmergencyCallRegistrar registrar;
    private final SosRateLimiter rateLimiter;
    private final SosMetrics sosMetrics;

    public CreateEmergencyCallService(
            EmergencyCallRepository callRepository,
            EmergencyCallRegistrar registrar,
            SosRateLimiter rateLimiter,
            SosMetrics sosMetrics) {
        this.callRepository = callRepository;
        this.registrar = registrar;
        this.rateLimiter = rateLimiter;
        this.sosMetrics = sosMetrics;
    }

    public EmergencyCall create(CreateEmergencyCallCommand command) {
        EmergencyCall existing = callRepository
                .findByClientRequestId(command.clientRequestId())
                .orElse(null);
        if (existing != null) {
            // Reenvio do mesmo pedido não é um chamado novo: não consome ficha
            // do limite (uma rede instável não pode bloquear a vítima).
            try (CorrelationContext.Scope scope = CorrelationContext.scope()
                    .put(CorrelationContext.CORRELATION_ID, existing.getCorrelationId())
                    .put(CorrelationContext.CALL_ID, existing.getId().toString())
                    .put(CorrelationContext.STAGE, "create")
                    .put(CorrelationContext.CATEGORY, "sos")
                    .put(CorrelationContext.OUTCOME, "idempotent_hit")) {
                log.info("SOS {} reenviado de forma idempotente", existing.getId());
            }
            return existing;
        }
        rateLimiter.check(command.clientAddress());
        try {
            EmergencyCall created = registrar.register(command);
            // Só o chamado novo conta: o reenvio idempotente e a corrida
            // perdida devolvem o chamado existente (ADR-032).
            sosMetrics.callCreated();
            return created;
        } catch (DataIntegrityViolationException exception) {
            return callRepository.findByClientRequestId(command.clientRequestId())
                    .orElseThrow(() -> exception);
        }
    }

    @Schema(name = "CreateEmergencyCallCommand", description = "Comando interno para criação idempotente de um SOS")
    public record CreateEmergencyCallCommand(
            String clientRequestId,
            double latitude,
            double longitude,
            Double accuracyMeters,
            String clientAddress) {
    }
}
