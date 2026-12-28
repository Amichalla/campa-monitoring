package in.gov.campa.monitoring.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.FieldSession;

public interface FieldSessionRepository extends JpaRepository<FieldSession, Long> {
    Optional<FieldSession> findFirstByUserIdAndEndedAtIsNullOrderByStartedAtDesc(Long userId);

    List<FieldSession> findByUserIdOrderByStartedAtDesc(Long userId, Pageable page);

    List<FieldSession> findByUserIdInOrderByStartedAtDesc(List<Long> userIds, Pageable page);
}
