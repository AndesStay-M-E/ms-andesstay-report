package cl.duoc.andesstay.report.kpi;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ReservationEventRecordRepository extends JpaRepository<ReservationEventRecord, Long> {

    boolean existsByEventId(UUID eventId);

    /** Último evento consumido desde Kafka (para mostrar partición y offset). */
    Optional<ReservationEventRecord> findTopByOrderByIdDesc();
}
