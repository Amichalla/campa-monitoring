package in.gov.campa.monitoring.controller;

import org.springframework.http.ResponseEntity;
import in.gov.campa.monitoring.dto.ApiResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.dto.ScheduleDto;
import in.gov.campa.monitoring.dto.ScheduleRequest;
import in.gov.campa.monitoring.repository.CampaWorkRepository;
import in.gov.campa.monitoring.repository.UserRepository;
import in.gov.campa.monitoring.security.CurrentUser;
import in.gov.campa.monitoring.security.MonitoringAccess;
import in.gov.campa.monitoring.service.ActivityService;
import in.gov.campa.monitoring.service.ScheduleService;
import in.gov.campa.monitoring.service.SelectionService;

/** National Authority: random-selection date configuration per State/UT + package + cycle. */
@RestController
@RequestMapping("/api/monitoring/schedules")
public class ScheduleController {
    private final ScheduleService schedules;
    private final SelectionService selection;
    private final CurrentUser current;
    private final MonitoringAccess access;
    private final CampaWorkRepository works;
    private final in.gov.campa.monitoring.serviceImpl.WorkQueryCache workCache;
    private final UserRepository users;
    private final ActivityService activities;
    private final in.gov.campa.monitoring.service.AssignmentService assignments;

    /** Creates the Schedule controller and initializes its dependencies. */
    public ScheduleController(ScheduleService schedules, SelectionService selection, CurrentUser current, MonitoringAccess access,
            CampaWorkRepository works, UserRepository users, ActivityService activities,
            in.gov.campa.monitoring.serviceImpl.WorkQueryCache workCache, in.gov.campa.monitoring.service.AssignmentService assignments) {
        this.assignments = assignments;
        this.workCache = workCache;
        this.schedules = schedules;
        this.selection = selection;
        this.current = current;
        this.access = access;
        this.works = works;
        this.users = users;
        this.activities = activities;
    }

    /** Handles the list operation. */
    @GetMapping
    public ResponseEntity<ApiResponse<List<ScheduleDto>>> list() {
        try {
            return ApiResponse.ok(schedules.list(current.get()));
        } catch (Exception ex) {
            return ApiResponse.fail("ScheduleController.list", ex);
        }
    }

    /** Dropdown data for the schedule form: states, cycles, TPM&E entities and log-frame activities. */
    @GetMapping("/options")
    public ResponseEntity<ApiResponse<Map<String, Object>>> options() {
        try {
            in.gov.campa.monitoring.jpa.AppUser actor = current.get();
            access.requireNationalOrState(actor);
            boolean state = actor.getRole() == Role.STATE_REVIEWER;
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("states", workCache.<List<Object[]>>get("stateCounts", works::stateCounts).stream()
                    .filter(o -> !state || String.valueOf(o[1]).equalsIgnoreCase(String.valueOf(actor.getStateName())))
                    .map(o -> Map.of("id", o[0], "name", o[1] == null ? "State " + o[0] : o[1], "works", o[2])).toList());
            out.put("cycles", works.finYears());
            // Monitoring Entities with an ACTIVE State contract (Stage 2/3); legacy facilitators stay selectable for National.
            List<Map<String, Object>> entities = new java.util.ArrayList<>();
            java.util.Set<Long> seen = new java.util.HashSet<>();
            for (var a : assignments.list(actor)) {
                if (!"ACTIVE".equals(String.valueOf(a.status())) || a.facilitator() == null || !seen.add(a.facilitator().id())) continue;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", a.facilitator().id());
                m.put("name", a.entityName());
                m.put("organisation", a.entityName());
                m.put("stateName", a.stateName());
                m.put("packageNos", a.packageNos());
                m.put("cycle", a.cycle());
                m.put("assignmentId", a.id());
                entities.add(m);
            }
            if (!state) users.findByRoleOrderByFullNameAsc(Role.FACILITATOR).stream().filter(u -> u.isActive() && seen.add(u.getId()))
                    .forEach(u -> {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("id", u.getId());
                        m.put("name", u.getFullName());
                        m.put("organisation", u.getOrganisation() == null ? "" : u.getOrganisation());
                        entities.add(m);
                    });
            out.put("entities", entities);
            JsonNode lf = activities.logframes().path("activities");
            out.put("logframes", java.util.stream.StreamSupport.stream(lf.spliterator(), false)
                    .map(a -> Map.of("code", a.path("code").asText(), "name", a.path("name").asText())).toList());
            return ApiResponse.ok(out);
        } catch (Exception ex) {
            return ApiResponse.fail("ScheduleController.options", ex);
        }
    }

    /** Handles the get operation. */
    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<ScheduleDto>> get(@PathVariable Long id) {
        try {
            return ApiResponse.ok(schedules.get(current.get(), id));
        } catch (Exception ex) {
            return ApiResponse.fail("ScheduleController.get", ex);
        }
    }

    /** Handles the create operation. */
    @PostMapping
    public ResponseEntity<ApiResponse<ScheduleDto>> create(@Valid @RequestBody ScheduleRequest req) {
        try {
            return ApiResponse.ok(schedules.create(current.get(), req));
        } catch (Exception ex) {
            return ApiResponse.fail("ScheduleController.create", ex);
        }
    }

    /** Handles the revise operation. */
    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<ScheduleDto>> revise(@PathVariable Long id, @Valid @RequestBody ScheduleRequest req) {
        try {
            return ApiResponse.ok(schedules.revise(current.get(), id, req));
        } catch (Exception ex) {
            return ApiResponse.fail("ScheduleController.revise", ex);
        }
    }

    /** Handles the delete operation. */
    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        try {
            schedules.delete(current.get(), id);
            return ApiResponse.ok(null);
        } catch (Exception ex) {
            return ApiResponse.fail("ScheduleController.delete", ex);
        }
    }

    /** Runs a due selection immediately (otherwise the hourly job picks it up). */
    @PostMapping("/{id}/run")
    public ResponseEntity<ApiResponse<ScheduleDto>> run(@PathVariable Long id) {
        try {
            return ApiResponse.ok(selection.runNow(current.get(), id));
        } catch (Exception ex) {
            return ApiResponse.fail("ScheduleController.run", ex);
        }
    }
}
