package in.gov.campa.monitoring.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.PackageEvent;

public interface PackageEventRepository extends JpaRepository<PackageEvent, Long> {
    List<PackageEvent> findByPackageIdOrderByAtDesc(Long packageId);

    List<PackageEvent> findByScheduleIdOrderByAtDesc(Long scheduleId);
}
