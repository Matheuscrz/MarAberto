package com.maraberto.emergency.application;

import java.time.Duration;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Parâmetros do limite de chamados do SOS anônimo (RN05).
 *
 * <p>O limite existe contra abuso, nunca contra a vítima: o token bucket
 * recarrega de forma contínua ({@code window / capacity}; no padrão de 3
 * chamados por 10 minutos, 1 ficha nova a cada ~200 s). Em redes móveis sob
 * CGNAT, vários banhistas podem compartilhar o mesmo IP público; instalações
 * de alto fluxo podem ajustar {@code capacity} via {@code SOS_RATE_LIMIT_CAPACITY}.
 * Reenvios idempotentes com o mesmo {@code clientRequestId} nunca consomem ficha.
 * Desligar o limite só é aceitável em teste.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "maraberto.emergency.rate-limit")
public class SosRateLimitProperties {

    /** Liga o limite; em teste pode ser desligado para não interferir. */
    private boolean enabled = true;

    /** Chamados permitidos por janela (RN05: três por dez minutos). */
    private int capacity = 3;

    /** Janela de recarga das fichas. */
    private Duration window = Duration.ofMinutes(10);
}
