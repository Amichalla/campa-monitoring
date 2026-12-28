package in.gov.campa.monitoring.controller;

import org.springframework.http.ResponseEntity;
import in.gov.campa.monitoring.dto.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import in.gov.campa.monitoring.security.CurrentUser;
import in.gov.campa.monitoring.serviceImpl.PerformanceReportService;

/** Performance report and top 5 / bottom 5 ranking (National, State/UT, Portal Facilitator). */
@RestController
@RequestMapping("/api/reports")
public class PerformanceReportController {
    private final PerformanceReportService service;
    private final CurrentUser current;

    public PerformanceReportController(PerformanceReportService service, CurrentUser current) {
        this.service = service;
        this.current = current;
    }

    @GetMapping("/performance")
    public ResponseEntity<ApiResponse<PerformanceReportService.Report>> performance(@RequestParam(required = false) String groupBy,
            @RequestParam(required = false) String state, @RequestParam(required = false) String finYear,
            @RequestParam(required = false) String division, @RequestParam(required = false) String activity,
            @RequestParam(required = false) Long facilitatorId) {
        try {
            return ApiResponse.ok(service.report(current.get(),
                    new PerformanceReportService.Filter(groupBy, state, finYear, division, activity, facilitatorId)));
        } catch (Exception ex) {
            return ApiResponse.fail("PerformanceReportController.performance", ex);
        }
    }
}
