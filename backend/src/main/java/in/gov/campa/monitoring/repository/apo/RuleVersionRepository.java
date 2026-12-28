package in.gov.campa.monitoring.repository.apo;

import java.util.Optional;

import in.gov.campa.monitoring.jpa.apo.RuleVersion;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RuleVersionRepository extends JpaRepository<RuleVersion, Long> {
    Optional<RuleVersion> findTopByOrderByIdDesc();

    Page<RuleVersion> findAllByOrderByIdDesc(Pageable pageable);

    Page<RuleVersion> findByRuleGroupIdOrderByIdDesc(Long ruleGroupId, Pageable pageable);
}
