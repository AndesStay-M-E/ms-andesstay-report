package cl.duoc.andesstay.report.kafka.model;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Datos de un evento del tópico reservations.events (mismo JSON que
 * ReservationEventPayload de ms-andesstay-reservations).
 *
 * Los estados llegan como texto para no depender del enum del productor.
 */
public record ReservationEventPayload(
        Long reservationId,
        String userEmail,
        Long accommodationId,
        LocalDate checkInDate,
        LocalDate checkOutDate,
        Integer guests,
        BigDecimal totalAmount,
        String previousStatus,
        String newStatus,
        String performedBy,
        String performedRole,
        String sourceIp
) {
}
