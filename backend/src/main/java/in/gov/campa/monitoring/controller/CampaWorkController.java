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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import in.gov.campa.monitoring.config.NightlySyncJob;
import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.dto.DivisionDto;
import in.gov.campa.monitoring.dto.UserDto;
import in.gov.campa.monitoring.dto.WorkDto;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.security.CurrentUser;
import in.gov.campa.monitoring.service.CampaWorkService;
import in.gov.campa.monitoring.service.LocationService;
import in.gov.campa.monitoring.service.PerformanceService;
import in.gov.campa.monitoring.service.WorkActivityFormService;

/** REST controller for CampaWork operations. */
@RestController
@RequestMapping("/api")
public class CampaWorkController {
    private final CampaWorkService service;
    private final PerformanceService performance;
    private final CurrentUser current;
    private final LocationService locations;
    private final WorkActivityFormService activityForms;
    private final NightlySyncJob nightly;
    /** Creates the CampaWork controller and initializes its dependencies. */

    public CampaWorkController(CampaWorkService service, PerformanceService performance, CurrentUser current,
            LocationService locations, WorkActivityFormService activityForms, NightlySyncJob nightly) {
        this.nightly = nightly;
        this.service = service;
        this.performance = performance;
        this.current = current;
        this.locations = locations;
        this.activityForms = activityForms;
    }

    /** Handles the list operation. */
    @GetMapping("/campa-works")
    public ResponseEntity<ApiResponse<CampaWorkService.PageResult>> list(@RequestParam(required = false) Integer stateId,
            @RequestParam(required = false) Long divId, @RequestParam(required = false) String finYear,
            @RequestParam(required = false) String mainName, @RequestParam(required = false) String majorheadName,
            @RequestParam(required = false) String workType, @RequestParam(required = false) String logframeCode,
            @RequestParam(required = false) String q, @RequestParam(required = false) Boolean onlyAvailable,
            @RequestParam(required = false) String inspected, @RequestParam(required = false) Long circleId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        try {
            viewer();
            List<Long> divIds = circleId == null || stateId == null ? null
                    : locations.divisions(stateId, circleId).stream().map(DivisionDto::divId).toList();
            CampaWorkService.PageResult r = service.search(new CampaWorkService.Filter(stateId, divId, finYear, mainName, majorheadName, workType,
                    logframeCode, q, onlyAvailable, inspected, divIds), page, size, !current.get().getRole().isTpme());
            if (!current.get().getRole().isTpme()) return ApiResponse.ok(r);
            return ApiResponse.ok(new CampaWorkService.PageResult(r.items().stream().map(WorkDto::targetsOnly).toList(), r.total(), r.page(), r.size(),
                    new CampaWorkService.Totals(r.totals().works(), 0, 0, r.totals().inspected())));
        } catch (Exception ex) {
            return ApiResponse.fail("CampaWorkController.list", ex);
        }
    }

    /** Handles the get operation. */
    @GetMapping("/campa-works/{id}")
    public ResponseEntity<ApiResponse<WorkDto>> get(@PathVariable Long id) {
        try {
            viewer();
            return ApiResponse.ok(service.get(id, !current.get().getRole().isTpme()).forRole(current.get().getRole()));
        } catch (Exception ex) {
            return ApiResponse.fail("CampaWorkController.get", ex);
        }
    }

    /** Handles the activity forms operation. */
    @GetMapping("/campa-works/{id}/activity-forms")
    public ResponseEntity<ApiResponse<List<WorkActivityFormService.ActivityForm>>> activityForms(@PathVariable Long id) {
        try {
            viewer();
            return ApiResponse.ok(activityForms.list(current.get(), id));
        } catch (Exception ex) {
            return ApiResponse.fail("CampaWorkController.activityForms", ex);
        }
    }

    public record ActivityAssign(Long assigneeId, java.time.LocalDate dueDate) {}

    /** Handles the open activity form operation. */
    @PostMapping("/campa-works/{id}/activities/{seq}/form")
    public ResponseEntity<ApiResponse<Map<String, Object>>> openActivityForm(@PathVariable Long id, @PathVariable int seq,
            @RequestBody(required = false) ActivityAssign body) {
        try {
            var i = activityForms.open(current.get(), id, seq, body == null ? null : body.assigneeId(), body == null ? null : body.dueDate());
            return ApiResponse.ok(Map.of("inspectionId", i.getId(), "status", i.getStatus().name(),
                    "inspector", i.getInspector() == null ? "" : i.getInspector().getFullName()));
        } catch (Exception ex) {
            return ApiResponse.fail("CampaWorkController.openActivityForm", ex);
        }
    }

    /** Handles the assign activities operation. */
    @PostMapping("/campa-works/{id}/activities/assign")
    public ResponseEntity<ApiResponse<Map<String, Object>>> assignActivities(@PathVariable Long id, @RequestBody ActivityAssign body) {
        try {
            var list = activityForms.assignAll(current.get(), id, body.assigneeId(), body.dueDate());
            return ApiResponse.ok(Map.of("created", list.size(), "inspectionIds", list.stream().map(i -> i.getId()).toList()));
        } catch (Exception ex) {
            return ApiResponse.fail("CampaWorkController.assignActivities", ex);
        }
    }

    /** Handles the facets operation. */
    @GetMapping("/campa-works/facets")
    public ResponseEntity<ApiResponse<Map<String, Object>>> facets(@RequestParam(required = false) Integer stateId,
            @RequestParam(required = false) Long divId, @RequestParam(required = false) String finYear,
            @RequestParam(required = false) String mainName, @RequestParam(required = false) String majorheadName,
            @RequestParam(required = false) String workType, @RequestParam(required = false) String inspected) {
        try {
            viewer();
            return ApiResponse.ok(service.facets(new CampaWorkService.Filter(stateId, divId, finYear, mainName, majorheadName, workType,
                    null, null, null, inspected, null)));
        } catch (Exception ex) {
            return ApiResponse.fail("CampaWorkController.facets", ex);
        }
    }

    /** Handles the sync operation. */
    @PostMapping("/campa-works/sync")
    public ResponseEntity<ApiResponse<CampaWorkService.SyncStatus>> sync(@RequestParam Integer stateId, @RequestParam(required = false) Long divId,
            @RequestParam(required = false) String finYear) {
        try {
            AppUser me = current.get();
            if (me.getRole() != Role.NATIONAL_ADMIN && me.getRole() != Role.FACILITATOR)
                throw ApiException.forbidden("Only National admin or facilitators can sync APO works");
            return ApiResponse.ok(service.startSync(stateId, divId, finYear));
        } catch (Exception ex) {
            return ApiResponse.fail("CampaWorkController.sync", ex);
        }
    }

    /** Handles the sync status operation. */
    @GetMapping("/campa-works/sync")
    public ResponseEntity<ApiResponse<CampaWorkService.SyncStatus>> syncStatus() {
        try {
            viewer();
            return ApiResponse.ok(service.status());
        } catch (Exception ex) {
            return ApiResponse.fail("CampaWorkController.syncStatus", ex);
        }
    }

    /** Runs the nightly PARIVESH sync (hierarchy + activities + all states' works) right now. */
    /** {@code finYears}: "ALL" (every year from 2018-2019, one call per state) or a comma list; blank = configured. */
    @PostMapping("/campa-works/sync-all")
    public ResponseEntity<ApiResponse<NightlySyncJob.LastRun>> syncAll(@RequestParam(required = false) String finYears,
            @RequestParam(defaultValue = "true") boolean masters) {
        try {
            if (current.get().getRole() != Role.NATIONAL_ADMIN) throw ApiException.forbidden("Only National admin can run the full sync");
            return ApiResponse.ok(nightly.runAsync(finYears, masters));
        } catch (Exception ex) {
            return ApiResponse.fail("CampaWorkController.syncAll", ex);
        }
    }

    /** Handles the sync all status operation. */
    @GetMapping("/campa-works/sync-all")
    public ResponseEntity<ApiResponse<NightlySyncJob.LastRun>> syncAllStatus() {
        try {
            viewer();
            return ApiResponse.ok(nightly.last());
        } catch (Exception ex) {
            return ApiResponse.fail("CampaWorkController.syncAllStatus", ex);
        }
    }

    /** Handles the pool operation. */
    @GetMapping("/campa-works/pool")
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<List<UserDto>>> pool() {
        try {
            return ApiResponse.ok(service.pool(current.get()).stream().map(UserDto::of).toList());
        } catch (Exception ex) {
            return ApiResponse.fail("CampaWorkController.pool", ex);
        }
    }

    /** Handles the random assign operation. */
    @PostMapping("/campa-works/random-assign")
    public ResponseEntity<ApiResponse<CampaWorkService.RandomResult>> randomAssign(@RequestBody CampaWorkService.RandomRequest req) {
        try {
            return ApiResponse.ok(service.randomAssign(current.get(), req));
        } catch (Exception ex) {
            return ApiResponse.fail("CampaWorkController.randomAssign", ex);
        }
    }

    /** Handles the performance operation. */
    @GetMapping("/performance")
    public ResponseEntity<ApiResponse<List<PerformanceService.PersonScore>>> performance(@RequestParam(required = false) String finYear,
            @RequestParam(required = false) String state) {
        try {
            return ApiResponse.ok(performance.people(current.get(), finYear, state));
        } catch (Exception ex) {
            return ApiResponse.fail("CampaWorkController.performance", ex);
        }
    }
    /** Provides the viewer helper used by this controller. */

    private void viewer() {
        Role r = current.get().getRole();
        if (!(r.isTpme() || r == Role.NATIONAL_ADMIN || r == Role.CEO || r == Role.STATE_REVIEWER || r == Role.DFO))
            throw ApiException.forbidden("Not allowed");
    }
}
