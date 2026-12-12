package com.maraberto.beaches.application;

import com.maraberto.beaches.api.WeatherProviderType;

/** Porta de saída para provedores externos de meteorologia (ADR-004). */
public interface WeatherProviderPort {

    WeatherProviderType providerType();

    WeatherSnapshot fetch(double latitude, double longitude, String apiKey);
}
