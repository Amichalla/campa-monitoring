package in.gov.campa.monitoring.repository.apo;

import java.util.List;

import in.gov.campa.monitoring.jpa.apo.ApoPackage;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ApoPackageRepository extends JpaRepository<ApoPackage, Long> {
    List<ApoPackage> findByGenerationJobIdOrderByPackageTypeAsc(Long generationJobId);

    List<ApoPackage> findByStateIdAndReferenceFinancialYearOrderByIdDesc(Integer stateId, String referenceFinancialYear);

    List<ApoPackage> findByStateIdOrderByIdDesc(Integer stateId);
}
