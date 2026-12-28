package in.gov.campa.monitoring.repository.apo;

import in.gov.campa.monitoring.jpa.apo.ProgressActivity;
import org.springframework.data.jpa.repository.JpaRepository;

/** Read access only; writes go through the bulk upsert DAO. */
public interface ProgressActivityRepository extends JpaRepository<ProgressActivity, Long> {
    long countByStateId(Integer stateId);

    java.util.List<ProgressActivity> findByExternalProgressIdIn(java.util.Collection<Long> externalProgressIds);
}
