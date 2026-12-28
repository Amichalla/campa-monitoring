package in.gov.campa.monitoring.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.MonitoringEntity;

public interface MonitoringEntityRepository extends JpaRepository<MonitoringEntity, Long> {
    List<MonitoringEntity> findAllByOrderByNameAsc();

    Optional<MonitoringEntity> findByNameIgnoreCase(String name);
}
