package in.gov.campa.monitoring.serviceImpl;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import in.gov.campa.monitoring.constant.ApoEnums;
import in.gov.campa.monitoring.constant.PackageStatus;
import in.gov.campa.monitoring.constant.SiteEnums.Stratum;
import in.gov.campa.monitoring.dto.ScheduleDto;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.CampaWork;
import in.gov.campa.monitoring.jpa.MonitoringPackage;
import in.gov.campa.monitoring.jpa.PackageSite;
import in.gov.campa.monitoring.jpa.SelectionSchedule;
import in.gov.campa.monitoring.jpa.apo.ApoPackage;
import in.gov.campa.monitoring.repository.CampaWorkRepository;
import in.gov.campa.monitoring.repository.MonitoringPackageRepository;
import in.gov.campa.monitoring.repository.PackageSiteRepository;
import in.gov.campa.monitoring.repository.SelectionScheduleRepository;
import in.gov.campa.monitoring.repository.UserRepository;
import in.gov.campa.monitoring.repository.apo.ApoPackageRepository;
import in.gov.campa.monitoring.security.MonitoringAccess;
import in.gov.campa.monitoring.service.PackageEventService;
import in.gov.campa.monitoring.service.ScheduleService;
import in.gov.campa.monitoring.service.SelectionService;
import in.gov.campa.monitoring.serviceImpl.apo.packaging.PackageGenerationDao;

/**
 * Runs the random selection on the configured date, locks the result and auto-assigns it to the mapped TPM&E entity.
 * Runs hourly (and on start-up) for every due schedule; National can also trigger a due schedule manually.
 */
@Service
public class SelectionServiceImpl implements SelectionService {
    private static final Logger log = LoggerFactory.getLogger(SelectionServiceImpl.class);

    private final SelectionScheduleRepository schedules;
    private final MonitoringPackageRepository packages;
    private final PackageSiteRepository sites;
    private final CampaWorkRepository works;
    private final UserRepository users;
    private final IcmeCoveragePolicy icme;
    private final PackageEventService events;
    private final ScheduleService scheduleService;
    private final MonitoringAccess access;
    private final TransactionTemplate tx;
    private final ApoPackageRepository apoPackages;
    private final PackageGenerationDao apoDao;
    private final in.gov.campa.monitoring.service.AssignmentService assignments;
    private final in.gov.campa.monitoring.service.AuditService audit;
    private final SecureRandom random = new SecureRandom();

    public SelectionServiceImpl(SelectionScheduleRepository schedules, MonitoringPackageRepository packages, PackageSiteRepository sites,
            CampaWorkRepository works, UserRepository users, IcmeCoveragePolicy icme, PackageEventService events,
            ScheduleService scheduleService, MonitoringAccess access, TransactionTemplate tx, ApoPackageRepository apoPackages,
            PackageGenerationDao apoDao, in.gov.campa.monitoring.service.AssignmentService assignments,
            in.gov.campa.monitoring.service.AuditService audit) {
        this.assignments = assignments;
        this.audit = audit;
        this.apoPackages = apoPackages;
        this.apoDao = apoDao;
        this.schedules = schedules;
        this.packages = packages;
        this.sites = sites;
        this.works = works;
        this.users = users;
        this.icme = icme;
        this.events = events;
        this.scheduleService = scheduleService;
        this.access = access;
        this.tx = tx;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        runDue();
    }

    @Scheduled(cron = "${app.monitoring.selection-cron:0 5 * * * *}", zone = "Asia/Kolkata")
    public void runDue() {
        for (SelectionSchedule s : schedules.findByStatusAndSelectionDateLessThanEqual(SelectionSchedule.Status.SCHEDULED, LocalDate.now())) {
            try {
                tx.executeWithoutResult(t -> execute(schedules.findById(s.getId()).orElseThrow(), null));
            } catch (RuntimeException e) {
                log.warn("Random selection for schedule {} failed: {}", s.getId(), e.getMessage());
                tx.executeWithoutResult(t -> schedules.findById(s.getId()).ifPresent(x -> {
                    x.setStatus(SelectionSchedule.Status.FAILED);
                    x.setLastMessage(e.getMessage());
                }));
            }
        }
    }

    @Transactional
    @Override
    public ScheduleDto runNow(AppUser actor, Long scheduleId) {
        SelectionSchedule s = scheduleService.load(scheduleId);
        access.requireNationalOrState(actor, s.getStateName());
        if (s.getStatus() == SelectionSchedule.Status.EXECUTED) throw ApiException.badRequest("Selection already executed");
        if (s.getSelectionDate().isAfter(LocalDate.now()))
            throw ApiException.badRequest("Selection can only run on or after the configured date (" + s.getSelectionDate() + ")");
        execute(s, actor);
        return scheduleService.get(actor, scheduleId);
    }

    @Override
    public void execute(SelectionSchedule s, AppUser actor) {
        if (s.getEntityUserId() == null) {
            // Default to the Monitoring Entity the State/UT allocated this package to (Stage 4).
            var active = assignments.activeFor(s.getStateName(), s.getPackageNo(), s.getCycle());
            if (active != null) s.setEntityUserId(active.getFacilitatorUserId());
        }
        if (s.getEntityUserId() == null) throw ApiException.badRequest("No TPM&E entity is mapped to this State/UT and package");
        AppUser entity = users.findById(s.getEntityUserId()).orElseThrow(() -> ApiException.notFound("TPM&E entity"));
        if (s.getApoPackageId() != null) {
            executeFromApoPackage(s, entity, actor);
            return;
        }
        Set<String> scope = new HashSet<>(MonitoringMapper.codes(s.getLogframeCodes()));
        List<CampaWork> pool = works.findByStateIdAndFinYear(s.getStateId(), s.getCycle()).stream()
                .filter(w -> scope.isEmpty() || scope.contains(w.getLogframeCode())).toList();
        if (pool.isEmpty())
            throw ApiException.badRequest("No APO works found for " + s.getStateName() + " in " + s.getCycle() + " within the package scope");

        long seed = s.getSeed() != null ? s.getSeed() : random.nextLong();
        Map<Long, CampaWork> byId = pool.stream().collect(Collectors.toMap(CampaWork::getWorkId, Function.identity()));
        List<SelectionAlgorithm.Candidate> candidates = pool.stream()
                .map(w -> new SelectionAlgorithm.Candidate(w.getWorkId(), w.getDivId(), activityKey(w), icme.covered(w))).toList();
        List<SelectionAlgorithm.Pick> picks = SelectionAlgorithm.select(candidates, s.getSamplePercent(), seed);

        MonitoringPackage p = newPackage(s, entity, picks.size(), (int) picks.stream().map(x -> x.candidate().divId()).distinct().count());

        for (SelectionAlgorithm.Pick pick : picks) {
            CampaWork w = byId.get(pick.candidate().workId());
            PackageSite site = new PackageSite();
            site.setPackageId(p.getId());
            site.setWorkId(w.getWorkId());
            site.setWorkCode(w.getWorkCode());
            site.setDivId(w.getDivId());
            site.setDivisionName(w.getDivisionName());
            site.setLogframeCode(w.getLogframeCode());
            site.setActivityName(w.getMajorheadName() != null ? w.getMajorheadName() : w.getMainName());
            site.setWorkTypeName(w.getWorkTypeName());
            site.setLatitude(w.getLatitude());
            site.setLongitude(w.getLongitude());
            site.setStratum(pick.stratum());
            sites.save(site);
        }

        finish(s, p, seed, picks.size() + " of " + pool.size() + " works selected across " + p.getDivisionCount() + " division(s)", actor);
    }

    /**
     * Selection from a generated APO package: the package already holds the per-activity-type sample, so every work with a
     * sampled activity becomes a monitoring location and only its sampled activities are monitored. The legacy log-frame
     * scope still narrows the works that are known in the CAMPA works cache.
     */
    private void executeFromApoPackage(SelectionSchedule s, AppUser entity, AppUser actor) {
        ApoPackage apo = apoPackages.findById(s.getApoPackageId()).orElseThrow(() -> ApiException.notFound("APO package"));
        if (apo.getStatus() != ApoEnums.PackageStatus.COMPLETED || !apo.getStateId().equals(s.getStateId()))
            throw ApiException.badRequest("APO package #" + apo.getId() + " is not a completed package of " + s.getStateName());
        Set<String> scope = new HashSet<>(MonitoringMapper.codes(s.getLogframeCodes()));
        List<PackageGenerationDao.SampledWork> sampled = apoDao.sampledWorks(apo.getId());
        Map<Long, CampaWork> byId = works.findAllById(sampled.stream().map(PackageGenerationDao.SampledWork::workId).toList()).stream()
                .collect(Collectors.toMap(CampaWork::getWorkId, Function.identity()));
        List<PackageGenerationDao.SampledWork> pool = sampled.stream().filter(x -> {
            CampaWork w = byId.get(x.workId());
            return scope.isEmpty() || w == null || scope.contains(w.getLogframeCode());
        }).toList();
        if (pool.isEmpty())
            throw ApiException.badRequest("APO package " + apo.getPackageName() + " has no works within the package scope");

        int activities = pool.stream().mapToInt(x -> x.lines().size()).sum();
        MonitoringPackage p = newPackage(s, entity, pool.size(), (int) pool.stream().map(x -> {
            CampaWork w = byId.get(x.workId());
            return w != null ? w.getDivId() : x.divId();
        }).distinct().count());
        for (PackageGenerationDao.SampledWork x : pool) {
            CampaWork w = byId.get(x.workId());
            PackageSite site = new PackageSite();
            site.setPackageId(p.getId());
            site.setWorkId(x.workId());
            site.setWorkCode(x.workCode() != null ? x.workCode() : w == null ? null : w.getWorkCode());
            site.setDivId(w != null ? w.getDivId() : x.divId());
            site.setDivisionName(x.divisionName() != null ? x.divisionName() : w == null ? null : w.getDivisionName());
            site.setActivityName(cut(x.lines().stream().map(PackageGenerationDao.SampledLine::activityName).filter(n -> n != null && !n.isBlank())
                    .distinct().collect(Collectors.joining(", ")), 400));
            site.setApoActivityRefs(refs(x.lines()));
            if (w != null) {
                site.setLogframeCode(w.getLogframeCode());
                site.setWorkTypeName(w.getWorkTypeName());
                site.setLatitude(w.getLatitude());
                site.setLongitude(w.getLongitude());
                site.setStratum(icme.covered(w) ? Stratum.ICME : Stratum.NON_ICME);
            } else {
                site.setStratum(Stratum.POOL);
            }
            sites.save(site);
        }
        finish(s, p, apo.getId(), pool.size() + " works (" + activities + " sampled activities) from APO " + apo.getPackageName()
                + " across " + p.getDivisionCount() + " division(s)", actor);
    }

    private MonitoringPackage newPackage(SelectionSchedule s, AppUser entity, int siteCount, int divisionCount) {
        MonitoringPackage p = new MonitoringPackage();
        p.setScheduleId(s.getId());
        p.setStateId(s.getStateId());
        p.setStateName(s.getStateName());
        p.setPackageNo(s.getPackageNo());
        p.setCycle(s.getCycle());
        p.setEntityUserId(entity.getId());
        var contract = assignments.activeForFacilitator(entity.getId());
        p.setEntityName(contract != null ? contract.getEntityName()
                : entity.getOrganisation() != null && !entity.getOrganisation().isBlank() ? entity.getOrganisation() : entity.getFullName());
        p.setLogframeCodes(s.getLogframeCodes());
        p.setSelectionDate(s.getSelectionDate());
        p.setSelectedAt(Instant.now());
        p.setStatus(PackageStatus.ASSIGNED);
        p.setSiteCount(siteCount);
        p.setDivisionCount(divisionCount);
        return packages.save(p);
    }

    private void finish(SelectionSchedule s, MonitoringPackage p, long seed, String message, AppUser actor) {
        s.setStatus(SelectionSchedule.Status.EXECUTED);
        s.setSeed(seed);
        s.setPackageId(p.getId());
        s.setExecutedAt(Instant.now());
        s.setLastMessage(message);
        events.record(p.getId(), s.getId(), "SELECTION_EXECUTED", message + " | seed " + seed, actor);
        audit.record(actor, "RANDOMISATION_EXECUTED", "PACKAGE", p.getId(), p.getStateName(), p.getEntityName(),
                MonitoringMapper.packageLabel(p.getPackageNo()) + " " + p.getCycle() + ": " + message);
        events.notifyParties(p, true, true, "New monitoring assignment - " + MonitoringMapper.packageLabel(p.getPackageNo()),
                p.getStateName() + " " + p.getCycle() + ": " + p.getSiteCount() + " monitoring locations assigned to " + p.getEntityName()
                        + ". Initiate the package to view locations.");
    }

    /** CSV of activity-line ids that fits the column; lines beyond it fall back to "all activities of the work". */
    static String refs(List<PackageGenerationDao.SampledLine> lines) {
        StringBuilder b = new StringBuilder();
        for (PackageGenerationDao.SampledLine l : lines) {
            String id = Long.toString(l.externalProgressId());
            if (b.length() + id.length() + 1 > 4000) return null;
            if (b.length() > 0) b.append(',');
            b.append(id);
        }
        return b.toString();
    }

    private static String cut(String v, int max) {
        return v == null || v.length() <= max ? v : v.substring(0, max);
    }

    private static String activityKey(CampaWork w) {
        if (w.getLogframeCode() != null && !w.getLogframeCode().isBlank()) return w.getLogframeCode();
        return w.getMajorheadName() == null ? "OTHER" : w.getMajorheadName();
    }
}
