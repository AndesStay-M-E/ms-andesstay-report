package cl.duoc.andesstay.report.kpi;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ActivityEntryRepository extends JpaRepository<ActivityEntry, Long> {

    boolean existsByEventId(UUID eventId);
}
