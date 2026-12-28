package in.gov.campa.monitoring.repository.apo;

import java.util.List;
import java.util.Optional;

import in.gov.campa.monitoring.jpa.apo.PackageGenerationJob;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PackageGenerationJobRepository extends JpaRepository<PackageGenerationJob, Long> {
    Optional<PackageGenerationJob> findByIdempotencyKey(String idempotencyKey);

    Optional<PackageGenerationJob> findByClientRequestKey(String clientRequestKey);

    List<PackageGenerationJob> findTop50ByStateIdOrderByIdDesc(Integer stateId);

    /** Equivalent job whose data watermark was resolved after it waited for a synchronisation. */
    Optional<PackageGenerationJob> findFirstByStateIdAndReferenceFinancialYearAndRuleVersionIdAndPolicyVersionIdAndDataWatermarkRunIdAndSamplePercentOrderByIdDesc(
            Integer stateId, String referenceFinancialYear, Long ruleVersionId, Long policyVersionId, Long dataWatermarkRunId, int samplePercent);
}
