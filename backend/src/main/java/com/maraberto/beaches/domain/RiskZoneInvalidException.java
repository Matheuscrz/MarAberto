package com.maraberto.beaches.domain;

/** Zona de risco com dados inválidos (geometria, validade ou persistência). */
public class RiskZoneInvalidException extends RuntimeException {

    public RiskZoneInvalidException(String message) {
        super(message);
    }
}
