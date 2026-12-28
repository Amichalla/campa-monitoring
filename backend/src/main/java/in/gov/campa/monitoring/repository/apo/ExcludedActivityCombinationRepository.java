package in.gov.campa.monitoring.repository.apo;

import java.util.List;

import in.gov.campa.monitoring.jpa.apo.ExcludedActivityCombination;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ExcludedActivityCombinationRepository extends JpaRepository<ExcludedActivityCombination, Long> {
    List<ExcludedActivityCombination> findByActiveTrueOrderByIdAsc();

    List<ExcludedActivityCombination> findAllByOrderByIdDesc();

    @Query("select e from ExcludedActivityCombination e where e.createdInVersionId <= :v and (e.retiredInVersionId is null or e.retiredInVersionId > :v)")
    List<ExcludedActivityCombination> findValidAt(@Param("v") long ruleVersionId);
}
