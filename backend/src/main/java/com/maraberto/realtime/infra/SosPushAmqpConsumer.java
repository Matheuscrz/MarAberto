package com.maraberto.realtime.infra;

import com.rabbitmq.client.Channel;
import com.maraberto.shared.observability.CorrelationContext;
import java.io.IOException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.messaging.handler.annotation.Header;

/**
 * Consumidor AMQP isolado para envio de notificações push (Web Push VAPID e FCM).
 */
@Component
@ConditionalOnProperty(
        prefix = "maraberto.realtime.rabbit",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public class SosPushAmqpConsumer {

    private final SosPushDispatcher pushDispatcher;
    private final SosAmqpRetryHelper retryHelper;

    public SosPushAmqpConsumer(
            SosPushDispatcher pushDispatcher,
            SosAmqpRetryHelper retryHelper) {
        this.pushDispatcher = pushDispatcher;
        this.retryHelper = retryHelper;
    }

    @RabbitListener(queues = RabbitSosTopologyConfig.QUEUE_PUSH, ackMode = "MANUAL")
    public void onMessage(
            SosAmqpMessage message,
            Message rawMessage,
            Channel channel,
            @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        try (CorrelationContext.Scope scope = CorrelationContext.scope()
                .put(CorrelationContext.CORRELATION_ID,
                        rawMessage.getMessageProperties().getCorrelationId())
                .put(CorrelationContext.CALL_ID, callId(message))
                .put(CorrelationContext.DISPATCH_ID,
                        rawMessage.getMessageProperties().getMessageId())
                .put(CorrelationContext.STAGE, "amqp_consume")
                .put(CorrelationContext.CATEGORY, "sos")) {
            try {
                pushDispatcher.dispatch(message.userId(), message.payload());
                channel.basicAck(deliveryTag, false);
            } catch (Exception exception) {
                retryHelper.handleFailure(
                        RabbitSosTopologyConfig.QUEUE_PUSH,
                        RabbitSosTopologyConfig.QUEUE_PUSH_DLQ,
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
