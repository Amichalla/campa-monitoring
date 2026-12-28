package in.gov.campa.monitoring.controller.apo;

import in.gov.campa.monitoring.dto.ApiResponse;
import java.util.List;

import in.gov.campa.monitoring.dto.apo.ApoDtos.AuditView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.GenerateRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.JobView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PackageActivityRow;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PackageView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PageView;
import in.gov.campa.monitoring.service.apo.PackageGenerationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Package 1 / Package 2 generation. POST returns 202 with the job (or 200 with the equivalent existing job); clients poll
 * the job until COMPLETED. An optional {@code Idempotency-Key} header makes client retries safe.
 */
@RestController
@RequestMapping("/api/packages")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('NATIONAL_ADMIN','CEO','STATE_REVIEWER')")
public class ApoPackageController {
    private final PackageGenerationService generation;
    private final ApoAccess access;

    @PostMapping("/generate")
    public ResponseEntity<ApiResponse<JobView>> generate(@Valid @RequestBody GenerateRequest r,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
        try {
            access.requireState(r.stateId());
            JobView job = generation.request(r, idempotencyKey, access.userId());
            return ApiResponse.of(ResponseEntity.status(job.deduplicated() ? HttpStatus.OK : HttpStatus.ACCEPTED).body(job));
        } catch (Exception ex) {
            return ApiResponse.fail("ApoPackageController.generate", ex);
        }
    }

    @GetMapping("/jobs/{jobId}")
    public ResponseEntity<ApiResponse<JobView>> job(@PathVariable Long jobId) {
        try {
            JobView j = generation.job(jobId);
            access.requireState(j.stateId());
            return ApiResponse.ok(j);
        } catch (Exception ex) {
            return ApiResponse.fail("ApoPackageController.job", ex);
        }
    }

    @GetMapping("/jobs")
    public ResponseEntity<ApiResponse<List<JobView>>> jobs(@RequestParam Integer stateId) {
        try {
            access.requireState(stateId);
            return ApiResponse.ok(generation.jobs(stateId));
        } catch (Exception ex) {
            return ApiResponse.fail("ApoPackageController.jobs", ex);
        }
    }

    @GetMapping("/jobs/{jobId}/audit")
    public ResponseEntity<ApiResponse<List<AuditView>>> audit(@PathVariable Long jobId) {
        try {
            access.requireState(generation.job(jobId).stateId());
            return ApiResponse.ok(generation.audit(jobId));
        } catch (Exception ex) {
            return ApiResponse.fail("ApoPackageController.audit", ex);
        }
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<PackageView>>> packages(@RequestParam Integer stateId, @RequestParam(required = false) String referenceFinancialYear) {
        try {
            access.requireState(stateId);
            return ApiResponse.ok(generation.packages(stateId, referenceFinancialYear));
        } catch (Exception ex) {
            return ApiResponse.fail("ApoPackageController.packages", ex);
        }
    }

    @GetMapping("/{packageId}")
    public ResponseEntity<ApiResponse<PackageView>> pkg(@PathVariable Long packageId) {
        try {
            PackageView p = generation.pkg(packageId);
            access.requireState(p.stateId());
            return ApiResponse.ok(p);
        } catch (Exception ex) {
            return ApiResponse.fail("ApoPackageController.pkg", ex);
        }
    }

    @GetMapping("/{packageId}/activities")
    public ResponseEntity<ApiResponse<PageView<PackageActivityRow>>> activities(@PathVariable Long packageId, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "100") int size) {
        try {
            access.requireState(generation.pkg(packageId).stateId());
            return ApiResponse.ok(generation.activities(packageId, page, size));
        } catch (Exception ex) {
            return ApiResponse.fail("ApoPackageController.activities", ex);
        }
    }
}
