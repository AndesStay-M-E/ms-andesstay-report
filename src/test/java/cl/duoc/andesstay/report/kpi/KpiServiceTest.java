package cl.duoc.andesstay.report.kpi;

import cl.duoc.andesstay.report.exception.NonRecoverableMessageException;
import cl.duoc.andesstay.report.kafka.model.ReservationEventPayload;
import cl.duoc.andesstay.report.kpi.dto.KpiResponse;
import cl.duoc.andesstay.report.kpi.dto.TopUnitResponse;
import cl.duoc.andesstay.report.messaging.model.MessageEnvelope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Prueba los cálculos de KPIs con eventos de ejemplo (sin Kafka ni base de datos).
 */
class KpiServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-22T15:30:00Z");

    private ReservationEventRecordRepository eventRepository;
    private ActivityEntryRepository activityRepository;
    private KpiService service;

    @BeforeEach
    void setUp() {
        eventRepository = mock(ReservationEventRecordRepository.class);
        activityRepository = mock(ActivityEntryRepository.class);
        service = new KpiService(eventRepository, activityRepository, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void calculaReservasTiempoDeCicloYOcupacion() {
        when(eventRepository.findAll()).thenReturn(List.of(
                // Reserva 1: está alojada ahora (EN_ESTADIA)
                event(1L, 10L, "CREADA", 120, null),
                event(1L, 10L, "CONFIRMADA", 100, "90000"),
                event(1L, 10L, "CHECKIN_PENDIENTE", 60, null),
                event(1L, 10L, "EN_ESTADIA", 30, null),
                // Reserva 2: ciclo completo en 45 minutos
                event(2L, 20L, "CREADA", 50, null),
                event(2L, 20L, "CONFIRMADA", 40, "100000"),
                event(2L, 20L, "CHECKIN_PENDIENTE", 20, null),
                event(2L, 20L, "EN_ESTADIA", 15, null),
                event(2L, 20L, "CHECKOUT", 5, null),
                // Reserva 3: recién creada
                event(3L, 10L, "CREADA", 10, null)
        ));

        KpiResponse kpis = service.kpis("last24h");

        assertThat(kpis.reservationsCreated()).isEqualTo(3);
        assertThat(kpis.reservationsConfirmed()).isEqualTo(2);
        assertThat(kpis.checkouts()).isEqualTo(1);
        assertThat(kpis.confirmedAmount()).isEqualByComparingTo("190000");
        // (20 + 10) / 2 = 15 minutos para confirmar
        assertThat(kpis.averageConfirmationMinutes()).isEqualTo(15.0);
        // Reserva 2: CREADA -> CHECKOUT = 45 minutos
        assertThat(kpis.averageCycleMinutes()).isEqualTo(45.0);
        assertThat(kpis.activeOccupancy()).isEqualTo(1);
        assertThat(kpis.pendingCheckins()).isZero();
        assertThat(kpis.reservationsByHour()).hasSize(24);
        assertThat(kpis.reservationsByHour().stream().mapToLong(KpiResponse.HourlyCount::count).sum())
                .isEqualTo(3);
    }

    @Test
    void unidadesMasDemandadasOrdenadasDeMayorAMenor() {
        when(eventRepository.findAll()).thenReturn(List.of(
                event(1L, 10L, "CREADA", 120, null),
                event(2L, 20L, "CREADA", 90, null),
                event(3L, 10L, "CREADA", 60, null),
                event(3L, 10L, "CONFIRMADA", 50, "80000")
        ));

        List<TopUnitResponse> top = service.topUnits("last7d", 5);

        assertThat(top).hasSize(2);
        assertThat(top.get(0).accommodationId()).isEqualTo(10L);
        assertThat(top.get(0).reservations()).isEqualTo(2);
    }

    @Test
    void estadoDesconocidoVaDirectoAlDlt() {
        assertThatThrownBy(() -> service.recordReservationEvent(envelope("PAGADA"), 0, 0L))
                .isInstanceOf(NonRecoverableMessageException.class);
    }

    @Test
    void noDuplicaUnEventoRepetido() {
        MessageEnvelope<ReservationEventPayload> envelope = envelope("CONFIRMADA");
        when(eventRepository.existsByEventId(envelope.eventId())).thenReturn(true);

        boolean saved = service.recordReservationEvent(envelope, 1, 7L);

        assertThat(saved).isFalse();
        verify(eventRepository, never()).save(any());
    }

    @Test
    void rangoInvalidoEsRechazado() {
        assertThatThrownBy(() -> service.kpis("ayer"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private ReservationEventRecord event(
            Long reservationId,
            Long accommodationId,
            String status,
            long minutesAgo,
            String amount
    ) {
        ReservationEventRecord record = new ReservationEventRecord();
        record.setEventId(UUID.randomUUID());
        record.setReservationId(reservationId);
        record.setAccommodationId(accommodationId);
        record.setNewStatus(status);
        record.setTotalAmount(amount != null ? new BigDecimal(amount) : null);
        record.setOccurredAt(NOW.minus(minutesAgo, ChronoUnit.MINUTES));
        record.setKafkaPartition(0);
        record.setKafkaOffset(minutesAgo);
        return record;
    }

    private MessageEnvelope<ReservationEventPayload> envelope(String status) {
        return new MessageEnvelope<>(
                "reservation." + status.toLowerCase(),
                UUID.randomUUID(),
                NOW,
                "trace-1",
                "reservation-9",
                new ReservationEventPayload(
                        9L, "cliente@andesstay.cl", 10L,
                        LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3),
                        2, new BigDecimal("180000"),
                        "CREADA", status,
                        "operador@andesstay.cl", "OPERADOR", "190.100.1.10")
        );
    }
}
