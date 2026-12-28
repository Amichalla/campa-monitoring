package in.gov.campa.monitoring.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.UserDevice;

public interface UserDeviceRepository extends JpaRepository<UserDevice, Long> {
    Optional<UserDevice> findByDeviceUuidAndUserId(String deviceUuid, Long userId);

    List<UserDevice> findAllByOrderByLastSeenAtDesc();

    List<UserDevice> findByFacilitatorIdOrUserIdOrderByLastSeenAtDesc(Long facilitatorId, Long userId);

    List<UserDevice> findByTeamLeadIdOrUserIdOrderByLastSeenAtDesc(Long teamLeadId, Long userId);

    List<UserDevice> findByUserIdOrderByLastSeenAtDesc(Long userId);
}
