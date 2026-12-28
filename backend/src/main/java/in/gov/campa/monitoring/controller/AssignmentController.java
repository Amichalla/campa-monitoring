package in.gov.campa.monitoring.controller;

import org.springframework.http.ResponseEntity;
import in.gov.campa.monitoring.dto.ApiResponse;
import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;

import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.dto.AssignmentDtos.ActionResult;
import in.gov.campa.monitoring.dto.AssignmentDtos.ActivationRequest;
import in.gov.campa.monitoring.dto.AssignmentDtos.AssignmentRequest;
import in.gov.campa.monitoring.dto.AssignmentDtos.AssignmentView;
import in.gov.campa.monitoring.dto.AssignmentDtos.CloseRequest;
import in.gov.campa.monitoring.dto.AssignmentDtos.DisableRequest;
import in.gov.campa.monitoring.dto.AssignmentDtos.EntityRequest;
import in.gov.campa.monitoring.dto.AssignmentDtos.EntityStatusRequest;
import in.gov.campa.monitoring.dto.AssignmentDtos.EntityView;
import in.gov.campa.monitoring.dto.AssignmentDtos.ExtendRequest;
import in.gov.campa.monitoring.dto.AssignmentDtos.PackageAllocationRequest;
import in.gov.campa.monitoring.dto.AssignmentDtos.ReplaceFacilitatorRequest;
import in.gov.campa.monitoring.dto.AssignmentDtos.RestoreRequest;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.AuditLog;
import in.gov.campa.monitoring.jpa.FieldSession;
import in.gov.campa.monitoring.jpa.OutboundMessage;
import in.gov.campa.monitoring.repository.OutboundMessageRepository;
import in.gov.campa.monitoring.security.CurrentUser;
import in.gov.campa.monitoring.service.AssignmentService;
import in.gov.campa.monitoring.service.AuditService;
import in.gov.campa.monitoring.service.FieldSessionService;
import in.gov.campa.monitoring.service.MonitoringEntityService;

/**
 * Monitoring Entity master (National), State/UT contracts and assignments, the audit trail, outbound messages and
 * field-day sessions.
 */
@RestController
@RequestMapping("/api")
public class AssignmentController {
    private final MonitoringEntityService entities;
    private final AssignmentService assignments;
    private final AuditService audit;
    private final FieldSessionService sessions;
    private final OutboundMessageRepository messages;
    private final CurrentUser current;
    private final in.gov.campa.monitoring.service.PackageSiteAdditionService siteAdditions;

    public AssignmentController(MonitoringEntityService entities, AssignmentService assignments, AuditService audit,
            FieldSessionService sessions, OutboundMessageRepository messages, CurrentUser current,
            in.gov.campa.monitoring.service.PackageSiteAdditionService siteAdditions) {
        this.siteAdditions = siteAdditions;
        this.entities = entities;
        this.assignments = assignments;
        this.audit = audit;
        this.sessions = sessions;
        this.messages = messages;
        this.current = current;
    }

    // ------------------------------------------------------------------ Monitoring Entity master

    @GetMapping("/entities")
    public ResponseEntity<ApiResponse<List<EntityView>>> entities() {
        try {
            return ApiResponse.ok(entities.list(current.get()));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.entities", ex);
        }
    }

    @GetMapping("/entities/{id}")
    public ResponseEntity<ApiResponse<EntityView>> entity(@PathVariable Long id) {
        try {
            return ApiResponse.ok(entities.get(current.get(), id));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.entity", ex);
        }
    }

    @PostMapping("/entities")
    public ResponseEntity<ApiResponse<EntityView>> createEntity(@Valid @RequestBody EntityRequest r) {
        try {
            return ApiResponse.ok(entities.create(current.get(), r));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.createEntity", ex);
        }
    }

    @PutMapping("/entities/{id}")
    public ResponseEntity<ApiResponse<EntityView>> updateEntity(@PathVariable Long id, @Valid @RequestBody EntityRequest r) {
        try {
            return ApiResponse.ok(entities.update(current.get(), id, r));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.updateEntity", ex);
        }
    }

    @PostMapping("/entities/{id}/status")
    public ResponseEntity<ApiResponse<EntityView>> entityStatus(@PathVariable Long id, @Valid @RequestBody EntityStatusRequest r) {
        try {
            return ApiResponse.ok(entities.changeStatus(current.get(), id, r));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.entityStatus", ex);
        }
    }

    // ------------------------------------------------------------------ State/UT assignments

    @GetMapping("/assignments")
    public ResponseEntity<ApiResponse<List<AssignmentView>>> assignments() {
        try {
            return ApiResponse.ok(assignments.list(current.get()));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.assignments", ex);
        }
    }

    @GetMapping("/assignments/options")
    public ResponseEntity<ApiResponse<Map<String, Object>>> options() {
        try {
            return ApiResponse.ok(assignments.options(current.get()));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.options", ex);
        }
    }

    @GetMapping("/assignments/{id}")
    public ResponseEntity<ApiResponse<AssignmentView>> assignment(@PathVariable Long id) {
        try {
            return ApiResponse.ok(assignments.get(current.get(), id));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.assignment", ex);
        }
    }

    @PostMapping("/assignments")
    public ResponseEntity<ApiResponse<ActionResult>> create(@Valid @RequestBody AssignmentRequest r) {
        try {
            return ApiResponse.ok(assignments.create(current.get(), r));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.create", ex);
        }
    }

    @PutMapping("/assignments/{id}")
    public ResponseEntity<ApiResponse<AssignmentView>> update(@PathVariable Long id, @Valid @RequestBody AssignmentRequest r) {
        try {
            return ApiResponse.ok(assignments.update(current.get(), id, r));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.update", ex);
        }
    }

    @PostMapping("/assignments/{id}/packages")
    public ResponseEntity<ApiResponse<AssignmentView>> allocate(@PathVariable Long id, @Valid @RequestBody PackageAllocationRequest r) {
        try {
            return ApiResponse.ok(assignments.allocatePackages(current.get(), id, r));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.allocate", ex);
        }
    }

    @PostMapping("/assignments/{id}/submit")
    public ResponseEntity<ApiResponse<AssignmentView>> submit(@PathVariable Long id) {
        try {
            return ApiResponse.ok(assignments.submitForActivation(current.get(), id));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.submit", ex);
        }
    }

    @PostMapping("/assignments/{id}/activation")
    public ResponseEntity<ApiResponse<ActionResult>> activation(@PathVariable Long id, @Valid @RequestBody ActivationRequest r) {
        try {
            return ApiResponse.ok(assignments.activate(current.get(), id, r));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.activation", ex);
        }
    }

    @PostMapping("/assignments/{id}/disable")
    public ResponseEntity<ApiResponse<AssignmentView>> disable(@PathVariable Long id, @Valid @RequestBody DisableRequest r) {
        try {
            return ApiResponse.ok(assignments.disable(current.get(), id, r));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.disable", ex);
        }
    }

    @PostMapping("/assignments/{id}/restore")
    public ResponseEntity<ApiResponse<AssignmentView>> restore(@PathVariable Long id, @Valid @RequestBody RestoreRequest r) {
        try {
            return ApiResponse.ok(assignments.restore(current.get(), id, r));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.restore", ex);
        }
    }

    @PostMapping("/assignments/{id}/facilitator")
    public ResponseEntity<ApiResponse<ActionResult>> replaceFacilitator(@PathVariable Long id, @Valid @RequestBody ReplaceFacilitatorRequest r) {
        try {
            return ApiResponse.ok(assignments.replaceFacilitator(current.get(), id, r));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.replaceFacilitator", ex);
        }
    }

    @PostMapping("/assignments/{id}/extend")
    public ResponseEntity<ApiResponse<AssignmentView>> extend(@PathVariable Long id, @Valid @RequestBody ExtendRequest r) {
        try {
            return ApiResponse.ok(assignments.extend(current.get(), id, r));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.extend", ex);
        }
    }

    @PostMapping("/assignments/{id}/close")
    public ResponseEntity<ApiResponse<AssignmentView>> close(@PathVariable Long id, @Valid @RequestBody(required = false) CloseRequest r) {
        try {
            return ApiResponse.ok(assignments.close(current.get(), id, r));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.close", ex);
        }
    }

    @GetMapping("/assignments/{id}/audit")
    public ResponseEntity<ApiResponse<List<AuditLog>>> assignmentAudit(@PathVariable Long id) {
        try {
            assignments.get(current.get(), id);
            return ApiResponse.ok(audit.search(null, "ASSIGNMENT", id, null, 200));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.assignmentAudit", ex);
        }
    }

    // ------------------------------------------------------------------ audit trail and message log

    @GetMapping("/audit")
    public ResponseEntity<ApiResponse<List<AuditLog>>> audit(@RequestParam(required = false) String state, @RequestParam(required = false) String objectType,
            @RequestParam(required = false) String q, @RequestParam(defaultValue = "300") int limit) {
        try {
            AppUser u = current.get();
            if (u.getRole().isNational()) return ApiResponse.ok(audit.search(state, objectType, null, q, limit));
            if (u.getRole() == Role.STATE_REVIEWER) {
                if (u.getStateName() == null) return ApiResponse.ok(List.of());
                return ApiResponse.ok(audit.search(u.getStateName(), objectType, null, q, limit));
            }
            throw ApiException.forbidden("Only National and State/UT Authorities can view the audit trail");
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.audit", ex);
        }
    }

    @GetMapping("/messages")
    public ResponseEntity<ApiResponse<List<OutboundMessage>>> messages(@RequestParam(defaultValue = "200") int limit) {
        try {
            AppUser u = current.get();
            PageRequest page = PageRequest.of(0, Math.min(Math.max(limit, 1), 1000));
            return ApiResponse.ok(u.getRole().isNational() ? messages.findAllByOrderByCreatedAtDesc(page)
                    : messages.findByRecipientUserIdOrderByCreatedAtDesc(u.getId(), page));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.messages", ex);
        }
    }

    // ------------------------------------------------------------------ Stage 3: additional sites

    @GetMapping("/monitoring/packages/{id}/candidate-works")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> candidateWorks(@PathVariable Long id, @RequestParam(required = false) String q) {
        try {
            return ApiResponse.ok(siteAdditions.candidates(current.get(), id, q));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.candidateWorks", ex);
        }
    }

    public record AddSitesRequest(List<Long> workIds) {}

    @PostMapping("/monitoring/packages/{id}/sites")
    public ResponseEntity<ApiResponse<Map<String, Object>>> addSites(@PathVariable Long id, @RequestBody AddSitesRequest r) {
        try {
            return ApiResponse.ok(Map.of("added", siteAdditions.addSites(current.get(), id, r.workIds())));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.addSites", ex);
        }
    }

    // ------------------------------------------------------------------ field-day sessions

    @GetMapping("/field-sessions/current")
    public ResponseEntity<ApiResponse<Map<String, Object>>> currentSession() {
        try {
            FieldSession s = sessions.current(current.get());
            return ApiResponse.ok(s == null ? Map.of("active", false) : Map.of("active", true, "session", s));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.currentSession", ex);
        }
    }

    @PostMapping("/field-sessions/start")
    public ResponseEntity<ApiResponse<FieldSession>> start(@RequestBody(required = false) FieldSessionService.GeoPoint p) {
        try {
            return ApiResponse.ok(sessions.start(current.get(), p));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.start", ex);
        }
    }

    @PostMapping("/field-sessions/end")
    public ResponseEntity<ApiResponse<FieldSession>> end(@RequestBody(required = false) FieldSessionService.GeoPoint p) {
        try {
            return ApiResponse.ok(sessions.end(current.get(), p));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.end", ex);
        }
    }

    @GetMapping("/field-sessions")
    public ResponseEntity<ApiResponse<List<FieldSession>>> sessions(@RequestParam(defaultValue = "100") int limit) {
        try {
            return ApiResponse.ok(sessions.list(current.get(), limit));
        } catch (Exception ex) {
            return ApiResponse.fail("AssignmentController.sessions", ex);
        }
    }
}
