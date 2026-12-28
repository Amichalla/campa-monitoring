package in.gov.campa.monitoring.controller;

import org.springframework.http.ResponseEntity;
import in.gov.campa.monitoring.dto.ApiResponse;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import in.gov.campa.monitoring.dto.RoleDashboardDtos;
import in.gov.campa.monitoring.security.CurrentUser;
import in.gov.campa.monitoring.service.AiService;
import in.gov.campa.monitoring.service.DashboardBreakdownService;
import in.gov.campa.monitoring.service.DashboardService;
import in.gov.campa.monitoring.service.RoleDashboardService;

/** REST controller for Dashboard operations. */
@RestController
public class DashboardController {
    private final DashboardService dashboard;
    private final RoleDashboardService roleDashboards;
    private final CurrentUser current;
    private final AiService ai;
    private final ObjectMapper mapper;
    private final DashboardBreakdownService breakdown;

    /**
     * Creates the dashboard controller and initializes dashboard, role, and AI dependencies.
     */
    public DashboardController(DashboardService dashboard, RoleDashboardService roleDashboards, CurrentUser current, AiService ai,
            ObjectMapper mapper, DashboardBreakdownService breakdown) {
        this.breakdown = breakdown;
        this.dashboard = dashboard;
        this.roleDashboards = roleDashboards;
        this.current = current;
        this.ai = ai;
        this.mapper = mapper;
    }

    /** Handles the stats operation. */
    @GetMapping("/api/dashboard")
    public ResponseEntity<ApiResponse<Map<String, Object>>> stats() {
        try {
            return ApiResponse.ok(dashboard.stats(current.get()));
        } catch (Exception ex) {
            return ApiResponse.fail("DashboardController.stats", ex);
        }
    }

    /** Handles the national operation. */
    @GetMapping("/api/dashboard/national")
    public ResponseEntity<ApiResponse<RoleDashboardDtos.NationalDashboard>> national() {
        try {
            return ApiResponse.ok(roleDashboards.national(current.get()));
        } catch (Exception ex) {
            return ApiResponse.fail("DashboardController.national", ex);
        }
    }

    /** Drill-down of the KPI cards: works / funds / area by state, circle, division, year or head (PARIVESH data). */
    @GetMapping("/api/dashboard/breakdown")
    public ResponseEntity<ApiResponse<DashboardBreakdownService.Breakdown>> breakdown(@RequestParam(defaultValue = "state") String groupBy,
            @RequestParam(required = false) Integer stateId, @RequestParam(required = false) Long circleId,
            @RequestParam(required = false) Long divId, @RequestParam(required = false) String finYear) {
        try {
            return ApiResponse.ok(breakdown.breakdown(current.get(), new DashboardBreakdownService.Filter(stateId, circleId, divId, finYear), groupBy));
        } catch (Exception ex) {
            return ApiResponse.fail("DashboardController.breakdown", ex);
        }
    }

    /** Handles the state operation. */
    @GetMapping("/api/dashboard/state")
    public ResponseEntity<ApiResponse<RoleDashboardDtos.StateDashboard>> state() {
        try {
            return ApiResponse.ok(roleDashboards.state(current.get()));
        } catch (Exception ex) {
            return ApiResponse.fail("DashboardController.state", ex);
        }
    }

    /** Handles the entity operation. */
    @GetMapping("/api/dashboard/entity")
    public ResponseEntity<ApiResponse<RoleDashboardDtos.EntityDashboard>> entity() {
        try {
            return ApiResponse.ok(roleDashboards.entity(current.get()));
        } catch (Exception ex) {
            return ApiResponse.fail("DashboardController.entity", ex);
        }
    }

    public record ChatRequest(String message, List<AiService.ChatTurn> history) {}

    /** Handles the chat operation. */
    @PostMapping("/api/chat")
    public ResponseEntity<ApiResponse<Map<String, Object>>> chat(@RequestBody ChatRequest req) {
        try {
            var u = current.get();
            String stats;
            try {
                stats = mapper.writeValueAsString(dashboard.stats(u));
            } catch (Exception e) {
                stats = null;
            }
            return ApiResponse.ok(Map.of("reply", ai.chat(u, req.message(), req.history(), stats), "ai", ai.llmEnabled()));
        } catch (Exception ex) {
            return ApiResponse.fail("DashboardController.chat", ex);
        }
    }

    /** Handles the public chat operation. */
    @PostMapping("/api/public/chat")
    public ResponseEntity<ApiResponse<Map<String, Object>>> publicChat(@RequestBody ChatRequest req) {
        try {
            String msg = req.message() == null ? "" : req.message();
            if (msg.length() > 1000) msg = msg.substring(0, 1000);
            return ApiResponse.ok(Map.of("reply", ai.chat(null, msg, req.history() == null ? List.of() : req.history(), null),
                    "ai", ai.llmEnabled()));
        } catch (Exception ex) {
            return ApiResponse.fail("DashboardController.publicChat", ex);
        }
    }
}
