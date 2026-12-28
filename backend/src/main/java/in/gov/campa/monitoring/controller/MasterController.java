package in.gov.campa.monitoring.controller;

import org.springframework.http.ResponseEntity;
import in.gov.campa.monitoring.dto.ApiResponse;
import java.util.List;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.dto.BindRequest;
import in.gov.campa.monitoring.dto.CampaActivityDto;
import in.gov.campa.monitoring.dto.CircleDto;
import in.gov.campa.monitoring.dto.DivisionDto;
import in.gov.campa.monitoring.dto.HeadingDto;
import in.gov.campa.monitoring.dto.StateDto;
import in.gov.campa.monitoring.dto.SyncResultDto;
import in.gov.campa.monitoring.dto.WorkTypeDto;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.security.CurrentUser;
import in.gov.campa.monitoring.service.ActivityTreeService;
import in.gov.campa.monitoring.service.LocationService;

/** PARIVESH masters: State -> Circle -> Division, and Heading -> Sub-activity -> Work type -> Activity (with log frame links). */
@RestController
@RequestMapping("/api/master")
public class MasterController {
    private final LocationService locations;
    private final ActivityTreeService tree;
    private final CurrentUser current;

    /** Creates the Master controller and initializes its dependencies. */
    public MasterController(LocationService locations, ActivityTreeService tree, CurrentUser current) {
        this.locations = locations;
        this.tree = tree;
        this.current = current;
    }

    /** Handles the states operation. */
    @GetMapping("/states")
    public ResponseEntity<ApiResponse<List<StateDto>>> states() {
        try {
            current.get();
            return ApiResponse.ok(locations.states());
        } catch (Exception ex) {
            return ApiResponse.fail("MasterController.states", ex);
        }
    }

    /** Handles the circles operation. */
    @GetMapping("/circles")
    public ResponseEntity<ApiResponse<List<CircleDto>>> circles(@RequestParam Integer stateId) {
        try {
            current.get();
            return ApiResponse.ok(locations.circles(stateId));
        } catch (Exception ex) {
            return ApiResponse.fail("MasterController.circles", ex);
        }
    }

    /** Handles the divisions operation. */
    @GetMapping("/divisions")
    public ResponseEntity<ApiResponse<List<DivisionDto>>> divisions(@RequestParam Integer stateId, @RequestParam(required = false) Long circleId) {
        try {
            current.get();
            return ApiResponse.ok(locations.divisions(stateId, circleId));
        } catch (Exception ex) {
            return ApiResponse.fail("MasterController.divisions", ex);
        }
    }

    /** Handles the headings operation. */
    @GetMapping("/headings")
    public ResponseEntity<ApiResponse<List<HeadingDto>>> headings() {
        try {
            current.get();
            return ApiResponse.ok(tree.headings());
        } catch (Exception ex) {
            return ApiResponse.fail("MasterController.headings", ex);
        }
    }

    /** Handles the sub activities operation. */
    @GetMapping("/sub-activities")
    public ResponseEntity<ApiResponse<List<HeadingDto>>> subActivities(@RequestParam Long headingId) {
        try {
            current.get();
            return ApiResponse.ok(tree.subActivities(headingId));
        } catch (Exception ex) {
            return ApiResponse.fail("MasterController.subActivities", ex);
        }
    }

    /** Handles the work types operation. */
    @GetMapping("/work-types")
    public ResponseEntity<ApiResponse<List<WorkTypeDto>>> workTypes(@RequestParam(required = false) Long subActivityId) {
        try {
            current.get();
            return ApiResponse.ok(tree.workTypes(subActivityId));
        } catch (Exception ex) {
            return ApiResponse.fail("MasterController.workTypes", ex);
        }
    }

    /** Handles the activities operation. */
    @GetMapping("/activities")
    public ResponseEntity<ApiResponse<List<CampaActivityDto>>> activities(@RequestParam(required = false) Long headingId,
            @RequestParam(required = false) Long subActivityId, @RequestParam(required = false) Integer workTypeId,
            @RequestParam(required = false) Long logframeId, @RequestParam(required = false) String q) {
        try {
            current.get();
            return ApiResponse.ok(tree.activities(headingId, subActivityId, workTypeId, logframeId, q));
        } catch (Exception ex) {
            return ApiResponse.fail("MasterController.activities", ex);
        }
    }

    /** Handles the activity operation. */
    @GetMapping("/activities/{id}")
    public ResponseEntity<ApiResponse<CampaActivityDto>> activity(@PathVariable Long id) {
        try {
            current.get();
            return ApiResponse.ok(tree.activity(id).orElseThrow(() -> ApiException.notFound("Activity")));
        } catch (Exception ex) {
            return ApiResponse.fail("MasterController.activity", ex);
        }
    }

    /** Handles the bind operation. */
    @PutMapping("/activities/logframe")
    public ResponseEntity<ApiResponse<List<CampaActivityDto>>> bind(@Valid @RequestBody BindRequest req) {
        try {
            return ApiResponse.ok(tree.bind(current.get(), req));
        } catch (Exception ex) {
            return ApiResponse.fail("MasterController.bind", ex);
        }
    }

    /** Handles the sync hierarchy operation. */
    @PostMapping("/sync/hierarchy")
    public ResponseEntity<ApiResponse<SyncResultDto>> syncHierarchy(@RequestParam(required = false) Integer stateId) {
        try {
            requireNational();
            return ApiResponse.ok(locations.sync(stateId));
        } catch (Exception ex) {
            return ApiResponse.fail("MasterController.syncHierarchy", ex);
        }
    }

    /** Handles the sync activities operation. */
    @PostMapping("/sync/activities")
    public ResponseEntity<ApiResponse<SyncResultDto>> syncActivities() {
        try {
            requireNational();
            return ApiResponse.ok(tree.sync());
        } catch (Exception ex) {
            return ApiResponse.fail("MasterController.syncActivities", ex);
        }
    }
    /** Provides the require national helper used by this controller. */

    private void requireNational() {
        AppUser u = current.get();
        if (!Role.NATIONAL.contains(u.getRole())) throw ApiException.forbidden("Only National can refresh PARIVESH masters");
    }
}
