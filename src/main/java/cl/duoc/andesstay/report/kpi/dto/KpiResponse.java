package cl.duoc.andesstay.report.kpi.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Panel de KPIs calculado con los eventos de Kafka (reservations.events).
 *
 * reservationsByHour: siempre 24 barras (últimas 24 horas), aunque la hora no tenga reservas.
 * averageConfirmationMinutes: promedio CREADA -> CONFIRMADA (null si no hay datos).
 * averageCycleMinutes:        promedio CREADA -> CHECKOUT, el "tiempo de ciclo" (null si no hay datos).
 * activeOccupancy:            reservas cuyo último estado es EN_ESTADIA (unidades ocupadas ahora).
 * pendingCheckins:            reservas cuyo último estado es CHECKIN_PENDIENTE (llegadas por atender).
 * stream:                     estado del consumo desde Kafka (cuántos eventos y el último offset).
 */
public record KpiResponse(
        String range,
        Instant from,
        Instant to,
        long reservationsCreated,
        long reservationsConfirmed,
        long reservationsCancelled,
        long checkouts,
        BigDecimal confirmedAmount,
        Double averageConfirmationMinutes,
        Double averageCycleMinutes,
        long activeOccupancy,
        long pendingCheckins,
        List<HourlyCount> reservationsByHour,
        StreamStatus stream
) {

    public record HourlyCount(
            Instant hour,
            long count
    ) {
    }

    public record StreamStatus(
            long eventsConsumed,
            Instant lastEventAt,
            Instant lastReceivedAt,
            Integer lastPartition,
            Long lastOffset
    ) {
    }
}
