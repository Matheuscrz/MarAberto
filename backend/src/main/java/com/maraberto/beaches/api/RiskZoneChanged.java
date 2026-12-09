package com.maraberto.beaches.api;

import java.util.UUID;

/**
 * Evento interno publicado quando uma zona de risco é criada, editada,
 * confirmada, ativada/desativada ou excluída, acionando o refresh concorrente
 * de {@code public_risk_zones_mv} após o commit.
 */
public record RiskZoneChanged(UUID riskZoneId) {
}
