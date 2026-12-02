package com.maraberto.realtime.infra;

import com.maraberto.identity.api.EmailDispatchMessage;
import com.maraberto.identity.api.EmailDispatchPort;
import com.maraberto.realtime.infra.mail.SmtpEmailSender;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Despachante AMQP que publica eventos de e-mail na stream do RabbitMQ com
 * publisher confirms. Caso o broker esteja indisponível, lança exceção para
 * que a Transactional Outbox mantenha o evento {@code PENDING} no PostgreSQL.
 */
@Component
@ConditionalOnProperty(
        prefix = "maraberto.realtime.rabbit",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public class AmqpEmailDispatcher implements EmailDispatchPort {

    private final RabbitTemplate rabbitTemplate;
    private final SmtpEmailSender smtpEmailSender;
    private final long confirmTimeoutMs;

    public AmqpEmailDispatcher(
            RabbitTemplate rabbitTemplate,
            SmtpEmailSender smtpEmailSender,
            @Value("${maraberto.realtime.rabbit.confirm-timeout-ms:5000}") long confirmTimeoutMs) {
        this.rabbitTemplate = rabbitTemplate;
        this.smtpEmailSender = smtpEmailSender;
        this.confirmTimeoutMs = confirmTimeoutMs;
    }

    @Override
    public boolean isEnabled() {
        return smtpEmailSender.isEnabled();
    }

    @Override
    public void dispatch(EmailDispatchMessage payload) {
        String correlationId = payload.eventId() != null
                ? payload.eventId().toString()
                : UUID.randomUUID().toString();
        CorrelationData correlationData = new CorrelationData(correlationId);
        rabbitTemplate.convertAndSend(
                RabbitEmailTopologyConfig.EXCHANGE_IDENTITY,
                RabbitEmailTopologyConfig.ROUTING_KEY_EMAIL,
                payload,
                message -> {
                    message.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                    message.getMessageProperties().setCorrelationId(correlationId);
                    return message;
                },
                correlationData);

        try {
            CorrelationData.Confirm confirm =
                    correlationData.getFuture().get(confirmTimeoutMs, TimeUnit.MILLISECONDS);
            if (confirm == null || !confirm.isAck()) {
                throw new IllegalStateException(
                        "Broker RabbitMQ rejeitou publicação de e-mail: "
                                + (confirm == null ? "confirm nulo" : confirm.getReason()));
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrompido aguardando confirm do RabbitMQ", exception);
        } catch (ExecutionException | TimeoutException exception) {
            throw new IllegalStateException("Falha/timeout no publisher confirm do RabbitMQ", exception);
        }
    }
}
