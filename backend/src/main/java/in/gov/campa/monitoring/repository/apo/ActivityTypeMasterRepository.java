package in.gov.campa.monitoring.repository.apo;

import java.util.Optional;

import in.gov.campa.monitoring.jpa.apo.ActivityTypeMaster;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ActivityTypeMasterRepository extends JpaRepository<ActivityTypeMaster, Long> {
    Optional<ActivityTypeMaster> findByNormalizedName(String normalizedName);
}
