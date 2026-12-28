package in.gov.campa.monitoring.repository.apo;

import java.util.Collection;
import java.util.List;

import in.gov.campa.monitoring.jpa.apo.RuleCombination;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RuleCombinationRepository extends JpaRepository<RuleCombination, Long> {
    List<RuleCombination> findByRuleGroupIdAndActiveTrueOrderByIdAsc(Long ruleGroupId);

    List<RuleCombination> findByRuleGroupIdOrderByIdAsc(Long ruleGroupId);

    List<RuleCombination> findByActiveTrue();

    List<RuleCombination> findByRuleGroupIdAndRetiredInVersionId(Long ruleGroupId, Long retiredInVersionId);

    long countByRuleGroupIdAndActiveTrue(Long ruleGroupId);

    /** Rule set valid at version v (immutable validity intervals). */
    @Query("select c from RuleCombination c where c.ruleVersionId <= :v and (c.retiredInVersionId is null or c.retiredInVersionId > :v)")
    List<RuleCombination> findValidAt(@Param("v") long ruleVersionId);

    @Query("select c from RuleCombination c where c.active = true and c.subActivityId in :subs")
    List<RuleCombination> findActiveBySubActivityIdIn(@Param("subs") Collection<Integer> subActivityIds);
}
