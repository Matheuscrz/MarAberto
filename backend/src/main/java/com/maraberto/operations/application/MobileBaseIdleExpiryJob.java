package com.maraberto.operations.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Remove do mapa as bases móveis que ficaram ociosas.
 *
 * <p>A base móvel não pertence ao turno: encerrar o plantão não a desativa
 * (ADR-028). Só que uma base cadastrada em campo e esquecida continuaria
 * aparecendo para o banhista e como destino de plantão indefinidamente. Sem
 * nenhum plantão aberto por mais de {@code mobile-base-idle-timeout} (padrão
 * 24 h), a estrutura é desativada em modo soft delete, com motivo e auditoria.
 *
 * <p>O job é repetido e tolerante a falha: um erro de banco não pode parar o
 * agendador. Reativar continua sendo decisão explícita da coordenação/TI ou de
 * quem está em campo.
 */
@Component
public class MobileBaseIdleExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(MobileBaseIdleExpiryJob.class);

    private final StationService stationService;

    public MobileBaseIdleExpiryJob(StationService stationService) {
        this.stationService = stationService;
    }

    @Scheduled(
            fixedDelayString = "${maraberto.operations.mobile-bases.sweep-interval:PT30M}",
            initialDelayString = "${maraberto.operations.mobile-bases.sweep-initial-delay:PT5M}")
    public void deactivateIdleMobileBases() {
        try {
            int deactivated = stationService.deactivateIdleMobileBases();
            if (deactivated > 0) {
                log.info("Bases móveis desativadas por inatividade: {}", deactivated);
            }
        } catch (RuntimeException cause) {
            log.warn("Falha ao desativar bases móveis inativas: {}",
                    cause.getClass().getSimpleName());
        }
    }
}
