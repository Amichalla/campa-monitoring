package in.gov.campa.monitoring.controller.apo;

import org.springframework.http.ResponseEntity;
import in.gov.campa.monitoring.dto.ApiResponse;
import java.util.List;

import in.gov.campa.monitoring.dto.apo.ApoDtos.ActivityTypeOption;
import in.gov.campa.monitoring.dto.apo.ApoDtos.Option;
import in.gov.campa.monitoring.dto.apo.ApoDtos.SubActivityOption;
import in.gov.campa.monitoring.dto.apo.ApoDtos.WorkTypeOption;
import in.gov.campa.monitoring.service.apo.ClassificationService;
import in.gov.campa.monitoring.serviceImpl.apo.ApoStates;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Cascading classification options for the rule builder (Activity -> Sub-Activity -> Work Type -> Activity Type). */
@RestController
@RequestMapping("/api/classification")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('NATIONAL_ADMIN','CEO','STATE_REVIEWER')")
public class ClassificationController {
    private final ClassificationService classification;

    @GetMapping("/states")
    public ResponseEntity<ApiResponse<List<Option>>> states() {
        try {
            return ApiResponse.ok(ApoStates.all().entrySet().stream().map(e -> new Option(e.getKey(), e.getValue())).toList());
        } catch (Exception ex) {
            return ApiResponse.fail("ClassificationController.states", ex);
        }
    }

    @GetMapping("/activities")
    public ResponseEntity<ApiResponse<List<Option>>> activities() {
        try {
            return ApiResponse.ok(classification.activities());
        } catch (Exception ex) {
            return ApiResponse.fail("ClassificationController.activities", ex);
        }
    }

    @GetMapping("/sub-activities")
    public ResponseEntity<ApiResponse<List<SubActivityOption>>> subActivities(@RequestParam(required = false) List<Integer> activityIds) {
        try {
            return ApiResponse.ok(classification.subActivities(activityIds));
        } catch (Exception ex) {
            return ApiResponse.fail("ClassificationController.subActivities", ex);
        }
    }

    @GetMapping("/work-types")
    public ResponseEntity<ApiResponse<List<WorkTypeOption>>> workTypes(@RequestParam(required = false) List<Integer> subActivityIds) {
        try {
            return ApiResponse.ok(classification.workTypes(subActivityIds));
        } catch (Exception ex) {
            return ApiResponse.fail("ClassificationController.workTypes", ex);
        }
    }

    @GetMapping("/activity-types")
    public ResponseEntity<ApiResponse<List<ActivityTypeOption>>> activityTypes(@RequestParam(required = false) List<Integer> subActivityIds,
            @RequestParam(required = false) List<Integer> workTypeIds) {
        try {
            return ApiResponse.ok(classification.activityTypes(subActivityIds, workTypeIds));
        } catch (Exception ex) {
            return ApiResponse.fail("ClassificationController.activityTypes", ex);
        }
    }
}
