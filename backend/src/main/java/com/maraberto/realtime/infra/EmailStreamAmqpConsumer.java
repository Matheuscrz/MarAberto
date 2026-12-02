package com.maraberto.realtime.infra;

import com.maraberto.identity.api.EmailDispatchMessage;
import com.maraberto.realtime.infra.mail.SmtpEmailSender;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/**
 * Consumidor da stream {@code s.identity.email} que efetua o envio SMTP.
 */
@Component
@ConditionalOnProperty(
        prefix = "maraberto.realtime.rabbit",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public class EmailStreamAmqpConsumer {

    private static final Logger log = LoggerFactory.getLogger(EmailStreamAmqpConsumer.class);

    private final SmtpEmailSender smtpEmailSender;

    public EmailStreamAmqpConsumer(SmtpEmailSender smtpEmailSender) {
        this.smtpEmailSender = smtpEmailSender;
    }

    @RabbitListener(
            queues = RabbitEmailTopologyConfig.STREAM_EMAIL,
            containerFactory = "emailStreamListenerContainerFactory")
    public void onMessage(
            EmailDispatchMessage payload,
            Channel channel,
            @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        try {
            smtpEmailSender.send(payload);
            channel.basicAck(deliveryTag, false);
        } catch (RuntimeException exception) {
            log.warn("Erro ao entregar e-mail da stream (eventId={}): {}",
                    payload.eventId(), exception.getMessage());
            channel.basicAck(deliveryTag, false);
        }
    }
}
