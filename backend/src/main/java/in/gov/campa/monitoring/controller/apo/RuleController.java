package in.gov.campa.monitoring.controller.apo;

import org.springframework.http.ResponseEntity;
import in.gov.campa.monitoring.dto.ApiResponse;
import java.util.List;

import in.gov.campa.monitoring.dto.apo.ApoDtos.ExclusionRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.ExclusionRetireRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.ExclusionView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PageView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PreviewRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PreviewResponse;
import in.gov.campa.monitoring.dto.apo.ApoDtos.ReferenceMappingView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.RuleChangeResult;
import in.gov.campa.monitoring.dto.apo.ApoDtos.RuleGroupRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.RuleGroupSummary;
import in.gov.campa.monitoring.dto.apo.ApoDtos.RuleGroupView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.RuleVersionView;
import in.gov.campa.monitoring.service.apo.RuleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Activity filtering rules. Reads: national roles. Rule changes: National Admin. Protected "Not covered in APO"
 * exclusions: National Admin with an approval reference (every change is an immutable, audited rule version).
 */
@RestController
@RequestMapping("/api/rules")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('NATIONAL_ADMIN','CEO')")
public class RuleController {
    private final RuleService rules;
    private final ApoAccess access;

    public record ReasonRequest(String reason) {}

    @GetMapping("/groups")
    public ResponseEntity<ApiResponse<List<RuleGroupSummary>>> groups() {
        try {
            return ApiResponse.ok(rules.groups());
        } catch (Exception ex) {
            return ApiResponse.fail("RuleController.groups", ex);
        }
    }

    @GetMapping("/groups/{id}")
    public ResponseEntity<ApiResponse<RuleGroupView>> group(@PathVariable Long id) {
        try {
            return ApiResponse.ok(rules.group(id));
        } catch (Exception ex) {
            return ApiResponse.fail("RuleController.group", ex);
        }
    }

    @PostMapping("/groups")
    @PreAuthorize("hasRole('NATIONAL_ADMIN')")
    public ResponseEntity<ApiResponse<RuleChangeResult>> create(@Valid @RequestBody RuleGroupRequest r) {
        try {
            return ApiResponse.ok(rules.create(r, access.userId()), HttpStatus.CREATED);
        } catch (Exception ex) {
            return ApiResponse.fail("RuleController.create", ex);
        }
    }

    @PutMapping("/groups/{id}")
    @PreAuthorize("hasRole('NATIONAL_ADMIN')")
    public ResponseEntity<ApiResponse<RuleChangeResult>> update(@PathVariable Long id, @Valid @RequestBody RuleGroupRequest r) {
        try {
            return ApiResponse.ok(rules.update(id, r, access.userId()));
        } catch (Exception ex) {
            return ApiResponse.fail("RuleController.update", ex);
        }
    }

    @PostMapping("/groups/{id}/activate")
    @PreAuthorize("hasRole('NATIONAL_ADMIN')")
    public ResponseEntity<ApiResponse<RuleChangeResult>> activate(@PathVariable Long id, @RequestBody(required = false) ReasonRequest r) {
        try {
            return ApiResponse.ok(rules.activate(id, r == null ? null : r.reason(), access.userId()));
        } catch (Exception ex) {
            return ApiResponse.fail("RuleController.activate", ex);
        }
    }

    @PostMapping("/groups/{id}/deactivate")
    @PreAuthorize("hasRole('NATIONAL_ADMIN')")
    public ResponseEntity<ApiResponse<RuleChangeResult>> deactivate(@PathVariable Long id, @RequestBody(required = false) ReasonRequest r) {
        try {
            return ApiResponse.ok(rules.deactivate(id, r == null ? null : r.reason(), access.userId()));
        } catch (Exception ex) {
            return ApiResponse.fail("RuleController.deactivate", ex);
        }
    }

    @GetMapping("/groups/{id}/versions")
    public ResponseEntity<ApiResponse<PageView<RuleVersionView>>> groupVersions(@PathVariable Long id, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        try {
            return ApiResponse.ok(rules.versions(id, page, size));
        } catch (Exception ex) {
            return ApiResponse.fail("RuleController.groupVersions", ex);
        }
    }

    @PostMapping("/preview")
    public ResponseEntity<ApiResponse<PreviewResponse>> preview(@Valid @RequestBody PreviewRequest r) {
        try {
            return ApiResponse.ok(rules.preview(r));
        } catch (Exception ex) {
            return ApiResponse.fail("RuleController.preview", ex);
        }
    }

    @GetMapping("/versions")
    public ResponseEntity<ApiResponse<PageView<RuleVersionView>>> versions(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        try {
            return ApiResponse.ok(rules.versions(null, page, size));
        } catch (Exception ex) {
            return ApiResponse.fail("RuleController.versions", ex);
        }
    }

    @GetMapping("/exclusions")
    public ResponseEntity<ApiResponse<List<ExclusionView>>> exclusions(@RequestParam(defaultValue = "false") boolean includeRetired) {
        try {
            return ApiResponse.ok(rules.exclusions(includeRetired));
        } catch (Exception ex) {
            return ApiResponse.fail("RuleController.exclusions", ex);
        }
    }

    @PostMapping("/exclusions")
    @PreAuthorize("hasRole('NATIONAL_ADMIN')")
    public ResponseEntity<ApiResponse<ExclusionView>> addExclusion(@Valid @RequestBody ExclusionRequest r) {
        try {
            return ApiResponse.ok(rules.addExclusion(r, access.userId()), HttpStatus.CREATED);
        } catch (Exception ex) {
            return ApiResponse.fail("RuleController.addExclusion", ex);
        }
    }

    @PostMapping("/exclusions/{id}/retire")
    @PreAuthorize("hasRole('NATIONAL_ADMIN')")
    public ResponseEntity<ApiResponse<ExclusionView>> retireExclusion(@PathVariable Long id, @Valid @RequestBody ExclusionRetireRequest r) {
        try {
            return ApiResponse.ok(rules.retireExclusion(id, r, access.userId()));
        } catch (Exception ex) {
            return ApiResponse.fail("RuleController.retireExclusion", ex);
        }
    }

    @GetMapping("/reference-mappings")
    public ResponseEntity<ApiResponse<List<ReferenceMappingView>>> referenceMappings() {
        try {
            return ApiResponse.ok(rules.referenceMappings());
        } catch (Exception ex) {
            return ApiResponse.fail("RuleController.referenceMappings", ex);
        }
    }

    @PostMapping("/reference-mappings/{code}/apply")
    @PreAuthorize("hasRole('NATIONAL_ADMIN')")
    public ResponseEntity<ApiResponse<RuleChangeResult>> applyReference(@PathVariable String code) {
        try {
            return ApiResponse.ok(rules.applyReferenceMapping(code, access.userId()));
        } catch (Exception ex) {
            return ApiResponse.fail("RuleController.applyReference", ex);
        }
    }
}
