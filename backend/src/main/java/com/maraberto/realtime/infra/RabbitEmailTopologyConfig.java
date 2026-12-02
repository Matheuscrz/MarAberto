package com.maraberto.realtime.infra;

import java.util.Map;
import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Topologia RabbitMQ Stream (semelhante a um tópico append-only estilo Kafka)
 * para despacho assíncrono e resiliente de e-mails transacionais.
 */
@Configuration
@ConditionalOnProperty(
        prefix = "maraberto.realtime.rabbit",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public class RabbitEmailTopologyConfig {

    public static final String EXCHANGE_IDENTITY = "maraberto.identity";
    public static final String ROUTING_KEY_EMAIL = "identity.email.send";
    public static final String STREAM_EMAIL = "s.identity.email";

    @Bean
    TopicExchange identityExchange() {
        return new TopicExchange(EXCHANGE_IDENTITY, true, false);
    }

    @Bean
    Queue emailStream() {
        return QueueBuilder.durable(STREAM_EMAIL)
                .withArgument("x-queue-type", "stream")
                .withArgument("x-max-age", "7D")
                .build();
    }

    @Bean
    Binding emailStreamBinding(Queue emailStream, TopicExchange identityExchange) {
        return BindingBuilder.bind(emailStream).to(identityExchange).with(ROUTING_KEY_EMAIL);
    }

    @Bean
    SimpleRabbitListenerContainerFactory emailStreamListenerContainerFactory(
            ConnectionFactory connectionFactory,
            MessageConverter rabbitMessageConverter) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setMessageConverter(rabbitMessageConverter);
        factory.setAcknowledgeMode(AcknowledgeMode.MANUAL);
        // RabbitMQ Streams via AMQP 0.9.1 exigem prefetch explícito (> 0) e offset inicial.
        factory.setPrefetchCount(10);
        factory.setContainerCustomizer(container ->
                container.setConsumerArguments(Map.of("x-stream-offset", "next")));
        factory.setDefaultRequeueRejected(false);
        return factory;
    }
}
