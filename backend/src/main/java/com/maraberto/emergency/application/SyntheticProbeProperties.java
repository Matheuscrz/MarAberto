package com.maraberto.emergency.application;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Propriedades da sonda sintética isolada de SOS (ADR-032).
 */
@ConfigurationProperties(prefix = "maraberto.observability.synthetic-probe")
public record SyntheticProbeProperties(
        boolean enabled,
        Duration interval,
        Duration timeout,
        boolean requireAck,
        List<UUID> recipientUserIds,
        double latitude,
        double longitude,
        Duration retention) {

    public SyntheticProbeProperties {
        interval = interval == null ? Duration.ofMinutes(1) : interval;
        timeout = timeout == null ? Duration.ofSeconds(10) : timeout;
        recipientUserIds = recipientUserIds == null ? List.of() : List.copyOf(recipientUserIds);
        retention = retention == null ? Duration.ofDays(1) : retention;
    }
}
