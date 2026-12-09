package com.maraberto.analytics.domain;

/** Camada espacial disponível para geração de mapa de calor (RF16). */
public enum HeatmapLayer {
    /** Ocorrências registradas com localização (opcionalmente filtradas por natureza). */
    OCCURRENCES,
    /** Todos os chamados SOS reais (excluindo sintéticos). */
    SOS_CALLS,
    /** Chamados SOS sem aceite ou que precisaram de escalonamento (gargalos de cobertura). */
    SOS_GAPS,
    /** Sinalizações lançadas fora de praias mapeadas (demanda de mapeamento/cobertura). */
    UNMAPPED_SIGNALS,
    /** Zonas de risco críticas ativas (permanentes ou semipermanentes). */
    RISK_ZONES
}
