package in.gov.campa.monitoring.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.MasterCircle;

public interface MasterCircleRepository extends JpaRepository<MasterCircle, Long> {
    List<MasterCircle> findByStateIdOrderByNameAsc(Integer stateId);

    Optional<MasterCircle> findByStateIdAndCircleId(Integer stateId, Long circleId);

    long countByStateId(Integer stateId);
}
