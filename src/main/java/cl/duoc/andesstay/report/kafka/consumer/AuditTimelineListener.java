package cl.duoc.andesstay.report.kafka.consumer;

import cl.duoc.andesstay.report.kafka.model.TimelineEntryPayload;
import cl.duoc.andesstay.report.kpi.KpiService;
import cl.duoc.andesstay.report.messaging.model.MessageEnvelope;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;

/**
 * Consumidor del tópico audit.timeline  (consumer group: andesstay-report-activity).
 *
 * audit.timeline lo produce ms-andesstay-audit después de registrar cada
 * evento: quién hizo qué, cuándo y desde dónde. Aquí se guarda para el
 * panel "Actividad en vivo" de la reportería.
 */
@Component
public class AuditTimelineListener {

    private static final Logger log =
            LoggerFactory.getLogger(AuditTimelineListener.class);

    private static final TypeReference<MessageEnvelope<TimelineEntryPayload>> ENTRY_TYPE =
            new TypeReference<MessageEnvelope<TimelineEntryPayload>>() {
            };

    private final KpiService kpiService;
    private final KafkaJsonReader reader;

    public AuditTimelineListener(KpiService kpiService, KafkaJsonReader reader) {
        this.kpiService = kpiService;
        this.reader = reader;
    }

    @KafkaListener(
            id = "report-activity",
            topics = "${andesstay.kafka.topics.audit-timeline}",
            groupId = "${andesstay.kafka.groups.activity}"
    )
    public void onTimelineEntry(ConsumerRecord<String, String> record) {
        log.info(
                "Kafka <- topic={} partición={} offset={} key={}",
                record.topic(),
                record.partition(),
                record.offset(),
                record.key()
        );

        MessageEnvelope<TimelineEntryPayload> envelope = reader.read(record.value(), ENTRY_TYPE);
        kpiService.recordActivity(envelope, record.partition(), record.offset());
    }
}
