package in.gov.campa.monitoring.controller;

import org.springframework.http.ResponseEntity;
import in.gov.campa.monitoring.dto.ApiResponse;
import java.time.Instant;
import java.util.List;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.UserDevice;
import in.gov.campa.monitoring.security.CurrentUser;
import in.gov.campa.monitoring.service.DeviceService;

/** REST controller for Device operations. */
@RestController
@RequestMapping("/api/devices")
public class DeviceController {
    private final DeviceService service;
    private final CurrentUser current;

    /**
     * Creates the device controller with device and current-user services.
     */
    public DeviceController(DeviceService service, CurrentUser current) {
        this.service = service;
        this.current = current;
    }

    public record DeviceDto(Long id, String deviceUuid, Long userId, String userName, String username, String roleLabel,
            Long facilitatorId, String facilitatorName, Long teamLeadId, String teamLeadName, String stateName,
            String userAgent, int saveCount, int submitCount, Long lastInspectionId, Instant firstSeenAt,
            Instant lastSeenAt) {

        public static DeviceDto of(UserDevice d) {
            AppUser u = d.getUser();
            AppUser f = d.getFacilitator();
            AppUser t = d.getTeamLead();
            return new DeviceDto(d.getId(), d.getDeviceUuid(), u.getId(), u.getFullName(), u.getUsername(),
                    d.getRole() == null ? null : d.getRole().getLabel(), f == null ? null : f.getId(),
                    f == null ? null : f.getFullName(), t == null ? null : t.getId(), t == null ? null : t.getFullName(),
                    d.getStateName(), d.getUserAgent(), d.getSaveCount(), d.getSubmitCount(), d.getLastInspectionId(),
                    d.getFirstSeenAt(), d.getLastSeenAt());
        }
    }

    /** Handles the list operation. */
    @GetMapping
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<List<DeviceDto>>> list() {
        try {
            return ApiResponse.ok(service.visible(current.get()).stream().map(DeviceDto::of).toList());
        } catch (Exception ex) {
            return ApiResponse.fail("DeviceController.list", ex);
        }
    }
}
