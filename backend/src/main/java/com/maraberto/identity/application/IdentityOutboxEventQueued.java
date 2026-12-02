package com.maraberto.identity.application;

import java.util.UUID;

/** Evento interno publicado para disparar o envio imediato após o commit da transação. */
public record IdentityOutboxEventQueued(UUID eventId) {
}
