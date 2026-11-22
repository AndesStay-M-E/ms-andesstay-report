package cl.duoc.andesstay.report.kpi.dto;

import cl.duoc.andesstay.report.kpi.ActivityEntry;

import java.time.Instant;

/**
 * Una acción registrada en audit.timeline: quién, qué, cuándo y desde dónde,
 * más la partición y el offset de Kafka de donde se leyó.
 */
public record ActivityResponse(
        Long reservationId,
        String action,
        String previousStatus,
        String description,
        String performedBy,
        String performedRole,
        String sourceIp,
        Instant occurredAt,
        Integer partition,
        Long offset
) {

    public static ActivityResponse from(ActivityEntry entry) {
        return new ActivityResponse(
                entry.getReservationId(),
                entry.getAction(),
                entry.getPreviousStatus(),
                entry.getDescription(),
                entry.getPerformedBy(),
                entry.getPerformedRole(),
                entry.getSourceIp(),
                entry.getOccurredAt(),
                entry.getKafkaPartition(),
                entry.getKafkaOffset()
        );
    }
}
