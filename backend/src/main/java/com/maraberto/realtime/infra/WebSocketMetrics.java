package com.maraberto.realtime.infra;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

/**
 * Conexões STOMP abertas no console operacional.
 *
 * <p>O gauge é o tamanho do conjunto de sessões: o
 * {@link SessionDisconnectEvent} pode ser publicado mais de uma vez para a
 * mesma sessão, e o conjunto evita contagem negativa.
 */
@Component
public class WebSocketMetrics {

    private final Set<String> sessions = ConcurrentHashMap.newKeySet();

    public WebSocketMetrics(MeterRegistry registry) {
        Gauge.builder("ws.connections.current", sessions, Set::size)
                .description("Sessões STOMP abertas nesta instância")
                .register(registry);
    }

    @EventListener
    public void onConnected(SessionConnectedEvent event) {
        String sessionId = StompHeaderAccessor.wrap(event.getMessage()).getSessionId();
        if (sessionId != null) {
            sessions.add(sessionId);
        }
    }

    @EventListener
    public void onDisconnect(SessionDisconnectEvent event) {
        if (event.getSessionId() != null) {
            sessions.remove(event.getSessionId());
        }
    }
}
