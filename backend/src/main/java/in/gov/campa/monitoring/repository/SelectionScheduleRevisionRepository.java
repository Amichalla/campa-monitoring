package in.gov.campa.monitoring.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.SelectionScheduleRevision;

public interface SelectionScheduleRevisionRepository extends JpaRepository<SelectionScheduleRevision, Long> {
    List<SelectionScheduleRevision> findByScheduleIdOrderByChangedAtDesc(Long scheduleId);
}
