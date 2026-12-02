package com.maraberto.identity.application;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Varredura periódica da outbox de e-mails para reenvio em caso de queda do
 * broker RabbitMQ ou falha transitória de SMTP.
 */
@Component
public class IdentityOutboxSweeper {

    private final IdentityOutboxPublisher publisher;

    public IdentityOutboxSweeper(IdentityOutboxPublisher publisher) {
        this.publisher = publisher;
    }

    @Scheduled(
            fixedDelayString = "${maraberto.identity.outbox.sweep-interval:PT10S}",
            initialDelayString = "${maraberto.identity.outbox.sweep-initial-delay:PT15S}")
    public void sweep() {
        publisher.publishPending();
    }
}
