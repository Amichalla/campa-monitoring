package in.gov.campa.monitoring.repository.apo;

import java.util.Collection;
import java.util.List;

import in.gov.campa.monitoring.jpa.apo.SubActivityWorkType;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SubActivityWorkTypeRepository extends JpaRepository<SubActivityWorkType, Long> {
    List<SubActivityWorkType> findBySubActivityIdIn(Collection<Integer> subActivityIds);

    boolean existsBySubActivityIdAndWorkTypeId(Integer subActivityId, Integer workTypeId);
}
