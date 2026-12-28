package in.gov.campa.monitoring.serviceImpl.apo.packaging;

import in.gov.campa.monitoring.serviceImpl.apo.ApoTime;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import in.gov.campa.monitoring.config.ApoProperties;
import in.gov.campa.monitoring.constant.ApoEnums.JobStatus;
import in.gov.campa.monitoring.constant.ApoEnums.PackageStatus;
import in.gov.campa.monitoring.constant.ApoEnums.PackageType;
import in.gov.campa.monitoring.dto.apo.ApoDtos.AuditView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.GenerateRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.JobView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PackageActivityRow;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PackageView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PageView;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.apo.ApoPackage;
import in.gov.campa.monitoring.jpa.apo.PackageGenerationAudit;
import in.gov.campa.monitoring.jpa.apo.PackageGenerationJob;
import in.gov.campa.monitoring.jpa.apo.ProgressSyncStatus;
import in.gov.campa.monitoring.repository.apo.ApoPackageRepository;
import in.gov.campa.monitoring.repository.apo.PackageActivityRepository;
import in.gov.campa.monitoring.repository.apo.PackageGenerationAuditRepository;
import in.gov.campa.monitoring.repository.apo.PackageGenerationJobRepository;
import in.gov.campa.monitoring.repository.apo.ProgressSyncStatusRepository;
import in.gov.campa.monitoring.service.apo.PackageGenerationService;
import in.gov.campa.monitoring.service.apo.PackagePolicyService;
import in.gov.campa.monitoring.service.apo.RuleService;
import in.gov.campa.monitoring.serviceImpl.apo.ApoStates;
import in.gov.campa.monitoring.serviceImpl.apo.engine.FinancialYear;
import in.gov.campa.monitoring.serviceImpl.apo.sync.SyncStatusDao;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Package generation job:
 *
 * <pre>
 * request: validate -> pin rule version V, policy version P, data watermark W -> idempotency key -> reuse or create job
 * worker : claim lease -> data readiness (sync status, rule coverage, freshness) -> [queue state sync and wait]
 *          -> create PACKAGE_1 / PACKAGE_2 -> pin max progress id -> per id chunk: [tx] INSERT..SELECT eligible + checkpoint
 *          -> counts -> COMPLETED + audit
 * </pre>
 *
 * Records are never fetched from PARIVESH just because they age into a new package year: locally stored records are
 * reused while the state's data is fresh and synchronised with the rule coverage of V.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PackageGenerationServiceImpl implements PackageGenerationService {
    static final String PHASE_WAITING = "WAITING_FOR_SYNC";
    static final String PHASE_GENERATING = "GENERATING";
    static final String PHASE_DONE = "DONE";

    private final ApoProperties props;
    private final PackageGenerationDao dao;
    private final SyncStatusDao syncDao;
    private final PackageGenerationJobRepository jobRepo;
    private final ApoPackageRepository packageRepo;
    private final PackageActivityRepository packageActivityRepo;
    private final PackageGenerationAuditRepository auditRepo;
    private final ProgressSyncStatusRepository syncRepo;
    private final RuleService rules;
    private final PackagePolicyService policies;
    private final TransactionTemplate tx;
    private final org.springframework.beans.factory.ObjectProvider<in.gov.campa.monitoring.service.AssignmentService> assignments;

    // ------------------------------------------------------------------ request

    @Override
    public JobView request(GenerateRequest r, String clientKey, Long actorId) {
        int stateId = ApoStates.require(r.stateId());
        FinancialYear fy;
        try {
            fy = FinancialYear.parse(r.referenceFinancialYear());
        } catch (IllegalArgumentException ex) {
            throw ApiException.badRequest(ex.getMessage());
        }
        String key = clientKey == null || clientKey.isBlank() ? null : clientKey.trim();
        if (key != null && key.length() > 100) throw ApiException.badRequest("Idempotency-Key must be at most 100 characters");
        if (key != null) {
            Optional<PackageGenerationJob> prior = jobRepo.findByClientRequestKey(key);
            if (prior.isPresent()) {
                PackageGenerationJob j = prior.get();
                if (!j.getStateId().equals(stateId) || !j.getReferenceFinancialYear().equals(fy.toString())) {
                    throw new ApiException(HttpStatus.CONFLICT, "Idempotency-Key was already used for a different request");
                }
                return view(j, true);
            }
        }
        long v = rules.currentVersionId();
        long p = policies.currentVersionId();
        if (v == 0 || p == 0) throw new ApiException(HttpStatus.CONFLICT, "Rules or package policies are not configured yet");
        Long watermark = syncRepo.findById(stateId).map(ProgressSyncStatus::getLastSuccessRunId).orElse(null);
        int pct = samplePercent(r.samplePercent(), ApoStates.name(stateId));
        // the sample share is part of the identity: a changed percentage yields a new generation, never a silent re-draw
        String idem = sha256(stateId + "|" + fy + "|" + v + "|" + p + "|" + (watermark == null ? "none" : watermark) + "|s" + pct);

        Optional<PackageGenerationJob> existing = jobRepo.findByIdempotencyKey(idem);
        if (existing.isPresent()) return reuse(existing.get(), actorId);
        if (watermark != null) {
            existing = jobRepo.findFirstByStateIdAndReferenceFinancialYearAndRuleVersionIdAndPolicyVersionIdAndDataWatermarkRunIdAndSamplePercentOrderByIdDesc(
                    stateId, fy.toString(), v, p, watermark, pct);
            if (existing.isPresent()) return reuse(existing.get(), actorId);
        }
        try {
            PackageGenerationJob saved = tx.execute(s -> {
                PackageGenerationJob j = new PackageGenerationJob();
                j.setIdempotencyKey(idem);
                j.setSamplePercent(pct);
                j.setClientRequestKey(key);
                j.setStateId(stateId);
                j.setReferenceFinancialYear(fy.toString());
                j.setRuleVersionId(v);
                j.setPolicyVersionId(p);
                j.setDataWatermarkRunId(watermark);
                j.setStatus(JobStatus.PENDING);
                j.setNextAttemptAt(ApoTime.now());
                j.setRequestedBy(actorId);
                j.setCreatedAt(ApoTime.now());
                j.setUpdatedAt(ApoTime.now());
                j = jobRepo.saveAndFlush(j);
                audit(j.getId(), null, "REQUESTED", "State " + stateId + " " + ApoStates.name(stateId) + ", reference FY " + fy
                        + ", rule v" + v + ", policy v" + p + ", data watermark run " + watermark, actorId);
                return j;
            });
            return view(saved, false);
        } catch (DataIntegrityViolationException race) {
            // a concurrent identical request won the unique idempotency key
            PackageGenerationJob j = jobRepo.findByIdempotencyKey(idem)
                    .or(() -> key == null ? Optional.empty() : jobRepo.findByClientRequestKey(key))
                    .orElseThrow(() -> race);
            return view(j, true);
        }
    }

    private JobView reuse(PackageGenerationJob j, Long actorId) {
        if (j.getStatus() == JobStatus.FAILED) {
            tx.executeWithoutResult(s -> {
                PackageGenerationJob f = jobRepo.findById(j.getId()).orElseThrow();
                if (f.getStatus() != JobStatus.FAILED) return;
                f.setStatus(JobStatus.PENDING);
                f.setAttempts(0);
                f.setError(null);
                f.setFinishedAt(null);
                f.setNextAttemptAt(ApoTime.now());
                f.setUpdatedAt(ApoTime.now());
                jobRepo.save(f);
                audit(f.getId(), null, "RETRY_REQUESTED", "Failed job re-queued by an equivalent request", actorId);
            });
            return view(jobRepo.findById(j.getId()).orElseThrow(), true);
        }
        tx.executeWithoutResult(s -> audit(j.getId(), null, "DEDUPLICATED", "Equivalent request reused job " + j.getId(), actorId));
        return view(j, true);
    }

    // ------------------------------------------------------------------ worker

    @Override
    public List<Long> claimable(int limit) {
        return dao.claimable(limit);
    }

    @Override
    public boolean process(Long jobId, String workerId) {
        Duration lease = Duration.ofSeconds(props.worker().leaseSeconds());
        if (!dao.claim(jobId, workerId, ApoTime.now().plus(lease))) return false;
        try {
            PackageGenerationJob job = jobRepo.findById(jobId).orElseThrow();
            if (!PHASE_GENERATING.equals(job.getPhase())) {
                Readiness ready = readiness(job, workerId);
                if (ready == Readiness.WAIT) return true;
                start(job.getId(), ready == Readiness.STALE);
                job = jobRepo.findById(jobId).orElseThrow();
            }
            generate(job, workerId, lease);
            finish(jobId);
            return true;
        } catch (Exception ex) {
            log.warn("APO package job {} failed: {}", jobId, ex.toString());
            String msg = ex.getMessage() == null ? ex.toString() : ex.getMessage();
            boolean dead = dao.fail(jobId, workerId, msg, props.worker().maxAttempts(), props.worker().retryBaseSeconds());
            tx.executeWithoutResult(s -> {
                if (dead) {
                    for (ApoPackage p : packageRepo.findByGenerationJobIdOrderByPackageTypeAsc(jobId)) {
                        p.setStatus(PackageStatus.FAILED);
                        packageRepo.save(p);
                    }
                }
                audit(jobId, null, dead ? "FAILED" : "RETRY_SCHEDULED", msg, null);
            });
            return true;
        }
    }

    enum Readiness { READY, STALE, WAIT }

    /**
     * Local data may be used when the state's last successful sync applied every coverage-adding rule version up to V
     * and is fresh (or happened after this job was requested). Otherwise a state sync is queued and the job waits; if
     * that sync fails permanently, existing data is used and the packages are flagged as generated from stale data.
     */
    private Readiness readiness(PackageGenerationJob job, String workerId) {
        int stateId = job.getStateId();
        ProgressSyncStatus st = syncRepo.findById(stateId).orElse(null);
        long required = dao.requiredSyncVersion(job.getRuleVersionId());
        Instant now = ApoTime.now();
        boolean synced = st != null && st.getLastSuccessAt() != null && st.getLastSuccessRuleVersionId() != null
                && st.getLastSuccessRuleVersionId() >= required;
        int hours = props.sync().freshnessHours();
        boolean fresh = synced && (hours <= 0 || st.getLastSuccessAt().isAfter(now.minus(Duration.ofHours(hours)))
                || !st.getLastSuccessAt().isBefore(job.getCreatedAt()));
        if (fresh) return Readiness.READY;
        Instant retry = now.plusMillis(Math.max(5000, props.worker().pollMillis() * 3));
        if (st != null && (st.getStatus() == JobStatus.PENDING || st.getStatus() == JobStatus.RUNNING)) {
            dao.defer(job.getId(), workerId, PHASE_WAITING, retry);
            return Readiness.WAIT;
        }
        if (PHASE_WAITING.equals(job.getPhase()) && st != null && st.getStatus() == JobStatus.FAILED) {
            if (props.sync().allowStaleOnSyncFailure() && st.getLastSuccessAt() != null) {
                tx.executeWithoutResult(s -> audit(job.getId(), null, "STALE_DATA_USED", "State synchronisation failed ("
                        + st.getLastError() + "); generating from data synchronised at " + st.getLastSuccessAt(), null));
                return Readiness.STALE;
            }
            throw new IllegalStateException("State synchronisation failed and no usable local data exists: " + st.getLastError());
        }
        boolean queued = Boolean.TRUE.equals(tx.execute(s -> syncDao.request(stateId, "PACKAGE_GENERATION", job.getRequestedBy())));
        dao.defer(job.getId(), workerId, PHASE_WAITING, retry);
        tx.executeWithoutResult(s -> audit(job.getId(), null, "WAITING_FOR_SYNC", (queued ? "Queued" : "Waiting for")
                + " PARIVESH synchronisation of state " + stateId + (synced ? " (local data older than " + hours + "h)"
                : " (no synchronisation covering rule version " + required + ")"), null));
        return Readiness.WAIT;
    }

    private void start(long jobId, boolean stale) {
        tx.executeWithoutResult(s -> {
            PackageGenerationJob j = jobRepo.findById(jobId).orElseThrow();
            ProgressSyncStatus st = syncRepo.findById(j.getStateId()).orElse(null);
            j.setStaleData(stale);
            j.setDataWatermarkRunId(st == null ? null : st.getLastSuccessRunId());
            j.setPhase(PHASE_GENERATING);
            j.setCheckpointProgressId(0L);
            j.setMaxProgressId(dao.maxProgressId(j.getStateId()));
            j.setUpdatedAt(ApoTime.now());
            jobRepo.save(j);
            for (PackageType type : PackageType.values()) {
                if (packageRepo.findByGenerationJobIdOrderByPackageTypeAsc(jobId).stream().anyMatch(p -> p.getPackageType() == type)) continue;
                ApoPackage p = new ApoPackage();
                p.setPackageName(type.name().replace('_', ' ') + " - " + ApoStates.name(j.getStateId()) + " - " + j.getReferenceFinancialYear());
                p.setPackageType(type);
                p.setStateId(j.getStateId());
                p.setReferenceFinancialYear(j.getReferenceFinancialYear());
                p.setRuleVersionId(j.getRuleVersionId());
                p.setPolicyVersionId(j.getPolicyVersionId());
                p.setGenerationJobId(jobId);
                p.setStatus(PackageStatus.GENERATING);
                p.setCreatedAt(ApoTime.now());
                packageRepo.save(p);
            }
            audit(jobId, null, "GENERATION_STARTED", "Progress ids up to " + j.getMaxProgressId() + ", data watermark run "
                    + j.getDataWatermarkRunId() + (stale ? " (stale data)" : ""), null);
        });
    }

    private void generate(PackageGenerationJob job, String workerId, Duration lease) {
        int refStart = FinancialYear.parse(job.getReferenceFinancialYear()).startYear();
        long max = job.getMaxProgressId() == null ? 0 : job.getMaxProgressId();
        long from = job.getCheckpointProgressId() == null ? 0 : job.getCheckpointProgressId();
        int chunk = Math.max(1, props.worker().generationChunk());
        while (from < max) {
            long lower = from;
            long upper = dao.chunkUpperBound(job.getStateId(), lower, max, chunk);
            tx.executeWithoutResult(s -> {
                dao.insertEligible(job.getId(), job.getStateId(), refStart, job.getRuleVersionId(), job.getPolicyVersionId(), lower, upper);
                if (!dao.checkpoint(job.getId(), workerId, upper, ApoTime.now().plus(lease))) {
                    throw new IllegalStateException("Generation lease of job " + job.getId() + " was lost");
                }
            });
            from = upper;
        }
    }

    private void finish(long jobId) {
        tx.executeWithoutResult(s -> {
            PackageGenerationJob j = jobRepo.findById(jobId).orElseThrow();
            int percent = Math.min(Math.max(j.getSamplePercent(), 1), 100);
            long p1 = 0, p2 = 0;
            for (ApoPackage p : packageRepo.findByGenerationJobIdOrderByPackageTypeAsc(jobId)) {
                dao.sample(p.getId(), percent);
                PackageGenerationDao.PackageCounts c = dao.counts(p.getId());
                p.setEligibleCount(dao.eligibleCount(p.getId()));
                p.setSamplePercent(percent);
                p.setActivityCount(c.total());
                p.setPlantationCount(c.plantation());
                p.setCivilOtherCount(c.civilOther());
                p.setStatus(PackageStatus.COMPLETED);
                p.setCompletedAt(ApoTime.now());
                packageRepo.save(p);
                if (p.getPackageType() == PackageType.PACKAGE_1) p1 = c.total();
                else p2 = c.total();
                audit(jobId, p.getId(), "PACKAGE_COMPLETED", p.getPackageType() + ": " + c.total() + " of " + p.getEligibleCount()
                        + " eligible activities (" + percent + "% per activity type; " + c.plantation() + " plantation, "
                        + c.civilOther() + " civil/other)", null);
            }
            j.setPackage1Count(p1);
            j.setPackage2Count(p2);
            j.setStatus(JobStatus.COMPLETED);
            j.setPhase(PHASE_DONE);
            j.setLeaseOwner(null);
            j.setLeaseUntil(null);
            j.setError(null);
            j.setFinishedAt(ApoTime.now());
            j.setUpdatedAt(ApoTime.now());
            jobRepo.save(j);
            audit(jobId, null, "COMPLETED", "Package 1: " + p1 + ", Package 2: " + p2 + (j.isStaleData() ? " (stale data)" : ""), null);
        });
    }

    // ------------------------------------------------------------------ queries

    @Override
    public JobView job(Long jobId) {
        return view(jobRepo.findById(jobId).orElseThrow(() -> ApiException.notFound("Generation job")), false);
    }

    @Override
    public List<JobView> jobs(Integer stateId) {
        return jobRepo.findTop50ByStateIdOrderByIdDesc(stateId).stream().map(j -> view(j, false)).toList();
    }

    @Override
    public List<PackageView> packages(Integer stateId, String fy) {
        List<ApoPackage> list = fy == null || fy.isBlank() ? packageRepo.findByStateIdOrderByIdDesc(stateId)
                : packageRepo.findByStateIdAndReferenceFinancialYearOrderByIdDesc(stateId, fy.trim());
        return list.stream().map(PackageGenerationServiceImpl::view).toList();
    }

    @Override
    public PackageView pkg(Long packageId) {
        return view(packageRepo.findById(packageId).orElseThrow(() -> ApiException.notFound("Package")));
    }

    @Override
    public PageView<PackageActivityRow> activities(Long packageId, int page, int size) {
        packageRepo.findById(packageId).orElseThrow(() -> ApiException.notFound("Package"));
        int s = Math.min(Math.max(size, 1), 500);
        int pg = Math.max(page, 0);
        return new PageView<>(dao.activities(packageId, pg, s), pg, s, dao.sampleCount(packageId));
    }

    @Override
    public List<AuditView> audit(Long jobId) {
        return auditRepo.findByJobIdOrderByIdAsc(jobId).stream()
                .map(a -> new AuditView(a.getId(), a.getJobId(), a.getPackageId(), a.getEvent(), a.getDetail(), a.getActorUserId(), a.getCreatedAt()))
                .toList();
    }

    // ------------------------------------------------------------------ helpers

    private void audit(Long jobId, Long packageId, String event, String detail, Long actor) {
        PackageGenerationAudit a = new PackageGenerationAudit();
        a.setJobId(jobId);
        a.setPackageId(packageId);
        a.setEvent(event);
        a.setDetail(detail == null ? null : detail.length() > 2000 ? detail.substring(0, 2000) : detail);
        a.setActorUserId(actor);
        a.setCreatedAt(ApoTime.now());
        auditRepo.save(a);
    }

    private JobView view(PackageGenerationJob j, boolean deduplicated) {
        List<PackageView> pkgs = packageRepo.findByGenerationJobIdOrderByPackageTypeAsc(j.getId()).stream()
                .map(PackageGenerationServiceImpl::view).toList();
        return new JobView(j.getId(), j.getStateId(), ApoStates.name(j.getStateId()), j.getReferenceFinancialYear(), j.getStatus(),
                j.getPhase(), j.getAttempts(), j.getRuleVersionId(), j.getPolicyVersionId(), j.getDataWatermarkRunId(), j.isStaleData(),
                j.getPackage1Count(), j.getPackage2Count(), j.getCheckpointProgressId(), j.getMaxProgressId(), j.getError(),
                j.getCreatedAt(), j.getStartedAt(), j.getFinishedAt(), deduplicated, pkgs);
    }

    static PackageView view(ApoPackage p) {
        return new PackageView(p.getId(), p.getPackageName(), p.getPackageType(), p.getStateId(), ApoStates.name(p.getStateId()),
                p.getReferenceFinancialYear(), p.getRuleVersionId(), p.getPolicyVersionId(), p.getGenerationJobId(), p.getStatus(),
                p.getActivityCount(), p.getPlantationCount(), p.getCivilOtherCount(), p.getEligibleCount(), p.getSamplePercent(),
                p.getCreatedAt(), p.getCompletedAt());
    }

    /**
     * Share of each activity type drawn into the package. The State/UT decides it (request, else its contract with the
     * Monitoring Entity) but it can never fall below the configured national minimum.
     */
    private int samplePercent(Integer requested, String stateName) {
        int floor = Math.min(Math.max(props.sampling().percent(), 1), 100);
        Integer pct = requested;
        if (pct == null) {
            var svc = assignments.getIfAvailable();
            pct = svc == null ? null : svc.monitoringPercentFor(stateName);
        }
        if (pct == null) return floor;
        if (pct < floor) throw ApiException.badRequest("Monitoring percentage cannot be below " + floor + "%");
        return Math.min(pct, 100);
    }

    static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
