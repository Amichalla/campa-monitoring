package in.gov.campa.monitoring.controller.apo;

import org.springframework.http.ResponseEntity;
import in.gov.campa.monitoring.dto.ApiResponse;
import java.util.List;

import in.gov.campa.monitoring.dto.apo.ApoDtos.SyncRequestResult;
import in.gov.campa.monitoring.dto.apo.ApoDtos.SyncRunView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.SyncStatusView;
import in.gov.campa.monitoring.service.apo.ProgressSyncService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** State-wise PARIVESH progress synchronisation (queued; processed by the background worker). */
@RestController
@RequestMapping("/api/progress")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('NATIONAL_ADMIN','CEO','STATE_REVIEWER')")
public class ProgressSyncController {
    private final ProgressSyncService sync;
    private final ApoAccess access;

    @PostMapping("/sync/{stateId}")
    public ResponseEntity<ApiResponse<SyncRequestResult>> request(@PathVariable Integer stateId) {
        try {
            access.requireState(stateId);
            return ApiResponse.ok(sync.request(stateId, "MANUAL", access.userId()), HttpStatus.ACCEPTED);
        } catch (Exception ex) {
            return ApiResponse.fail("ProgressSyncController.request", ex);
        }
    }

    @GetMapping("/sync-status/{stateId}")
    public ResponseEntity<ApiResponse<SyncStatusView>> status(@PathVariable Integer stateId) {
        try {
            access.requireState(stateId);
            return ApiResponse.ok(sync.status(stateId));
        } catch (Exception ex) {
            return ApiResponse.fail("ProgressSyncController.status", ex);
        }
    }

    @GetMapping("/sync-status")
    @PreAuthorize("hasAnyRole('NATIONAL_ADMIN','CEO')")
    public ResponseEntity<ApiResponse<List<SyncStatusView>>> statuses() {
        try {
            return ApiResponse.ok(sync.statuses());
        } catch (Exception ex) {
            return ApiResponse.fail("ProgressSyncController.statuses", ex);
        }
    }

    @GetMapping("/sync-runs/{stateId}")
    public ResponseEntity<ApiResponse<List<SyncRunView>>> runs(@PathVariable Integer stateId) {
        try {
            access.requireState(stateId);
            return ApiResponse.ok(sync.runs(stateId));
        } catch (Exception ex) {
            return ApiResponse.fail("ProgressSyncController.runs", ex);
        }
    }
}
