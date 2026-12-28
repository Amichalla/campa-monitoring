package in.gov.campa.monitoring.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.SelectionSchedule;

public interface SelectionScheduleRepository extends JpaRepository<SelectionSchedule, Long> {
    List<SelectionSchedule> findAllByOrderByCycleDescStateNameAscPackageNoAsc();

    List<SelectionSchedule> findByStatusAndSelectionDateLessThanEqual(SelectionSchedule.Status status, LocalDate date);

    Optional<SelectionSchedule> findByStateIdAndPackageNoAndCycle(Integer stateId, Integer packageNo, String cycle);

    List<SelectionSchedule> findByStateNameIgnoreCaseOrderByCycleDescPackageNoAsc(String stateName);

    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true)
    @org.springframework.data.jpa.repository.Query("update SelectionSchedule s set s.entityUserId = ?2 where s.entityUserId = ?1")
    int replaceEntityUser(Long oldUserId, Long newUserId);
}