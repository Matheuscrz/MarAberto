package com.maraberto.occupancy.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Limite de envio de amostras anônimas de ocupação por IP (A-02).
 *
 * <p>Padrão conservador: no máximo 3 amostras por IP a cada 15 minutos,
 * abaixo do quórum {@code k >= 5} para impedir que um único IP fabrique tokens
 * e manipule a faixa de lotação de uma praia.
 */
@Component
@ConfigurationProperties(prefix = "maraberto.occupancy.rate-limit")
public class OccupancyRateLimitProperties {

    private boolean enabled = true;
    private int capacity = 3;
    private Duration window = Duration.ofMinutes(15);

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getCapacity() {
        return capacity;
    }

    public void setCapacity(int capacity) {
        this.capacity = capacity;
    }

    public Duration getWindow() {
        return window;
    }

    public void setWindow(Duration window) {
        this.window = window;
    }
}
