package in.gov.campa.monitoring.repository.apo;

import java.util.Collection;
import java.util.List;

import in.gov.campa.monitoring.jpa.apo.SubActivityMaster;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SubActivityMasterRepository extends JpaRepository<SubActivityMaster, Integer> {
    List<SubActivityMaster> findByActivityIdInOrderByIdAsc(Collection<Integer> activityIds);

    List<SubActivityMaster> findAllByOrderByIdAsc();
}
