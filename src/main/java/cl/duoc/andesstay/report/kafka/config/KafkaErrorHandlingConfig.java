package cl.duoc.andesstay.report.kafka.config;

import cl.duoc.andesstay.report.exception.NonRecoverableMessageException;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Manejo de errores de los consumidores Kafka (guía 3.3.3 del curso).
 *
 *  - Error temporal (ej. base de datos ocupada): se reintenta 2 veces
 *    más, esperando 2 s entre intentos (3 intentos en total).
 *  - Error permanente (NonRecoverableMessageException, ej. JSON inválido
 *    o un estado desconocido): NO se reintenta.
 *  - Al agotar los intentos, el mensaje original se publica en el
 *    Dead Letter Topic de ESTE consumidor:
 *        reservations.events -> reservations.events.report.DLT
 *        audit.timeline      -> audit.timeline.report.DLT
 *    en la misma partición, con headers que explican el error.
 *    Así un mensaje malo no bloquea a los que vienen detrás.
 *
 * Spring Boot aplica este bean automáticamente a todos los @KafkaListener.
 */
@Configuration
public class KafkaErrorHandlingConfig {

    private static final Logger log =
            LoggerFactory.getLogger(KafkaErrorHandlingConfig.class);

    @Bean
    public DefaultErrorHandler kafkaErrorHandler(
            KafkaTemplate<String, String> kafkaTemplate,
            @Value("${andesstay.kafka.dead-letter-suffix}") String deadLetterSuffix
    ) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                kafkaTemplate,
                (record, exception) -> {
                    String deadLetterTopic = record.topic() + deadLetterSuffix;
                    Throwable cause = exception.getCause() != null ? exception.getCause() : exception;

                    log.error(
                            "Evento enviado a {} (topic={} partición={} offset={}): {}",
                            deadLetterTopic,
                            record.topic(),
                            record.partition(),
                            record.offset(),
                            cause.getMessage()
                    );

                    return new TopicPartition(deadLetterTopic, record.partition());
                }
        );

        // 2 s entre intentos, 2 reintentos (3 intentos en total).
        DefaultErrorHandler errorHandler =
                new DefaultErrorHandler(recoverer, new FixedBackOff(2000L, 2L));

        errorHandler.addNotRetryableExceptions(NonRecoverableMessageException.class);

        return errorHandler;
    }
}
