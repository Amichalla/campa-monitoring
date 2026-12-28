package in.gov.campa.monitoring.repository.apo;

import java.util.List;

import in.gov.campa.monitoring.jpa.apo.PackageGenerationAudit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PackageGenerationAuditRepository extends JpaRepository<PackageGenerationAudit, Long> {
    List<PackageGenerationAudit> findByJobIdOrderByIdAsc(Long jobId);
}
