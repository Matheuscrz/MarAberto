package com.maraberto.occupancy.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Limite de envio de amostras anônimas de ocupação por IP (A-02).
 *
 * <p>Padrão equilibrado para CGNAT/Wi-Fi compartilhado: até 10 amostras por IP
 * a cada 15 minutos, permitindo atingir o quórum {@code k >= 5} de banhistas
 * legítimos na mesma rede sem abrir brecha para flood/Sybil em massa.
 */
@Component
@ConfigurationProperties(prefix = "maraberto.occupancy.rate-limit")
public class OccupancyRateLimitProperties {

    private boolean enabled = true;
    private int capacity = 10;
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
