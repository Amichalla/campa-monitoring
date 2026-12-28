package in.gov.campa.monitoring.controller;

import org.springframework.http.ResponseEntity;
import in.gov.campa.monitoring.dto.ApiResponse;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.Activity;
import in.gov.campa.monitoring.repository.ActivityRepository;
import in.gov.campa.monitoring.security.CurrentUser;
import in.gov.campa.monitoring.service.ActivityService;

@RestController
@RequestMapping("/api/activities")
public class ActivityController {
    /** Provides the set.of helper used by this controller. */
    private static final Set<String> CATEGORIES = Set.of("MANDATORY", "NPV", "OTHER");

    private final ActivityRepository activities;
    private final ActivityService service;
    private final CurrentUser current;

    /**
     * Creates the activity controller and initializes its dependencies.
     *
     * @param activities repository used to access activity records
     * @param service service used to synchronize and retrieve activity data
     * @param current provider for the authenticated current user
     */
    public ActivityController(ActivityRepository activities, ActivityService service, CurrentUser current) {
        this.activities = activities;
        this.service = service;
        this.current = current;
    }

    /**
     * Represents the request payload used to create or update an activity.
     */
    public record ActivityRequest(String code, String name, String category, String groupName, String workType, String unit) {}

    /**
     * Retrieves all active activities ordered by category, group name, and name.
     *
     * @return the active activity list
     */
    @GetMapping
    public ResponseEntity<ApiResponse<List<Activity>>> list() {
        try {
            return ApiResponse.ok(activities.findByActiveTrueOrderByCategoryAscGroupNameAscNameAsc());
        } catch (Exception ex) {
            return ApiResponse.fail("ActivityController.list", ex);
        }
    }

    /**
     * Synchronizes activity data from the CAMPA API for a financial year.
     *
     * @param finYear optional financial year to synchronize
     * @return synchronization counts and status details
     * @throws ApiException when the current user is not authorized
     */
    @PostMapping("/sync")
    public ResponseEntity<ApiResponse<ActivityService.SyncResult>> sync(@RequestParam(required = false) String finYear) {
        try {
            var me = current.get();
            if (!Role.NATIONAL.contains(me.getRole()) && me.getRole() != Role.FACILITATOR)
                throw ApiException.forbidden("Only National admin or facilitators can sync activities");
            return ApiResponse.ok(service.syncFromCampa(finYear));
        } catch (Exception ex) {
            return ApiResponse.fail("ActivityController.sync", ex);
        }
    }

    /**
     * Retrieves the available CAMPA logframe data.
     *
     * @return the logframe data as a JSON document
     */
    @GetMapping("/logframes")
    public ResponseEntity<ApiResponse<JsonNode>> logframes() {
        try {
            return ApiResponse.ok(service.logframes());
        } catch (Exception ex) {
            return ApiResponse.fail("ActivityController.logframes", ex);
        }
    }

    /**
     * Creates a custom activity for use in National logbook forms.
     *
     * @param r activity details supplied in the request body
     * @return the newly created activity
     * @throws ApiException when the user is unauthorized or the request is invalid
     */
    @PostMapping
    @Transactional
    public ResponseEntity<ApiResponse<Activity>> create(@RequestBody ActivityRequest r) {
        try {
            requireNational();
            Activity a = new Activity();
            String code = r.code() == null || r.code().isBlank() ? "CUSTOM-" + System.currentTimeMillis() : r.code().trim().toUpperCase(Locale.ROOT);
            if (activities.findByCode(code).isPresent()) throw ApiException.badRequest("Activity code '" + code + "' already exists");
            a.setCode(code);
            a.setSource("CUSTOM");
            apply(a, r);
            return ApiResponse.ok(activities.save(a));
        } catch (Exception ex) {
            return ApiResponse.fail("ActivityController.create", ex);
        }
    }

    /**
     * Updates the details of an existing activity.
     *
     * @param id identifier of the activity to update
     * @param r updated activity details
     * @return the updated activity
     * @throws ApiException when the user is unauthorized or the activity is not found
     */
    @PutMapping("/{id}")
    @Transactional
    public ResponseEntity<ApiResponse<Activity>> update(@PathVariable Long id, @RequestBody ActivityRequest r) {
        try {
            requireNational();
            Activity a = activities.findById(id).orElseThrow(() -> ApiException.notFound("Activity"));
            apply(a, r);
            return ApiResponse.ok(a);
        } catch (Exception ex) {
            return ApiResponse.fail("ActivityController.update", ex);
        }
    }

    /**
     * Deactivates an activity while preserving its existing inspections and forms.
     *
     * @param id identifier of the activity to deactivate
     * @throws ApiException when the user is unauthorized or the activity is not found
     */
    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<ApiResponse<Void>> deactivate(@PathVariable Long id) {
        try {
            requireNational();
            activities.findById(id).orElseThrow(() -> ApiException.notFound("Activity")).setActive(false);
            return ApiResponse.ok(null);
        } catch (Exception ex) {
            return ApiResponse.fail("ActivityController.deactivate", ex);
        }
    }

    /**
     * Validates and applies request values to an activity entity.
     *
     * @param a activity entity to update
     * @param r source values from the request
     * @throws ApiException when required or category values are invalid
     */
    private void apply(Activity a, ActivityRequest r) {
        if (r.name() == null || r.name().isBlank()) throw ApiException.badRequest("Activity name is required");
        a.setName(r.name().trim());
        String cat = r.category() == null || r.category().isBlank() ? "OTHER" : r.category().trim().toUpperCase(Locale.ROOT);
        if (!CATEGORIES.contains(cat)) throw ApiException.badRequest("Category must be MANDATORY, NPV or OTHER");
        a.setCategory(cat);
        a.setGroupName(blankToNull(r.groupName()));
        a.setWorkType(blankToNull(r.workType()));
        a.setUnit(blankToNull(r.unit()));
        a.setActive(true);
        a.setSyncedAt(Instant.now());
    }

    /**
     * Converts a blank string to null and trims surrounding whitespace otherwise.
     *
     * @param s string to normalize
     * @return normalized string, or null when the input is blank
     */
    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /**
     * Ensures that the current user has a National role.
     *
     * @throws ApiException when the current user cannot manage activities
     */
    private void requireNational() {
        if (!Role.NATIONAL.contains(current.get().getRole()))
            throw ApiException.forbidden("Only National (CEO / National admin) can manage activities");
    }
}