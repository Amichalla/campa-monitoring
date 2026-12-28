package in.gov.campa.monitoring.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.PackageSite;

public interface PackageSiteRepository extends JpaRepository<PackageSite, Long> {
    List<PackageSite> findByPackageIdOrderByDivisionNameAscLogframeCodeAscIdAsc(Long packageId);

    List<PackageSite> findByPackageIdIn(Collection<Long> packageIds);

    long countByPackageId(Long packageId);

    List<PackageSite> findByAssignedToIdIn(Collection<Long> userIds);
}
