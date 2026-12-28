package in.gov.campa.monitoring.repository.apo;

import java.util.Collection;
import java.util.List;

import in.gov.campa.monitoring.jpa.apo.ActivityTypePlacement;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ActivityTypePlacementRepository extends JpaRepository<ActivityTypePlacement, Long> {
    List<ActivityTypePlacement> findBySubActivityIdIn(Collection<Integer> subActivityIds);

    List<ActivityTypePlacement> findBySubActivityId(Integer subActivityId);
}
