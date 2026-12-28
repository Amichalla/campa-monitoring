package in.gov.campa.monitoring.repository.apo;

import java.util.List;

import in.gov.campa.monitoring.jpa.apo.ProgressSyncRun;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProgressSyncRunRepository extends JpaRepository<ProgressSyncRun, Long> {
    List<ProgressSyncRun> findTop20ByStateIdOrderByIdDesc(Integer stateId);
}
