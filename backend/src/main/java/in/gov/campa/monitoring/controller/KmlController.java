package in.gov.campa.monitoring.controller;

import in.gov.campa.monitoring.dto.ApiResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.KmlDoc;
import in.gov.campa.monitoring.security.CurrentUser;
import in.gov.campa.monitoring.service.KmlLandService;
import in.gov.campa.monitoring.service.KmlOverlapIndex;
import in.gov.campa.monitoring.service.KmlService;

/** KML boundaries of APO works (PARIVESH DMS), their details and overlaps with other works' boundaries. */
@RestController
@RequestMapping("/api/kml")
public class KmlController {
    private final KmlService service;
    private final KmlOverlapIndex overlapIndex;
    private final KmlLandService land;
    private final CurrentUser current;

    /** Creates the Kml controller and initializes its dependencies. */
    public KmlController(KmlService service, KmlOverlapIndex overlapIndex, KmlLandService land, CurrentUser current) {
        this.service = service;
        this.overlapIndex = overlapIndex;
        this.land = land;
        this.current = current;
    }

    /** All KMLs of a work, parsed, with overlaps (also cached by the app for offline inspections). */
    @GetMapping("/work/{workId}")
    public ResponseEntity<ApiResponse<KmlService.WorkKml>> work(@PathVariable Long workId) {
        try {
            return ApiResponse.ok(service.forWork(workId, withMoney(viewer())));
        } catch (Exception ex) {
            return ApiResponse.fail("KmlController.work", ex);
        }
    }

    /** Handles the get operation. */
    @GetMapping("/{uuid}")
    public ResponseEntity<ApiResponse<KmlService.KmlDetail>> get(@PathVariable String uuid, @RequestParam(required = false) Long workId) {
        try {
            return ApiResponse.ok(service.get(uuid(uuid), workId, withMoney(viewer())));
        } catch (Exception ex) {
            return ApiResponse.fail("KmlController.get", ex);
        }
    }

    /** Re-checks overlaps (poll while the division's KMLs are still being indexed). */
    @GetMapping("/{uuid}/overlaps")
    public ResponseEntity<ApiResponse<KmlService.Overlaps>> overlaps(@PathVariable String uuid) {
        try {
            return ApiResponse.ok(service.overlaps(uuid(uuid), withMoney(viewer())));
        } catch (Exception ex) {
            return ApiResponse.fail("KmlController.overlaps", ex);
        }
    }

    /** The original KML file (opens in Google Earth / QGIS). */
    @GetMapping("/{uuid}/file")
    public ResponseEntity<?> file(@PathVariable String uuid) {
        try {
            viewer();
            KmlDoc d = service.raw(uuid(uuid));
            String name = d.getName() == null || d.getName().isBlank() ? d.getUuid() + ".kml" : d.getName();
            if (!name.toLowerCase().endsWith(".kml")) name += ".kml";
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name, StandardCharsets.UTF_8).build().toString())
                    .contentType(MediaType.parseMediaType("application/vnd.google-earth.kml+xml"))
                    .body(d.getContent().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            return ApiResponse.fail("KmlController.file", ex);
        }
    }

    /** National admin: download and index every KML of a State (or one division) in the background. */
    @PostMapping("/index")
    public ResponseEntity<ApiResponse<Map<String, Object>>> index(@RequestParam Integer stateId, @RequestParam(required = false) Long divId) {
        try {
            if (current.get().getRole() != Role.NATIONAL_ADMIN) throw ApiException.forbidden("Only National admin can index KMLs");
            if (divId != null) return ApiResponse.ok(Map.of("divisions", 1, "progress", service.indexDivision(stateId, divId)));
            return ApiResponse.ok(Map.of("divisions", service.indexState(stateId)));
        } catch (Exception ex) {
            return ApiResponse.fail("KmlController.index", ex);
        }
    }

    /** Handles the stats operation. */
    @GetMapping("/stats")
    public ResponseEntity<ApiResponse<Map<String, Object>>> stats() {
        try {
            viewer();
            return ApiResponse.ok(service.stats());
        } catch (Exception ex) {
            return ApiResponse.fail("KmlController.stats", ex);
        }
    }

    /** Activity-wise count of KMLs overlapping other boundaries (National / CEO / State / DFO; scoped by role). */
    @GetMapping("/overlap-summary")
    public ResponseEntity<ApiResponse<KmlOverlapIndex.Summary>> overlapSummary(@RequestParam(required = false) Integer stateId,
            @RequestParam(required = false) Long divId, @RequestParam(required = false) String finYear,
            @RequestParam(defaultValue = "true") boolean otherWorks) {
        try {
            return ApiResponse.ok(overlapIndex.summary(reviewer(), new KmlOverlapIndex.Scope(stateId, divId, blank(finYear), otherWorks)));
        } catch (Exception ex) {
            return ApiResponse.fail("KmlController.overlapSummary", ex);
        }
    }

    /** KMLs of one activity that overlap other boundaries (blank activity = all), worst overlap first. */
    @GetMapping("/overlap-list")
    public ResponseEntity<ApiResponse<KmlOverlapIndex.Rows>> overlapList(@RequestParam(required = false) String activity,
            @RequestParam(required = false) Integer stateId, @RequestParam(required = false) Long divId,
            @RequestParam(required = false) String finYear, @RequestParam(required = false) String kind,
            @RequestParam(defaultValue = "true") boolean otherWorks) {
        try {
            return ApiResponse.ok(overlapIndex.list(reviewer(), new KmlOverlapIndex.Scope(stateId, divId, blank(finYear), otherWorks), activity, kind));
        } catch (Exception ex) {
            return ApiResponse.fail("KmlController.overlapList", ex);
        }
    }

    /** Railway lines, roads, schools, settlements... inside / near the boundary with % of area (OpenStreetMap). */
    @GetMapping("/{uuid}/land")
    public ResponseEntity<ApiResponse<KmlLandService.Land>> land(@PathVariable String uuid, @RequestParam(defaultValue = "false") boolean refresh) {
        try {
            viewer();
            return ApiResponse.ok(land.get(uuid(uuid), refresh));
        } catch (Exception ex) {
            return ApiResponse.fail("KmlController.land", ex);
        }
    }

    /** Provides the reviewer helper used by this controller. */
    private AppUser reviewer() {
        AppUser me = current.get();
        Role r = me.getRole();
        if (!(r == Role.NATIONAL_ADMIN || r == Role.CEO || r == Role.STATE_REVIEWER || r == Role.DFO))
            throw ApiException.forbidden("Not allowed");
        return me;
    }

    /** Provides the blank helper used by this controller. */
    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /** Provides the viewer helper used by this controller. */
    private AppUser viewer() {
        AppUser me = current.get();
        Role r = me.getRole();
        if (!(r.isTpme() || r == Role.NATIONAL_ADMIN || r == Role.CEO || r == Role.STATE_REVIEWER || r == Role.DFO))
            throw ApiException.forbidden("Not allowed");
        return me;
    }

    /** TPM&E field users see physical targets only (no fund figures), as on the works pages. */
    private static boolean withMoney(AppUser me) {
        return !me.getRole().isTpme();
    }

    /** Provides the uuid helper used by this controller. */
    private static String uuid(String s) {
        if (s == null || !s.matches("[A-Za-z0-9-]{8,64}")) throw ApiException.badRequest("Invalid KML id");
        return s;
    }
}
