package in.gov.campa.monitoring.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.Activity;

public interface ActivityRepository extends JpaRepository<Activity, Long> {
    Optional<Activity> findByCode(String code);

    List<Activity> findByActiveTrueOrderByCategoryAscGroupNameAscNameAsc();
}
