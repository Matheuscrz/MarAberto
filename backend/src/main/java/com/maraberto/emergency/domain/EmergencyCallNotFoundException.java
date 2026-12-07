package com.maraberto.emergency.domain;

/**
 * Chamado de emergência não encontrado para o {@code clientRequestId} informado.
 */
public class EmergencyCallNotFoundException extends RuntimeException {

    public EmergencyCallNotFoundException() {
        super("Chamado de emergência não encontrado.");
    }
}
