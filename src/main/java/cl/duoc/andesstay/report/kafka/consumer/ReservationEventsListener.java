package cl.duoc.andesstay.report.kafka.consumer;

import cl.duoc.andesstay.report.kafka.model.ReservationEventPayload;
import cl.duoc.andesstay.report.kpi.KpiService;
import cl.duoc.andesstay.report.messaging.model.MessageEnvelope;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;

/**
 * Consumidor del tópico reservations.events  (consumer group: andesstay-report-kpis).
 *
 * Con concurrency = 3 (application.yaml) se crean 3 consumidores en este
 * microservicio y Kafka le asigna UNA partición a cada uno: así se
 * procesan las 3 particiones en paralelo. Se ve en Kafka UI -> Consumers.
 *
 * Kafka guarda el offset que ya leyó el grupo: si el servicio se apaga,
 * al volver sigue desde donde quedó (los eventos pendientes son el "lag").
 */
@Component
public class ReservationEventsListener {

    private static final Logger log =
            LoggerFactory.getLogger(ReservationEventsListener.class);

    private static final TypeReference<MessageEnvelope<ReservationEventPayload>> EVENT_TYPE =
            new TypeReference<MessageEnvelope<ReservationEventPayload>>() {
            };

    private final KpiService kpiService;
    private final KafkaJsonReader reader;
    private final long processingDelayMs;

    public ReservationEventsListener(
            KpiService kpiService,
            KafkaJsonReader reader,
            @Value("${andesstay.kafka.processing-delay-ms:0}") long processingDelayMs
    ) {
        this.kpiService = kpiService;
        this.reader = reader;
        this.processingDelayMs = processingDelayMs;
    }

    @KafkaListener(
            id = "report-kpis",
            topics = "${andesstay.kafka.topics.reservation-events}",
            groupId = "${andesstay.kafka.groups.kpis}"
    )
    public void onReservationEvent(ConsumerRecord<String, String> record) {
        log.info(
                "Kafka <- topic={} partición={} offset={} key={}",
                record.topic(),
                record.partition(),
                record.offset(),
                record.key()
        );

        simulateSlowProcessing();

        MessageEnvelope<ReservationEventPayload> envelope = reader.read(record.value(), EVENT_TYPE);
        kpiService.recordReservationEvent(envelope, record.partition(), record.offset());
    }

    /**
     * Retardo opcional (andesstay.kafka.processing-delay-ms) para provocar
     * consumer lag en una demostración, como en la guía 3.3.2 del curso.
     */
    private void simulateSlowProcessing() {
        if (processingDelayMs <= 0) {
            return;
        }

        try {
            Thread.sleep(processingDelayMs);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
