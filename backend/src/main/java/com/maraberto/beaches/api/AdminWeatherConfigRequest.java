package com.maraberto.beaches.api;

import com.maraberto.shared.security.sanitization.Sanitized;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Payload de atualização da configuração climática na área de TI (`/admin`). */
public record AdminWeatherConfigRequest(
        boolean enabled,
        @NotNull WeatherProviderType provider,
        @Sanitized @Size(max = 256) String apiKey,
        @Min(15) @Max(720) int cacheTtlMinutes,
        @Min(10) @Max(10000) int dailyLimit) {}
