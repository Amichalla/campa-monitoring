package in.gov.campa.monitoring.serviceImpl.apo.sync;

import in.gov.campa.monitoring.serviceImpl.apo.ApoTime;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.campa.monitoring.config.ApoProperties;
import in.gov.campa.monitoring.constant.ApoEnums.JobStatus;
import in.gov.campa.monitoring.constant.ApoEnums.MasterSource;
import in.gov.campa.monitoring.dto.apo.ApoDtos.SyncRequestResult;
import in.gov.campa.monitoring.dto.apo.ApoDtos.SyncRunView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.SyncStatusView;
import in.gov.campa.monitoring.jpa.apo.ProgressSyncRun;
import in.gov.campa.monitoring.jpa.apo.ProgressSyncStatus;
import in.gov.campa.monitoring.repository.apo.ProgressActivityRepository;
import in.gov.campa.monitoring.repository.apo.ProgressSyncRunRepository;
import in.gov.campa.monitoring.repository.apo.ProgressSyncStatusRepository;
import in.gov.campa.monitoring.service.apo.ClassificationService;
import in.gov.campa.monitoring.service.apo.ProgressSyncService;
import in.gov.campa.monitoring.service.apo.RuleService;
import in.gov.campa.monitoring.serviceImpl.apo.ApoStates;
import in.gov.campa.monitoring.serviceImpl.apo.engine.ExclusionMarkerDetector;
import in.gov.campa.monitoring.serviceImpl.apo.engine.FilterPipeline;
import in.gov.campa.monitoring.serviceImpl.apo.engine.PariveshProgressParser;
import in.gov.campa.monitoring.serviceImpl.apo.engine.RuleSnapshot;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * One synchronisation run of a state:
 *
 * <pre>
 * claim state lease -> pin rule version V -> build in-memory rule snapshot (O(rules))
 *   -> stream PARIVESH response(s) -> per record: marker exclusion -> configured exclusion -> inclusion lookup
 *   -> bounded batch -> [tx] bulk upsert + lease heartbeat -> release batch
 * -> complete run: mark unseen rows STALE, record success at V (resync stays required if a newer coverage rule exists)
 * </pre>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProgressSyncServiceImpl implements ProgressSyncService {
    private final ApoProperties props;
    private final ObjectMapper mapper;
    private final SyncStatusDao statusDao;
    private final ProgressActivityJdbcDao progressDao;
    private final ProgressSyncStatusRepository statusRepo;
    private final ProgressSyncRunRepository runRepo;
    private final ProgressActivityRepository progressRepo;
    private final RuleService rules;
    private final ClassificationService classification;
    private final PariveshProgressClient client;
    private final TransactionTemplate tx;

    @Override
    public SyncRequestResult request(int stateId, String trigger, Long actorId) {
        ApoStates.require(stateId);
        Boolean queued = tx.execute(s -> statusDao.request(stateId, trigger == null ? "MANUAL" : trigger, actorId));
        ProgressSyncStatus st = statusRepo.findById(stateId).orElseThrow();
        boolean q = Boolean.TRUE.equals(queued);
        return new SyncRequestResult(stateId, st.getStatus(), q, !q,
                q ? "Synchronisation queued" : "Synchronisation already " + st.getStatus());
    }

    @Override
    public SyncStatusView status(int stateId) {
        ApoStates.require(stateId);
        long current = rules.currentVersionId();
        return statusRepo.findById(stateId).map(s -> view(s, current))
                .orElseGet(() -> new SyncStatusView(stateId, ApoStates.name(stateId), null, null, false, false, 0, null, null, null,
                        current, null, progressRepo.countByStateId(stateId), null));
    }

    @Override
    public List<SyncStatusView> statuses() {
        long current = rules.currentVersionId();
        return statusRepo.findAll().stream().map(s -> view(s, current)).toList();
    }

    @Override
    public List<SyncRunView> runs(int stateId) {
        return runRepo.findTop20ByStateIdOrderByIdDesc(stateId).stream().map(ProgressSyncServiceImpl::view).toList();
    }

    @Override
    public List<Integer> claimable(int limit) {
        return statusDao.claimable(limit);
    }

    @Override
    public boolean process(int stateId, String workerId) {
        Duration lease = Duration.ofSeconds(props.worker().leaseSeconds());
        if (!Boolean.TRUE.equals(tx.execute(s -> statusDao.claim(stateId, workerId, ApoTime.now().plus(lease))))) return false;
        ProgressSyncStatus status = statusRepo.findById(stateId).orElseThrow();
        long version = rules.currentVersionId();
        ProgressSyncRun run = new ProgressSyncRun();
        run.setStateId(stateId);
        run.setRuleVersionId(version);
        run.setStatus(JobStatus.RUNNING.name());
        run.setTriggerType(status.getTriggerType());
        run.setWorkerId(workerId);
        run.setStartedAt(ApoTime.now());
        ProgressSyncRun saved = tx.execute(s -> {
            ProgressSyncRun r = runRepo.save(run);
            statusDao.setLastRun(stateId, r.getId());
            return r;
        });
        long runId = saved.getId();
        try {
            RuleSnapshot snapshot = rules.snapshot(version);
            Map<String, Long> typeIds = classification.activityTypeIdsByNormalizedName();
            Instant started = ApoTime.now();
            FilterPipeline pipeline = new FilterPipeline(stateId, snapshot, typeIds::get,
                    batch -> tx.execute(s -> progressDao.write(batch, runId, started)),
                    props.sync().batchSize(),
                    () -> {
                        if (!Boolean.TRUE.equals(tx.execute(s -> statusDao.heartbeat(stateId, workerId, ApoTime.now().plus(lease))))) {
                            throw new IllegalStateException("Synchronisation lease of state " + stateId + " was lost");
                        }
                    });
            PariveshProgressParser parser = new PariveshProgressParser(mapper,
                    new ExclusionMarkerDetector(props.exclusion().markers(), props.exclusion().fields()));
            long[] works = { 0 };
            PariveshProgressClient.FetchResult fetch = client.fetchState(stateId, body -> works[0] += parser.parse(body, pipeline::accept).works);
            FilterPipeline.Counts c = pipeline.finish();
            if (!pipeline.observedClassifications().isEmpty()) {
                // metadata only (new activity names / sub-work-types for the rule builder); never progress rows
                classification.registerObserved(pipeline.observedClassifications(), MasterSource.DISCOVERED);
            }
            copy(c, works[0], saved);
            if (!fetch.complete()) {
                String err = "PARIVESH could not be read for " + String.join(", ", fetch.failedSlices())
                        + "; matching records of the other years were stored";
                finishFailed(stateId, workerId, saved, "PARTIAL", err);
                return true;
            }
            boolean again = Boolean.TRUE.equals(tx.execute(s -> {
                saved.setMarkedMissing(progressDao.markUnseenStale(stateId, runId, ApoTime.now()));
                saved.setStatus(JobStatus.COMPLETED.name());
                saved.setFinishedAt(ApoTime.now());
                runRepo.save(saved);
                return statusDao.complete(stateId, workerId, runId, version);
            }));
            log.info("APO sync state {} run {} at rule v{}: read {}, excluded {}+{}, not matched {}, matched {} (+{} ~{} ={}), stale {}",
                    stateId, runId, version, c.read, c.excludedByMarker, c.excludedByRule, c.notMatched, c.matched, c.inserted,
                    c.updated, c.unchanged, saved.getMarkedMissing());
            if (again && props.sync().autoResyncOnRuleChange()) tx.execute(s -> statusDao.request(stateId, "RULE_CHANGE", null));
            return true;
        } catch (Exception ex) {
            log.warn("APO sync state {} run {} failed: {}", stateId, runId, ex.toString());
            finishFailed(stateId, workerId, saved, JobStatus.FAILED.name(), ex.getMessage() == null ? ex.toString() : ex.getMessage());
            return true;
        }
    }

    private void finishFailed(int stateId, String workerId, ProgressSyncRun run, String runStatus, String error) {
        tx.executeWithoutResult(s -> {
            run.setStatus(runStatus);
            run.setError(error == null ? null : error.length() > 2000 ? error.substring(0, 2000) : error);
            run.setFinishedAt(ApoTime.now());
            runRepo.save(run);
            statusDao.fail(stateId, workerId, run.getId(), error, props.worker().maxAttempts(), props.worker().retryBaseSeconds());
        });
    }

    private static void copy(FilterPipeline.Counts c, long works, ProgressSyncRun r) {
        r.setWorksRead(works);
        r.setRecordsRead(c.read);
        r.setExcludedByMarker(c.excludedByMarker);
        r.setExcludedByRule(c.excludedByRule);
        r.setNotMatched(c.notMatched);
        r.setMatched(c.matched);
        r.setInserted(c.inserted);
        r.setUpdated(c.updated);
        r.setUnchanged(c.unchanged);
        r.setSkippedMissingId(c.skippedMissingId);
        r.setSkippedInvalid(c.skippedInvalid);
        r.setBatches(c.batches);
    }

    private SyncStatusView view(ProgressSyncStatus s, long currentVersion) {
        boolean fresh = s.getLastSuccessAt() != null && !s.isResyncRequired()
                && s.getLastSuccessAt().isAfter(ApoTime.now().minus(Duration.ofHours(props.sync().freshnessHours())));
        SyncRunView last = s.getLastRunId() == null ? null : runRepo.findById(s.getLastRunId()).map(ProgressSyncServiceImpl::view).orElse(null);
        return new SyncStatusView(s.getStateId(), ApoStates.name(s.getStateId()), s.getStatus(), s.getTriggerType(), s.isResyncRequired(),
                fresh, s.getAttempts(), s.getNextAttemptAt(), s.getLastSuccessAt(), s.getLastSuccessRuleVersionId(), currentVersion,
                s.getLastError(), progressRepo.countByStateId(s.getStateId()), last);
    }

    static SyncRunView view(ProgressSyncRun r) {
        return new SyncRunView(r.getId(), r.getStateId(), r.getRuleVersionId(), r.getStatus(), r.getTriggerType(), r.getWorksRead(),
                r.getRecordsRead(), r.getExcludedByMarker(), r.getExcludedByRule(), r.getNotMatched(), r.getMatched(), r.getInserted(),
                r.getUpdated(), r.getUnchanged(), r.getSkippedMissingId(), r.getSkippedInvalid(), r.getMarkedMissing(), r.getBatches(),
                r.getError(), r.getStartedAt(), r.getFinishedAt());
    }
}
