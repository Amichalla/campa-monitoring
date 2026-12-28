package in.gov.campa.monitoring.repository.apo;

import java.util.Optional;

import in.gov.campa.monitoring.jpa.apo.RuleGroup;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RuleGroupRepository extends JpaRepository<RuleGroup, Long> {
    Optional<RuleGroup> findByNameIgnoreCase(String name);

    Optional<RuleGroup> findByReferenceCode(String referenceCode);
}
