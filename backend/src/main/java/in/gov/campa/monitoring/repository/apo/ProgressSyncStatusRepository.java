package in.gov.campa.monitoring.repository.apo;

import in.gov.campa.monitoring.jpa.apo.ProgressSyncStatus;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProgressSyncStatusRepository extends JpaRepository<ProgressSyncStatus, Integer> {}
