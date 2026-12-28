package in.gov.campa.monitoring.controller.apo;

import org.springframework.http.ResponseEntity;
import in.gov.campa.monitoring.dto.ApiResponse;
import java.util.List;

import in.gov.campa.monitoring.dto.apo.ApoDtos.PolicyRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PolicyView;
import in.gov.campa.monitoring.service.apo.PackagePolicyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Versioned package-year policies; a new version applies to generations requested afterwards. */
@RestController
@RequestMapping("/api/package-policies")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('NATIONAL_ADMIN','CEO','STATE_REVIEWER')")
public class PackagePolicyController {
    private final PackagePolicyService policies;
    private final ApoAccess access;

    @GetMapping("/current")
    public ResponseEntity<ApiResponse<PolicyView>> current() {
        try {
            return ApiResponse.ok(policies.current());
        } catch (Exception ex) {
            return ApiResponse.fail("PackagePolicyController.current", ex);
        }
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<PolicyView>>> history() {
        try {
            return ApiResponse.ok(policies.history());
        } catch (Exception ex) {
            return ApiResponse.fail("PackagePolicyController.history", ex);
        }
    }

    @PostMapping
    @PreAuthorize("hasRole('NATIONAL_ADMIN')")
    public ResponseEntity<ApiResponse<PolicyView>> create(@Valid @RequestBody PolicyRequest r) {
        try {
            return ApiResponse.ok(policies.create(r, access.userId()), HttpStatus.CREATED);
        } catch (Exception ex) {
            return ApiResponse.fail("PackagePolicyController.create", ex);
        }
    }
}
