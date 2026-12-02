package com.maraberto.identity.api;

/**
 * Porta de saída de e-mails transacionais do módulo {@code identity},
 * implementada pelo módulo {@code realtime} (RabbitMQ Stream ou fallback direto).
 */
public interface EmailDispatchPort {

    /** Indica se o envio de e-mail está habilitado na instalação. */
    boolean isEnabled();

    /** Despacha a mensagem para o transporte configurado. */
    void dispatch(EmailDispatchMessage message);
}
