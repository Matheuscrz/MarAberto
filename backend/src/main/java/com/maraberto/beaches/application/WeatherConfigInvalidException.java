package com.maraberto.beaches.application;

/** Erro de validação ao configurar a integração climática na área de TI. */
public class WeatherConfigInvalidException extends RuntimeException {
    public WeatherConfigInvalidException(String message) {
        super(message);
    }
}
