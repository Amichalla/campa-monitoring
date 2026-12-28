package in.gov.campa.monitoring.repository.apo;

import java.util.List;
import java.util.Optional;

import in.gov.campa.monitoring.jpa.apo.PackagePolicyVersion;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PackagePolicyVersionRepository extends JpaRepository<PackagePolicyVersion, Long> {
    Optional<PackagePolicyVersion> findTopByOrderByIdDesc();

    List<PackagePolicyVersion> findAllByOrderByIdDesc();
}
