package in.gov.campa.monitoring.controller;

import org.springframework.http.ResponseEntity;
import in.gov.campa.monitoring.dto.ApiResponse;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import in.gov.campa.monitoring.security.CurrentUser;
import in.gov.campa.monitoring.serviceImpl.TeamWorkService;

/** Field Enumerator blocking and reassignment of their pending works (Portal Facilitator and Team Leads). */
@RestController
@RequestMapping("/api/team-work")
public class TeamWorkController {
    private final TeamWorkService service;
    private final CurrentUser current;

    public TeamWorkController(TeamWorkService service, CurrentUser current) {
        this.service = service;
        this.current = current;
    }

    @GetMapping("/members")
    public ResponseEntity<ApiResponse<List<TeamWorkService.MemberView>>> members() {
        try {
            return ApiResponse.ok(service.members(current.get()));
        } catch (Exception ex) {
            return ApiResponse.fail("TeamWorkController.members", ex);
        }
    }

    @GetMapping("/members/{id}/pending")
    public ResponseEntity<ApiResponse<List<TeamWorkService.PendingWork>>> pending(@PathVariable Long id) {
        try {
            return ApiResponse.ok(service.pending(current.get(), id));
        } catch (Exception ex) {
            return ApiResponse.fail("TeamWorkController.pending", ex);
        }
    }

    @GetMapping("/members/{id}/targets")
    public ResponseEntity<ApiResponse<List<TeamWorkService.MemberView>>> targets(@PathVariable Long id) {
        try {
            return ApiResponse.ok(service.targets(current.get(), id));
        } catch (Exception ex) {
            return ApiResponse.fail("TeamWorkController.targets", ex);
        }
    }

    @GetMapping("/members/{id}/history")
    public ResponseEntity<ApiResponse<List<TeamWorkService.HistoryEntry>>> history(@PathVariable Long id) {
        try {
            return ApiResponse.ok(service.history(current.get(), id));
        } catch (Exception ex) {
            return ApiResponse.fail("TeamWorkController.history", ex);
        }
    }

    @PostMapping("/members/{id}/block")
    public ResponseEntity<ApiResponse<TeamWorkService.MemberView>> block(@PathVariable Long id, @RequestBody TeamWorkService.BlockRequest req) {
        try {
            return ApiResponse.ok(service.block(current.get(), id, req));
        } catch (Exception ex) {
            return ApiResponse.fail("TeamWorkController.block", ex);
        }
    }

    @PostMapping("/members/{id}/unblock")
    public ResponseEntity<ApiResponse<Map<String, Object>>> unblock(@PathVariable Long id) {
        try {
            return ApiResponse.ok(service.unblock(current.get(), id));
        } catch (Exception ex) {
            return ApiResponse.fail("TeamWorkController.unblock", ex);
        }
    }

    @PostMapping("/reassign")
    public ResponseEntity<ApiResponse<TeamWorkService.ReassignResult>> reassign(@RequestBody TeamWorkService.ReassignRequest req) {
        try {
            return ApiResponse.ok(service.reassign(current.get(), req));
        } catch (Exception ex) {
            return ApiResponse.fail("TeamWorkController.reassign", ex);
        }
    }
}
