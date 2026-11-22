package cl.duoc.andesstay.report.kpi;

import cl.duoc.andesstay.report.exception.NonRecoverableMessageException;
import cl.duoc.andesstay.report.kafka.model.ReservationEventPayload;
import cl.duoc.andesstay.report.kafka.model.TimelineEntryPayload;
import cl.duoc.andesstay.report.kpi.dto.ActivityResponse;
import cl.duoc.andesstay.report.kpi.dto.KpiResponse;
import cl.duoc.andesstay.report.kpi.dto.TopUnitResponse;
import cl.duoc.andesstay.report.messaging.model.MessageEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * KPIs en tiempo (casi) real a partir de los eventos de Kafka.
 *
 *  - recordReservationEvent(): lo llama el consumidor de reservations.events.
 *  - recordActivity():         lo llama el consumidor de audit.timeline.
 *  - kpis(), topUnits(), latestActivity(): los usa la API REST (rol ADMIN).
 *
 * Los cálculos se hacen con la copia local de los eventos, así la
 * reportería nunca llama ni bloquea al microservicio de reservas.
 */
@Service
@Transactional
public class KpiService {

    private static final Logger log =
            LoggerFactory.getLogger(KpiService.class);

    /** Estados válidos de una reserva. */
    static final Set<String> VALID_STATUSES = Set.of(
            "CREADA", "CONFIRMADA", "CHECKIN_PENDIENTE", "EN_ESTADIA", "CHECKOUT", "CANCELADA");

    /** Rangos aceptados por la API: ?range=last24h | last7d | last30d */
    private static final Map<String, Duration> RANGES = Map.of(
            "last24h", Duration.ofHours(24),
            "last7d", Duration.ofDays(7),
            "last30d", Duration.ofDays(30)
    );

    static final int MAX_LIMIT = 50;

    private final ReservationEventRecordRepository eventRepository;
    private final ActivityEntryRepository activityRepository;
    private final Clock clock;

    @Autowired
    public KpiService(
            ReservationEventRecordRepository eventRepository,
            ActivityEntryRepository activityRepository
    ) {
        this(eventRepository, activityRepository, Clock.systemUTC());
    }

    KpiService(
            ReservationEventRecordRepository eventRepository,
            ActivityEntryRepository activityRepository,
            Clock clock
    ) {
        this.eventRepository = eventRepository;
        this.activityRepository = activityRepository;
        this.clock = clock;
    }

    /* =================== ESCRITURA (desde Kafka) =================== */

    /**
     * Guarda un evento de reservations.events. Si ya se había guardado
     * (mismo eventId), no lo duplica y devuelve false.
     *
     * Datos inválidos -> NonRecoverableMessageException (va directo al DLT).
     */
    public boolean recordReservationEvent(
            MessageEnvelope<ReservationEventPayload> envelope,
            int partition,
            long offset
    ) {
        ReservationEventPayload payload = envelope.requirePayload();

        if (envelope.eventId() == null) {
            throw new NonRecoverableMessageException("El evento no trae eventId");
        }

        if (payload.reservationId() == null || payload.newStatus() == null) {
            throw new NonRecoverableMessageException("Evento sin reserva o sin estado nuevo");
        }

        if (!VALID_STATUSES.contains(payload.newStatus())) {
            throw new NonRecoverableMessageException("Estado de reserva desconocido: " + payload.newStatus());
        }

        if (eventRepository.existsByEventId(envelope.eventId())) {
            log.warn("Evento {} ya estaba registrado: no se duplica", envelope.reference());
            return false;
        }

        ReservationEventRecord record = new ReservationEventRecord();
        record.setEventId(envelope.eventId());
        record.setEventType(envelope.type());
        record.setReservationId(payload.reservationId());
        record.setAccommodationId(payload.accommodationId());
        record.setPreviousStatus(payload.previousStatus());
        record.setNewStatus(payload.newStatus());
        record.setTotalAmount(payload.totalAmount());
        record.setOccurredAt(envelope.timestamp());
        record.setKafkaPartition(partition);
        record.setKafkaOffset(offset);

        eventRepository.save(record);

        log.info(
                "KPI actualizado: reserva={} {} -> {} (partición={} offset={})",
                payload.reservationId(),
                payload.previousStatus() != null ? payload.previousStatus() : "(nueva)",
                payload.newStatus(),
                partition,
                offset
        );
        return true;
    }

    /**
     * Guarda una acción de audit.timeline (quién / qué / cuándo / desde dónde).
     */
    public boolean recordActivity(
            MessageEnvelope<TimelineEntryPayload> envelope,
            int partition,
            long offset
    ) {
        TimelineEntryPayload payload = envelope.requirePayload();

        if (envelope.eventId() == null || payload.reservationId() == null || payload.action() == null) {
            throw new NonRecoverableMessageException("Registro de timeline incompleto");
        }

        if (activityRepository.existsByEventId(envelope.eventId())) {
            log.warn("Actividad {} ya estaba registrada: no se duplica", envelope.reference());
            return false;
        }

        ActivityEntry entry = new ActivityEntry();
        entry.setEventId(envelope.eventId());
        entry.setReservationId(payload.reservationId());
        entry.setAction(payload.action());
        entry.setPreviousStatus(payload.previousStatus());
        entry.setDescription(payload.description());
        entry.setPerformedBy(payload.performedBy());
        entry.setPerformedRole(payload.performedRole());
        entry.setSourceIp(payload.sourceIp());
        entry.setOccurredAt(payload.occurredAt());
        entry.setKafkaPartition(partition);
        entry.setKafkaOffset(offset);

        activityRepository.save(entry);

        log.info(
                "Actividad: {} ({}) {} la reserva {} desde {}",
                payload.performedBy(),
                payload.performedRole(),
                payload.action(),
                payload.reservationId(),
                payload.sourceIp()
        );
        return true;
    }

    /* ======================= CONSULTAS (API) ======================= */

    @Transactional(readOnly = true)
    public KpiResponse kpis(String range) {
        Duration window = parseRange(range);
        Instant now = Instant.now(clock);
        Instant from = now.minus(window);

        List<ReservationEventRecord> all = eventRepository.findAll();

        List<ReservationEventRecord> inRange = all.stream()
                .filter(event -> !event.getOccurredAt().isBefore(from))
                .toList();

        BigDecimal confirmedAmount = inRange.stream()
                .filter(event -> "CONFIRMADA".equals(event.getNewStatus()))
                .map(ReservationEventRecord::getTotalAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // Todos los eventos agrupados por reserva (para tiempos y estado actual).
        Map<Long, List<ReservationEventRecord>> byReservation = all.stream()
                .collect(Collectors.groupingBy(ReservationEventRecord::getReservationId));

        // Estado actual de cada reserva = el de su último evento.
        Map<Long, String> currentStatus = byReservation.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> latest(entry.getValue()).getNewStatus()
                ));

        return new KpiResponse(
                range,
                from,
                now,
                countStatus(inRange, "CREADA"),
                countStatus(inRange, "CONFIRMADA"),
                countStatus(inRange, "CANCELADA"),
                countStatus(inRange, "CHECKOUT"),
                confirmedAmount,
                averageMinutes(byReservation, "CREADA", "CONFIRMADA", from),
                averageMinutes(byReservation, "CREADA", "CHECKOUT", from),
                currentStatus.values().stream().filter("EN_ESTADIA"::equals).count(),
                currentStatus.values().stream().filter("CHECKIN_PENDIENTE"::equals).count(),
                reservationsByHour(all, now),
                streamStatus(all.size())
        );
    }

    /**
     * Unidades más demandadas: alojamientos con más reservas creadas en el rango.
     */
    @Transactional(readOnly = true)
    public List<TopUnitResponse> topUnits(String range, int limit) {
        validateLimit(limit);
        Instant from = Instant.now(clock).minus(parseRange(range));

        Map<Long, Long> reservationsPerUnit = eventRepository.findAll().stream()
                .filter(event -> "CREADA".equals(event.getNewStatus()))
                .filter(event -> event.getAccommodationId() != null)
                .filter(event -> !event.getOccurredAt().isBefore(from))
                .collect(Collectors.groupingBy(
                        ReservationEventRecord::getAccommodationId,
                        Collectors.counting()
                ));

        return reservationsPerUnit.entrySet().stream()
                .sorted(Map.Entry.<Long, Long>comparingByValue().reversed())
                .limit(limit)
                .map(entry -> new TopUnitResponse(entry.getKey(), entry.getValue()))
                .toList();
    }

    /**
     * Últimas acciones de audit.timeline, de la más reciente a la más antigua.
     */
    @Transactional(readOnly = true)
    public List<ActivityResponse> latestActivity(int limit) {
        validateLimit(limit);

        return activityRepository.findAll(
                        PageRequest.of(0, limit, Sort.by(Sort.Direction.DESC, "occurredAt", "id")))
                .stream()
                .map(ActivityResponse::from)
                .toList();
    }

    /* ======================= MÉTODOS DE APOYO ======================= */

    private Duration parseRange(String range) {
        Duration window = range == null ? null : RANGES.get(range);
        if (window == null) {
            throw new IllegalArgumentException(
                    "Rango inválido: " + range + ". Valores permitidos: last24h, last7d, last30d");
        }
        return window;
    }

    private void validateLimit(int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("El límite debe estar entre 1 y " + MAX_LIMIT);
        }
    }

    private long countStatus(List<ReservationEventRecord> events, String status) {
        return events.stream()
                .filter(event -> status.equals(event.getNewStatus()))
                .count();
    }

    /** Último evento de una reserva (por fecha y, si empatan, por id). */
    private ReservationEventRecord latest(List<ReservationEventRecord> events) {
        return events.stream()
                .max(Comparator.comparing(ReservationEventRecord::getOccurredAt)
                        .thenComparing(ReservationEventRecord::getId))
                .orElseThrow();
    }

    /** Primer momento en que la reserva llegó a un estado. */
    private Optional<Instant> firstTime(List<ReservationEventRecord> events, String status) {
        return events.stream()
                .filter(event -> status.equals(event.getNewStatus()))
                .map(ReservationEventRecord::getOccurredAt)
                .min(Comparator.naturalOrder());
    }

    /**
     * Promedio en minutos entre dos estados (ej. CREADA -> CHECKOUT),
     * contando solo las reservas que llegaron al estado final dentro del rango.
     */
    private Double averageMinutes(
            Map<Long, List<ReservationEventRecord>> byReservation,
            String fromStatus,
            String toStatus,
            Instant rangeStart
    ) {
        List<Double> minutes = new ArrayList<>();

        for (List<ReservationEventRecord> events : byReservation.values()) {
            Optional<Instant> start = firstTime(events, fromStatus);
            Optional<Instant> end = firstTime(events, toStatus);

            if (start.isPresent() && end.isPresent()
                    && !end.get().isBefore(rangeStart)
                    && !end.get().isBefore(start.get())) {
                minutes.add(Duration.between(start.get(), end.get()).toSeconds() / 60.0);
            }
        }

        if (minutes.isEmpty()) {
            return null;
        }

        double average = minutes.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        return Math.round(average * 10) / 10.0;
    }

    /** Reservas creadas en cada una de las últimas 24 horas (24 barras). */
    private List<KpiResponse.HourlyCount> reservationsByHour(
            List<ReservationEventRecord> events,
            Instant now
    ) {
        Instant currentHour = now.truncatedTo(ChronoUnit.HOURS);
        Instant firstHour = currentHour.minus(23, ChronoUnit.HOURS);

        Map<Instant, Long> perHour = events.stream()
                .filter(event -> "CREADA".equals(event.getNewStatus()))
                .filter(event -> !event.getOccurredAt().isBefore(firstHour))
                .collect(Collectors.groupingBy(
                        event -> event.getOccurredAt().truncatedTo(ChronoUnit.HOURS),
                        Collectors.counting()
                ));

        List<KpiResponse.HourlyCount> result = new ArrayList<>();
        for (Instant hour = firstHour; !hour.isAfter(currentHour); hour = hour.plus(1, ChronoUnit.HOURS)) {
            result.add(new KpiResponse.HourlyCount(hour, perHour.getOrDefault(hour, 0L)));
        }
        return result;
    }

    private KpiResponse.StreamStatus streamStatus(long eventsConsumed) {
        return eventRepository.findTopByOrderByIdDesc()
                .map(last -> new KpiResponse.StreamStatus(
                        eventsConsumed,
                        last.getOccurredAt(),
                        last.getReceivedAt(),
                        last.getKafkaPartition(),
                        last.getKafkaOffset()))
                .orElse(new KpiResponse.StreamStatus(eventsConsumed, null, null, null, null));
    }
}
