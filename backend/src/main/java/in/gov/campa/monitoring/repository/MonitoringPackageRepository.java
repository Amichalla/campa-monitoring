package in.gov.campa.monitoring.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.MonitoringPackage;

public interface MonitoringPackageRepository extends JpaRepository<MonitoringPackage, Long> {
    List<MonitoringPackage> findAllByOrderByCycleDescStateNameAscPackageNoAsc();

    List<MonitoringPackage> findByStateNameIgnoreCaseOrderByCycleDescPackageNoAsc(String stateName);

    List<MonitoringPackage> findByEntityUserIdOrderByCycleDescStateNameAscPackageNoAsc(Long entityUserId);

    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true)
    @org.springframework.data.jpa.repository.Query("update MonitoringPackage p set p.entityUserId = ?2 where p.entityUserId = ?1")
    int replaceEntityUser(Long oldUserId, Long newUserId);
}