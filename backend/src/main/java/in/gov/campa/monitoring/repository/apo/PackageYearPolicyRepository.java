package in.gov.campa.monitoring.repository.apo;

import java.util.List;

import in.gov.campa.monitoring.jpa.apo.PackageYearPolicy;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PackageYearPolicyRepository extends JpaRepository<PackageYearPolicy, Long> {
    List<PackageYearPolicy> findByPolicyVersionIdOrderByWorkCategoryAscPackageTypeAscAgeFromAsc(Long policyVersionId);
}
