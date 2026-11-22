package cl.duoc.andesstay.report.kafka.model;

import java.time.Instant;

/**
 * Registro del tópico audit.timeline (lo publica ms-andesstay-audit):
 * quién hizo qué, cuándo y desde dónde.
 *
 * origin indica de qué partición/offset de reservations.events salió.
 */
public record TimelineEntryPayload(
        Long reservationId,
        String action,
        String previousStatus,
        String description,
        String performedBy,
        String performedRole,
        String sourceIp,
        Instant occurredAt,
        String origin
) {
}
