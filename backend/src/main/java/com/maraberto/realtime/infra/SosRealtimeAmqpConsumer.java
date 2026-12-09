package com.maraberto.realtime.infra;

import com.maraberto.realtime.api.SosDestinations;
import com.maraberto.shared.observability.CorrelationContext;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

/**
 * Consumidor AMQP que entrega o alerta do SOS na fila pessoal STOMP do operador.
 */
@Component
@ConditionalOnProperty(
        prefix = "maraberto.realtime.rabbit",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public class SosRealtimeAmqpConsumer {

    private final SimpMessagingTemplate messagingTemplate;
    private final SosAmqpRetryHelper retryHelper;

    public SosRealtimeAmqpConsumer(
            SimpMessagingTemplate messagingTemplate,
            SosAmqpRetryHelper retryHelper) {
        this.messagingTemplate = messagingTemplate;
        this.retryHelper = retryHelper;
    }

    @RabbitListener(queues = RabbitSosTopologyConfig.QUEUE_REALTIME, ackMode = "MANUAL")
    public void onMessage(
            SosAmqpMessage message,
            Message rawMessage,
            Channel channel,
            @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        // A correlação viaja na mensagem; o MDC do publicador não atravessa o
        // broker nem a thread do listener (ADR-032).
        try (CorrelationContext.Scope scope = CorrelationContext.scope()
                .put(CorrelationContext.CORRELATION_ID,
                        rawMessage.getMessageProperties().getCorrelationId())
                .put(CorrelationContext.CALL_ID, callId(message))
                .put(CorrelationContext.DISPATCH_ID,
                        rawMessage.getMessageProperties().getMessageId())
                .put(CorrelationContext.STAGE, "amqp_consume")
                .put(CorrelationContext.CATEGORY, "sos")) {
            try {
                messagingTemplate.convertAndSendToUser(
                        message.userId().toString(),
                        SosDestinations.SOS_QUEUE,
                        message.payload());
                channel.basicAck(deliveryTag, false);
            } catch (Exception exception) {
                retryHelper.handleFailure(
                        RabbitSosTopologyConfig.QUEUE_REALTIME,
                        RabbitSosTopologyConfig.QUEUE_REALTIME_DLQ,
                        rawMessage,
                        channel,
                        deliveryTag,
                        exception);
            }
        }
    }

    private static String callId(SosAmqpMessage message) {
        if (message.payload() == null) {
            return null;
        }
        String value = message.payload().path("callId").asText("");
        return value.isBlank() ? null : value;
    }
}
