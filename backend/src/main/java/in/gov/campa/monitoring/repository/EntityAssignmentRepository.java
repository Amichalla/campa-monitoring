package in.gov.campa.monitoring.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.EntityAssignment;

public interface EntityAssignmentRepository extends JpaRepository<EntityAssignment, Long> {
    List<EntityAssignment> findAllByOrderByUpdatedAtDesc();

    List<EntityAssignment> findByStateNameIgnoreCaseOrderByUpdatedAtDesc(String stateName);

    List<EntityAssignment> findByEntityIdOrderByUpdatedAtDesc(Long entityId);

    List<EntityAssignment> findByStatusIn(Collection<EntityAssignment.Status> statuses);

    List<EntityAssignment> findByFacilitatorUserId(Long facilitatorUserId);

    Optional<EntityAssignment> findFirstByFacilitatorUserIdAndStatusOrderByUpdatedAtDesc(Long facilitatorUserId,
            EntityAssignment.Status status);
}
