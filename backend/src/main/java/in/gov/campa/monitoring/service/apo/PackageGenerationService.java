package in.gov.campa.monitoring.service.apo;

import java.util.List;

import in.gov.campa.monitoring.dto.apo.ApoDtos.AuditView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.GenerateRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.JobView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PackageActivityRow;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PackageView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PageView;

/** Package 1 / Package 2 generation for a state and reference financial year, run as an idempotent background job. */
public interface PackageGenerationService {

    /**
     * Creates (or returns the equivalent existing) generation job. Equivalence = same state, reference FY, rule version,
     * policy version and synchronised-data watermark; an explicit client idempotency key deduplicates retries too.
     */
    JobView request(GenerateRequest request, String clientRequestKey, Long actorId);

    JobView job(Long jobId);

    List<JobView> jobs(Integer stateId);

    List<PackageView> packages(Integer stateId, String referenceFinancialYear);

    PackageView pkg(Long packageId);

    PageView<PackageActivityRow> activities(Long packageId, int page, int size);

    List<AuditView> audit(Long jobId);

    List<Long> claimable(int limit);

    /** Claims and runs (or defers) the job in the calling thread. @return false when another worker owns it. */
    boolean process(Long jobId, String workerId);
}
