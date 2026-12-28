package in.gov.campa.monitoring.controller;

import org.springframework.http.ResponseEntity;
import in.gov.campa.monitoring.dto.ApiResponse;
import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import in.gov.campa.monitoring.dto.CompletenessDto;
import in.gov.campa.monitoring.dto.EvidenceRequest;
import in.gov.campa.monitoring.dto.OpenFormRequest;
import in.gov.campa.monitoring.dto.OtpSentDto;
import in.gov.campa.monitoring.dto.PackageDetailDto;
import in.gov.campa.monitoring.dto.PackageDto;
import in.gov.campa.monitoring.dto.ReportDto;
import in.gov.campa.monitoring.dto.ReportUploadRequest;
import in.gov.campa.monitoring.dto.ReviewRequest;
import in.gov.campa.monitoring.dto.SiteDto;
import in.gov.campa.monitoring.dto.SubmitRequest;
import in.gov.campa.monitoring.dto.UnableToVisitRequest;
import in.gov.campa.monitoring.security.CurrentUser;
import in.gov.campa.monitoring.service.PackageService;
import in.gov.campa.monitoring.service.ReportService;

/** Monitoring packages: TPM&E entity, ground users and State/UT; National gets aggregate views only. */
@RestController
@RequestMapping("/api/monitoring")
public class PackageController {
    private final PackageService packages;
    private final ReportService reports;
    private final CurrentUser current;

    /** Creates the Package controller and initializes its dependencies. */
    public PackageController(PackageService packages, ReportService reports, CurrentUser current) {
        this.packages = packages;
        this.reports = reports;
        this.current = current;
    }

    public record InitiateRequest(boolean confirmed) {}

    /** Handles the list operation. */
    @GetMapping("/packages")
    public ResponseEntity<ApiResponse<List<PackageDto>>> list() {
        try {
            return ApiResponse.ok(packages.list(current.get()));
        } catch (Exception ex) {
            return ApiResponse.fail("PackageController.list", ex);
        }
    }

    /** Handles the detail operation. */
    @GetMapping("/packages/{id}")
    public ResponseEntity<ApiResponse<PackageDetailDto>> detail(@PathVariable Long id) {
        try {
            return ApiResponse.ok(packages.detail(current.get(), id));
        } catch (Exception ex) {
            return ApiResponse.fail("PackageController.detail", ex);
        }
    }

    /** Handles the initiate operation. */
    @PostMapping("/packages/{id}/initiate")
    public ResponseEntity<ApiResponse<PackageDto>> initiate(@PathVariable Long id, @RequestBody InitiateRequest req) {
        try {
            return ApiResponse.ok(packages.initiate(current.get(), id, req.confirmed()));
        } catch (Exception ex) {
            return ApiResponse.fail("PackageController.initiate", ex);
        }
    }

    /** Distributes unassigned works/sites equally to the entity's ground workers (division-wise). */
    @PostMapping("/packages/{id}/distribute")
    public ResponseEntity<ApiResponse<PackageDto>> distribute(@PathVariable Long id) {
        try {
            return ApiResponse.ok(packages.distribute(current.get(), id));
        } catch (Exception ex) {
            return ApiResponse.fail("PackageController.distribute", ex);
        }
    }

    /** Handles the completeness operation. */
    @GetMapping("/packages/{id}/completeness")
    public ResponseEntity<ApiResponse<CompletenessDto>> completeness(@PathVariable Long id) {
        try {
            return ApiResponse.ok(packages.completeness(current.get(), id));
        } catch (Exception ex) {
            return ApiResponse.fail("PackageController.completeness", ex);
        }
    }

    /** Handles the request otp operation. */
    @PostMapping("/packages/{id}/otp")
    public ResponseEntity<ApiResponse<OtpSentDto>> requestOtp(@PathVariable Long id) {
        try {
            return ApiResponse.ok(packages.requestOtp(current.get(), id));
        } catch (Exception ex) {
            return ApiResponse.fail("PackageController.requestOtp", ex);
        }
    }

    /** Handles the submit operation. */
    @PostMapping("/packages/{id}/submit")
    public ResponseEntity<ApiResponse<PackageDto>> submit(@PathVariable Long id, @Valid @RequestBody SubmitRequest req) {
        try {
            return ApiResponse.ok(packages.submit(current.get(), id, req.otp()));
        } catch (Exception ex) {
            return ApiResponse.fail("PackageController.submit", ex);
        }
    }

    /** Handles the open form operation. */
    @PostMapping("/sites/{siteId}/form")
    public ResponseEntity<ApiResponse<Map<String, Object>>> openForm(@PathVariable Long siteId, @RequestBody(required = false) OpenFormRequest req) {
        try {
            return ApiResponse.ok(packages.openForm(current.get(), siteId, req == null ? null : req.siteActivityId()));
        } catch (Exception ex) {
            return ApiResponse.fail("PackageController.openForm", ex);
        }
    }

    /** Handles the unable operation. */
    @PostMapping("/sites/{siteId}/unable-to-visit")
    public ResponseEntity<ApiResponse<SiteDto>> unable(@PathVariable Long siteId, @Valid @RequestBody UnableToVisitRequest req) {
        try {
            return ApiResponse.ok(packages.unableToVisit(current.get(), siteId, req));
        } catch (Exception ex) {
            return ApiResponse.fail("PackageController.unable", ex);
        }
    }

    /** Handles the evidence operation. */
    @PutMapping("/sites/{siteId}/evidence")
    public ResponseEntity<ApiResponse<SiteDto>> evidence(@PathVariable Long siteId, @Valid @RequestBody EvidenceRequest req) {
        try {
            return ApiResponse.ok(packages.evidence(current.get(), siteId, req));
        } catch (Exception ex) {
            return ApiResponse.fail("PackageController.evidence", ex);
        }
    }

    /** Handles the upload operation. */
    @PostMapping("/packages/{id}/reports")
    public ResponseEntity<ApiResponse<ReportDto>> upload(@PathVariable Long id, @Valid @RequestBody ReportUploadRequest req) {
        try {
            return ApiResponse.ok(reports.upload(current.get(), id, req));
        } catch (Exception ex) {
            return ApiResponse.fail("PackageController.upload", ex);
        }
    }

    /** Handles the review operation. */
    @PostMapping("/reports/{reportId}/review")
    public ResponseEntity<ApiResponse<ReportDto>> review(@PathVariable Long reportId, @Valid @RequestBody ReviewRequest req) {
        try {
            return ApiResponse.ok(reports.review(current.get(), reportId, req));
        } catch (Exception ex) {
            return ApiResponse.fail("PackageController.review", ex);
        }
    }

    /** Handles the approved operation. */
    @GetMapping("/reports/approved")
    public ResponseEntity<ApiResponse<List<ReportDto>>> approved() {
        try {
            return ApiResponse.ok(reports.approved(current.get()));
        } catch (Exception ex) {
            return ApiResponse.fail("PackageController.approved", ex);
        }
    }
}
