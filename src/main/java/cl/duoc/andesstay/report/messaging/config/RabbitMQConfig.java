package cl.duoc.andesstay.report.messaging.config;

import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Topología RabbitMQ del consumidor (la declara al iniciar).
 *
 *  cmd.direct --(voucher.gen)--+
 *                                +--> q.cmd.voucher --(rechazo)--> cmd.dead.dlx --> q.cmd.voucher.dlq
 *  cmd.topic  --(voucher.*)-------+
 *
 * Los argumentos de la cola deben ser idénticos a los declarados por
 * ms-andesstay-reservations; si no, RabbitMQ rechaza la declaración.
 * Los nombres reales se leen desde application.yaml.
 */
@Configuration
@EnableConfigurationProperties(MessagingProperties.class)
public class RabbitMQConfig {

    private final MessagingProperties properties;

    public RabbitMQConfig(MessagingProperties properties) {
        this.properties = properties;
    }

    @Bean
    public DirectExchange directExchange() {
        return ExchangeBuilder
                .directExchange(properties.exchanges().direct())
                .durable(true)
                .build();
    }

    @Bean
    public TopicExchange topicExchange() {
        return ExchangeBuilder
                .topicExchange(properties.exchanges().topic())
                .durable(true)
                .build();
    }

    /** Dead Letter Exchange: recibe los mensajes rechazados (NACK sin requeue). */
    @Bean
    public DirectExchange deadLetterExchange() {
        return ExchangeBuilder
                .directExchange(properties.exchanges().deadLetter())
                .durable(true)
                .build();
    }

    /**
     * Cola principal + DLQ + sus 3 bindings (direct, topic y DLX).
     */
    @Bean
    public Declarables consumerTopology() {
        MessagingProperties.Route route = properties.route();

        Queue queue = QueueBuilder
                .durable(route.queue())
                .deadLetterExchange(properties.exchanges().deadLetter())
                .deadLetterRoutingKey(route.deadLetterQueue())
                .build();

        Queue deadLetterQueue = QueueBuilder
                .durable(route.deadLetterQueue())
                .build();

        return new Declarables(
                queue,
                deadLetterQueue,
                BindingBuilder.bind(queue).to(directExchange()).with(route.directKey()),
                BindingBuilder.bind(queue).to(topicExchange()).with(route.topicPattern()),
                BindingBuilder.bind(deadLetterQueue).to(deadLetterExchange()).with(route.deadLetterQueue())
        );
    }

    /**
     * Convierte el JSON al tipo del parámetro del @RabbitListener,
     * ignorando el header __TypeId__ que trae la clase del productor
     * (esa clase no existe en este microservicio).
     */
    @Bean
    public JacksonJsonMessageConverter jsonMessageConverter() {
        JacksonJsonMessageConverter converter = new JacksonJsonMessageConverter();
        converter.setAlwaysConvertToInferredType(true);
        return converter;
    }
}
