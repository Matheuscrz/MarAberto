package com.maraberto.beaches.api;

import java.time.Instant;
import java.time.LocalDate;

/** Estado atual da integração meteorológica exibido na área de TI (`/admin`). */
public record AdminWeatherConfigResponse(
        boolean enabled,
        WeatherProviderType provider,
        boolean hasApiKey,
        String maskedApiKey,
        int cacheTtlMinutes,
        int dailyLimit,
        int dailyCallsCount,
        LocalDate quotaDate,
        Instant updatedAt) {}
