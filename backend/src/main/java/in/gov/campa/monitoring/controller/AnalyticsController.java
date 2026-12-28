package in.gov.campa.monitoring.controller;

import org.springframework.http.ResponseEntity;
import in.gov.campa.monitoring.dto.ApiResponse;
import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import in.gov.campa.monitoring.dto.AnalyticsDtos.Query;
import in.gov.campa.monitoring.dto.AnalyticsDtos.Result;
import in.gov.campa.monitoring.dto.AnalyticsDtos.TrackerResult;
import in.gov.campa.monitoring.security.CurrentUser;
import in.gov.campa.monitoring.service.AnalyticsService;
import in.gov.campa.monitoring.service.FormAnalyticsService;

/**
 * Provides role-scoped activity, form, and work-completion analytics.
 * Location and financial-year filters are applied according to the authenticated user's access scope.
 */
@RestController
@RequestMapping("/api/analytics")
public class AnalyticsController {
    private final AnalyticsService service;
    private final FormAnalyticsService forms;
    private final CurrentUser current;

    /** Creates the Analytics controller and initializes its dependencies. */
    public AnalyticsController(AnalyticsService service, FormAnalyticsService forms, CurrentUser current) {
        this.service = service;
        this.forms = forms;
        this.current = current;
    }

    /** Activity-wise aggregates grouped by {@code groupBy}; pass {@code activities} to compare 2-3 activities. */
    @GetMapping("/activities")
    public ResponseEntity<ApiResponse<Result>> activities(@RequestParam(required = false) Integer stateId, @RequestParam(required = false) Long circleId,
            @RequestParam(required = false) Long divId, @RequestParam(required = false) String finYear,
            @RequestParam(required = false) String heading, @RequestParam(required = false) String subActivity,
            @RequestParam(required = false) String workType, @RequestParam(required = false) List<String> activities,
            @RequestParam(defaultValue = "activity") String groupBy, @RequestParam(required = false) String splitBy) {
        try {
            return ApiResponse.ok(service.activities(current.get(),
                    new Query(stateId, circleId, divId, finYear, heading, subActivity, workType, activities), groupBy, splitBy));
        } catch (Exception ex) {
            return ApiResponse.fail("AnalyticsController.activities", ex);
        }
    }

    /** Log frames (published) with their number / score / choice fields, for the form-data widget builder. */
    @GetMapping("/form-fields")
    public ResponseEntity<ApiResponse<List<FormAnalyticsService.LogframeFields>>> formFields() {
        try {
            return ApiResponse.ok(forms.catalog(current.get()));
        } catch (Exception ex) {
            return ApiResponse.fail("AnalyticsController.formFields", ex);
        }
    }

    /** Aggregates one log-frame form field across inspections; same location / year filters as /activities. */
    @GetMapping("/form-data")
    public ResponseEntity<ApiResponse<FormAnalyticsService.FormResult>> formData(@RequestParam Long logframeId, @RequestParam String field,
            @RequestParam(required = false) String agg, @RequestParam(defaultValue = "state") String groupBy,
            @RequestParam(required = false) Integer stateId, @RequestParam(required = false) Long circleId,
            @RequestParam(required = false) Long divId, @RequestParam(required = false) String finYear,
            @RequestParam(required = false) String heading, @RequestParam(required = false) String subActivity,
            @RequestParam(required = false) String workType, @RequestParam(required = false) List<String> activities) {
        try {
            return ApiResponse.ok(forms.data(current.get(), logframeId, field, agg, groupBy,
                    new Query(stateId, circleId, divId, finYear, heading, subActivity, workType, activities)));
        } catch (Exception ex) {
            return ApiResponse.fail("AnalyticsController.formData", ex);
        }
    }

    /** Multi-year work completion: 100% only when every activity of the work, across all years, is complete. */
    @GetMapping("/work-tracker")
    public ResponseEntity<ApiResponse<TrackerResult>> tracker(@RequestParam(required = false) Integer stateId, @RequestParam(required = false) Long circleId,
            @RequestParam(required = false) Long divId, @RequestParam(required = false) String finYear,
            @RequestParam(required = false) String heading, @RequestParam(required = false) String subActivity,
            @RequestParam(required = false) String workType, @RequestParam(required = false) String status,
            @RequestParam(required = false) String q, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        try {
            return ApiResponse.ok(service.tracker(current.get(),
                    new Query(stateId, circleId, divId, finYear, heading, subActivity, workType, null), status, q, page, size));
        } catch (Exception ex) {
            return ApiResponse.fail("AnalyticsController.tracker", ex);
        }
    }
}
