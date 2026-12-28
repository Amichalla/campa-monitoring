package in.gov.campa.monitoring.repository.apo;

import java.util.List;

import in.gov.campa.monitoring.jpa.apo.ActivityMaster;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ActivityMasterRepository extends JpaRepository<ActivityMaster, Integer> {
    List<ActivityMaster> findAllByOrderByIdAsc();
}
