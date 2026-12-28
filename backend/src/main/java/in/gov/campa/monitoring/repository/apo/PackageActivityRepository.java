package in.gov.campa.monitoring.repository.apo;

import in.gov.campa.monitoring.jpa.apo.PackageActivity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PackageActivityRepository extends JpaRepository<PackageActivity, Long> {
    long countByPackageId(Long packageId);
}
