package in.gov.campa.monitoring.serviceImpl;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import in.gov.campa.monitoring.constant.PackageStatus;
import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.constant.SiteEnums.EvidenceStatus;
import in.gov.campa.monitoring.constant.SiteEnums.SiteStatus;
import in.gov.campa.monitoring.dto.CompletenessDto;
import in.gov.campa.monitoring.dto.EvidenceRequest;
import in.gov.campa.monitoring.dto.OtpSentDto;
import in.gov.campa.monitoring.dto.PackageDetailDto;
import in.gov.campa.monitoring.dto.PackageDto;
import in.gov.campa.monitoring.dto.SiteDto;
import in.gov.campa.monitoring.dto.UnableToVisitRequest;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.FormalReport;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.jpa.MonitoringPackage;
import in.gov.campa.monitoring.jpa.PackageSite;
import in.gov.campa.monitoring.jpa.PackageSiteActivity;
import in.gov.campa.monitoring.repository.AttachmentRepository;
import in.gov.campa.monitoring.repository.CampaWorkRepository;
import in.gov.campa.monitoring.repository.FormalReportRepository;
import in.gov.campa.monitoring.repository.InspectionRepository;
import in.gov.campa.monitoring.repository.MonitoringPackageRepository;
import in.gov.campa.monitoring.repository.PackageEventRepository;
import in.gov.campa.monitoring.repository.PackageSiteRepository;
import in.gov.campa.monitoring.security.MonitoringAccess;
import in.gov.campa.monitoring.service.InspectionService;
import in.gov.campa.monitoring.service.OtpService;
import in.gov.campa.monitoring.service.PackageEventService;
import in.gov.campa.monitoring.service.PackageService;
import in.gov.campa.monitoring.service.ReportService;
import in.gov.campa.monitoring.service.SiteActivityService;

/** Package lifecycle: initiation, field status, completeness check and OTP-confirmed online submission (BRD §4.2-4.6). */
@Service
public class PackageServiceImpl implements PackageService {
    public static final String OTP_PURPOSE = "PACKAGE_SUBMIT";
    private static final Set<Inspection.Status> DONE = Set.of(Inspection.Status.SUBMITTED, Inspection.Status.VERIFIED,
            Inspection.Status.APPROVED);

    private final MonitoringPackageRepository packages;
    private final PackageSiteRepository sites;
    private final FormalReportRepository reports;
    private final PackageEventRepository eventRepo;
    private final InspectionRepository inspections;
    private final InspectionService inspectionService;
    private final CampaWorkRepository works;
    private final AttachmentRepository attachments;
    private final MonitoringAccess access;
    private final MonitoringMapper mapper;
    private final PackageEventService events;
    private final OtpService otp;
    private final ReportService reportService;
    private final SiteActivityService siteActivities;
    private final TransactionTemplate tx;
    private final double boundaryMeters;
    private final PackageFieldAssignment fieldAssignment;

    public PackageServiceImpl(MonitoringPackageRepository packages, PackageSiteRepository sites, FormalReportRepository reports,
            PackageEventRepository eventRepo, InspectionRepository inspections, InspectionService inspectionService,
            CampaWorkRepository works, AttachmentRepository attachments, MonitoringAccess access, MonitoringMapper mapper,
            PackageEventService events, OtpService otp, ReportService reportService, SiteActivityService siteActivities,
            TransactionTemplate tx, @Value("${app.monitoring.boundary-meters:1000}") double boundaryMeters,
            PackageFieldAssignment fieldAssignment) {
        this.fieldAssignment = fieldAssignment;
        this.packages = packages;
        this.sites = sites;
        this.reports = reports;
        this.eventRepo = eventRepo;
        this.inspections = inspections;
        this.inspectionService = inspectionService;
        this.works = works;
        this.attachments = attachments;
        this.access = access;
        this.mapper = mapper;
        this.events = events;
        this.otp = otp;
        this.reportService = reportService;
        this.siteActivities = siteActivities;
        this.tx = tx;
        this.boundaryMeters = boundaryMeters;
    }

    @Transactional
    @Override
    public List<PackageDto> list(AppUser u) {
        List<MonitoringPackage> list = access.visiblePackages(u);
        if (list.isEmpty()) return List.of();
        List<Long> ids = list.stream().map(MonitoringPackage::getId).toList();
        Map<Long, List<PackageSite>> siteMap = sites.findByPackageIdIn(ids).stream().collect(Collectors.groupingBy(PackageSite::getPackageId));
        return list.stream().map(p -> {
            List<PackageSite> ps = siteMap.getOrDefault(p.getId(), List.of());
            if (p.getStatus().fieldWorkOpen()) refresh(p, ps);
            return mapper.pkg(p, ps, visibleReports(u, p), actions(u, p));
        }).toList();
    }

    @Transactional
    @Override
    public PackageDetailDto detail(AppUser u, Long id) {
        MonitoringPackage p = load(id);
        access.requireView(u, p);
        if (p.getStatus() == PackageStatus.ASSIGNED && u.getRole() == Role.FACILITATOR) {
            p.setStatus(PackageStatus.NOT_INITIATED);
            events.record(p.getId(), null, "PACKAGE_VIEWED", "Assignment acknowledged by TPM&E entity", u);
        }
        List<PackageSite> ps = sites.findByPackageIdOrderByDivisionNameAscLogframeCodeAscIdAsc(id);
        boolean withSites = access.canSeeSites(u, p);
        Map<Long, List<PackageSiteActivity>> bySite = withSites ? siteActivities.ensure(ps) : siteActivities.load(ids(ps));
        if (p.getStatus().fieldWorkOpen()) refresh(p, ps, bySite);
        List<PackageSite> shown = withSites ? mine(u, ps) : List.of();
        List<List<PackageSiteActivity>> shownActs = shown.stream().map(s -> bySite.getOrDefault(s.getId(), List.of())).toList();
        Map<Long, String> paths = withSites ? siteActivities.paths(shownActs) : Map.of();
        Map<Long, SiteActivityService.Approval> approvals = withSites ? siteActivities.approvals(shownActs) : Map.of();
        boolean locations = access.canSeeLocations(u, p);
        List<SiteDto> siteDtos = shown.stream().map(s -> mapper.site(s, siteActivities.dtos(bySite.get(s.getId()), paths, approvals)))
                .map(s -> locations ? s : new SiteDto(s.id(), s.workId(), s.workCode(), s.divisionName(), s.logframeCode(), s.activityName(),
                        s.workTypeName(), null, null, s.stratum(), s.status(), s.syncStatus(), s.evidenceStatus(), s.evidenceReason(),
                        s.unableReason(), s.inspectionId(), s.completedAt(), s.updatedByName(), s.activities(), s.assignedToId(),
                        s.assignedToName()))
                .toList();
        List<FormalReport> rs = visibleReports(u, p);
        return new PackageDetailDto(mapper.pkg(p, ps, rs, actions(u, p)), siteDtos, rs.stream().map(r -> mapper.report(r, p)).toList(),
                u.getRole().isNational() ? List.of() : eventRepo.findByPackageIdOrderByAtDesc(id).stream().map(mapper::event).toList());
    }

    @Transactional
    @Override
    public PackageDto initiate(AppUser u, Long id, boolean confirmed) {
        MonitoringPackage p = load(id);
        access.requireEntityHolder(u, p);
        if (!confirmed) throw ApiException.badRequest("Please confirm the initiation warning");
        if (p.getStatus() != PackageStatus.ASSIGNED && p.getStatus() != PackageStatus.NOT_INITIATED)
            throw ApiException.badRequest("Package is already initiated");
        fieldAssignment.requireWorkers(p);
        p.setStatus(PackageStatus.INITIATED);
        p.setInitiatedAt(Instant.now());
        p.setInitiatedByName(u.getFullName());
        p.setUpdatedAt(Instant.now());
        events.record(id, null, "PACKAGE_INITIATED", p.getSiteCount() + " locations revealed", u);
        events.notifyParties(p, true, true, MonitoringMapper.packageLabel(p.getPackageNo()) + " initiated",
                p.getEntityName() + " initiated monitoring for " + p.getStateName() + " (" + p.getCycle() + "), " + p.getSiteCount()
                        + " locations.");
        recordDistribution(p, u, fieldAssignment.distribute(p, u));
        List<PackageSite> ps = sites.findByPackageIdOrderByDivisionNameAscLogframeCodeAscIdAsc(id);
        return mapper.pkg(p, ps, reports.findByPackageIdOrderByTypeAscVersionDesc(id), actions(u, p));
    }

    @Transactional
    @Override
    public PackageDto distribute(AppUser u, Long id) {
        MonitoringPackage p = load(id);
        access.requireEntityHolder(u, p);
        requireFieldWork(p);
        fieldAssignment.requireWorkers(p);
        PackageFieldAssignment.Result r = fieldAssignment.distribute(p, u);
        if (r.sites() == 0 && r.unassigned() == 0) throw ApiException.badRequest("All works/sites are already assigned to field enumerators");
        recordDistribution(p, u, r);
        List<PackageSite> ps = sites.findByPackageIdOrderByDivisionNameAscLogframeCodeAscIdAsc(id);
        return mapper.pkg(p, ps, reports.findByPackageIdOrderByTypeAscVersionDesc(id), actions(u, p));
    }

    /** Ground workers see only the sites distributed to them, team leads those of their team (legacy undistributed packages: all). */
    private List<PackageSite> mine(AppUser u, List<PackageSite> ps) {
        if (u.getRole() != Role.GROUND_WORKER && u.getRole() != Role.TEAM_LEAD) return ps;
        if (ps.stream().allMatch(s -> s.getAssignedToId() == null)) return ps;
        Set<Long> who = fieldAssignment.teamOf(u);
        return ps.stream().filter(s -> s.getAssignedToId() != null && who.contains(s.getAssignedToId())).toList();
    }

    private void recordDistribution(MonitoringPackage p, AppUser u, PackageFieldAssignment.Result r) {
        if (r.sites() == 0) return;
        events.record(p.getId(), null, "WORKS_DISTRIBUTED", r.sites() + " works / " + r.forms() + " activity forms distributed to "
                + r.workers() + " field enumerator(s)" + (r.unassigned() > 0 ? ", " + r.unassigned() + " not assigned" : ""), u);
    }

    @Transactional
    @Override
    public Map<String, Object> openForm(AppUser u, Long siteId, Long siteActivityId) {
        PackageSite s = loadSite(siteId);
        MonitoringPackage p = load(s.getPackageId());
        access.requireFieldUser(u, p);
        if (s.getInspectionId() != null && inspections.existsById(s.getInspectionId()))
            return Map.of("inspectionId", s.getInspectionId(), "siteId", s.getId());
        List<PackageSiteActivity> rows = siteActivities.ensure(List.of(s)).getOrDefault(s.getId(), List.of());
        if (rows.isEmpty()) return openWholeWork(u, p, s);
        PackageSiteActivity r = siteActivityId == null
                ? rows.stream().filter(x -> x.getStatus() != SiteStatus.COMPLETED).findFirst().orElse(rows.get(0))
                : rows.stream().filter(x -> x.getId().equals(siteActivityId)).findFirst()
                        .orElseThrow(() -> ApiException.notFound("Site activity"));
        if (r.getInspectionId() != null && inspections.existsById(r.getInspectionId()))
            return Map.of("inspectionId", r.getInspectionId(), "siteId", s.getId(), "siteActivityId", r.getId());
        requireFieldWork(p);
        if (s.getStatus() == SiteStatus.UNABLE_TO_VISIT) throw ApiException.badRequest("Site is declared Unable to Visit - the declaration is final");
        if (s.getAssignedToId() == null && !fieldAssignment.groundWorkers(p).isEmpty()) {
            // initiated before distribution existed: hand the works to the ground workers first
            recordDistribution(p, u, fieldAssignment.distribute(p, u));
            if (r.getInspectionId() != null)
                return Map.of("inspectionId", r.getInspectionId(), "siteId", s.getId(), "siteActivityId", r.getId());
        }
        var work = works.findById(s.getWorkId()).orElse(null);
        Inspection i;
        if (work == null) {
            i = fieldAssignment.openRow(p, u, u, s, r);
        } else {
            Long formId = siteActivities.formFor(r);
            i = inspectionService.createForWork(u, work, u, formId, null, "TPME_PACKAGE", null,
                    new InspectionService.ActivityTarget(r.getSeq(), r.getActivityName(), r.getCampaActivityId()));
        }
        r.setInspectionId(i.getId());
        r.setStatus(SiteStatus.DRAFT);
        r.setUpdatedByName(u.getFullName());
        r.setUpdatedAt(Instant.now());
        if (s.getStatus() == SiteStatus.NOT_STARTED) s.setStatus(SiteStatus.DRAFT);
        touch(s, u);
        markInProgress(p, u);
        events.record(p.getId(), null, "SITE_FORM_OPENED", label(s) + " / " + r.getActivityName()
                + (r.getLogframeCode() == null ? "" : " [" + r.getLogframeCode() + "]") + " -> inspection #" + i.getId(), u);
        return Map.of("inspectionId", i.getId(), "siteId", s.getId(), "siteActivityId", r.getId());
    }

    private Map<String, Object> openWholeWork(AppUser u, MonitoringPackage p, PackageSite s) {
        requireFieldWork(p);
        if (s.getStatus() == SiteStatus.UNABLE_TO_VISIT) throw ApiException.badRequest("Site is declared Unable to Visit - the declaration is final");
        var work = works.findById(s.getWorkId()).orElseThrow(() -> ApiException.notFound("APO work"));
        Inspection i = inspectionService.createForWork(u, work, u, null, null, "TPME_PACKAGE", null);
        s.setInspectionId(i.getId());
        s.setStatus(SiteStatus.DRAFT);
        touch(s, u);
        markInProgress(p, u);
        events.record(p.getId(), null, "SITE_FORM_OPENED", label(s) + " -> inspection #" + i.getId(), u);
        return Map.of("inspectionId", i.getId(), "siteId", s.getId());
    }

    @Transactional
    @Override
    public SiteDto unableToVisit(AppUser u, Long siteId, UnableToVisitRequest r) {
        PackageSite s = loadSite(siteId);
        MonitoringPackage p = load(s.getPackageId());
        access.requireFieldUser(u, p);
        requireFieldWork(p);
        if (s.getStatus() == SiteStatus.COMPLETED) throw ApiException.badRequest("Site is already completed");
        if (s.getStatus() == SiteStatus.UNABLE_TO_VISIT) throw ApiException.badRequest("Unable to Visit has already been declared");
        List<Long> ids = r.evidenceIds() == null ? List.of() : r.evidenceIds().stream().distinct().toList();
        if (ids.isEmpty()) throw ApiException.badRequest("Upload at least one evidence file (photo / letter) for Unable to Visit");
        if (attachments.findByIdIn(ids).size() != ids.size()) throw ApiException.badRequest("Evidence file not found");
        s.setStatus(SiteStatus.UNABLE_TO_VISIT);
        s.setUnableReason(r.reason().trim());
        s.setUnableEvidenceIds(ids.stream().map(String::valueOf).collect(Collectors.joining(",")));
        touch(s, u);
        markInProgress(p, u);
        events.record(p.getId(), null, "SITE_UNABLE_TO_VISIT", label(s) + ": " + r.reason().trim(), u);
        return mapper.site(s);
    }

    @Transactional
    @Override
    public SiteDto evidence(AppUser u, Long siteId, EvidenceRequest r) {
        PackageSite s = loadSite(siteId);
        MonitoringPackage p = load(s.getPackageId());
        access.requireFieldUser(u, p);
        requireFieldWork(p);
        EvidenceStatus st;
        try {
            st = EvidenceStatus.valueOf(r.status());
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Unknown evidence status " + r.status());
        }
        if (st != EvidenceStatus.VALID && (r.reason() == null || r.reason().isBlank()))
            throw ApiException.badRequest("Reason is mandatory for evidence captured outside the boundary or rejected");
        s.setEvidenceStatus(st);
        s.setEvidenceReason(st == EvidenceStatus.VALID ? null : r.reason().trim());
        touch(s, u);
        events.record(p.getId(), null, "SITE_EVIDENCE_" + st.name(), label(s) + (s.getEvidenceReason() == null ? "" : ": " + s.getEvidenceReason()), u);
        return mapper.site(s);
    }

    @Transactional
    @Override
    public CompletenessDto completeness(AppUser u, Long id) {
        MonitoringPackage p = load(id);
        access.requireView(u, p);
        List<PackageSite> ps = sites.findByPackageIdOrderByDivisionNameAscLogframeCodeAscIdAsc(id);
        if (p.getStatus().fieldWorkOpen()) refresh(p, ps);
        return completeness(ps, access.canSeeLocations(u, p));
    }

    @Override
    public CompletenessDto completeness(List<PackageSite> ps, boolean withSites) {
        long completed = ps.stream().filter(s -> s.getStatus() == SiteStatus.COMPLETED).count();
        long unable = ps.stream().filter(s -> s.getStatus() == SiteStatus.UNABLE_TO_VISIT).count();
        List<PackageSite> pending = ps.stream().filter(s -> !isFinal(s)).toList();
        return new CompletenessDto(ps.size(), completed, unable, pending.size(), !ps.isEmpty() && pending.isEmpty(),
                withSites ? pending.stream().map(mapper::site).toList() : List.of());
    }

    @Transactional
    @Override
    public OtpSentDto requestOtp(AppUser u, Long id) {
        MonitoringPackage p = load(id);
        access.requireEntityHolder(u, p);
        requireFieldWork(p);
        List<PackageSite> ps = sites.findByPackageIdOrderByDivisionNameAscLogframeCodeAscIdAsc(id);
        refresh(p, ps);
        CompletenessDto c = completeness(ps, false);
        if (!c.ready()) throw ApiException.badRequest(c.pending() + " site(s) are still pending - every site must be Completed or Unable to Visit");
        return otp.issue(OTP_PURPOSE, id, u);
    }

    @Override
    public PackageDto submit(AppUser u, Long id, String code) {
        MonitoringPackage check = load(id);
        access.requireEntityHolder(u, check);
        requireFieldWork(check);
        otp.verify(OTP_PURPOSE, id, u, code);
        return tx.execute(t -> {
            MonitoringPackage p = load(id);
            List<PackageSite> ps = sites.findByPackageIdOrderByDivisionNameAscLogframeCodeAscIdAsc(id);
            refresh(p, ps);
            if (!completeness(ps, false).ready()) throw ApiException.badRequest("Some sites are still pending");
            p.setStatus(PackageStatus.ONLINE_SUBMITTED);
            p.setSubmittedAt(Instant.now());
            p.setSubmittedByName(u.getFullName());
            p.setUpdatedAt(Instant.now());
            events.record(id, null, "ONLINE_SUBMITTED", "Final online submission with OTP; " + ps.size() + " sites", u);
            events.notifyParties(p, true, true, "Online data submitted - " + MonitoringMapper.packageLabel(p.getPackageNo()),
                    p.getEntityName() + " submitted field monitoring data for " + p.getStateName() + " (" + p.getCycle() + ").");
            return mapper.pkg(p, ps, reports.findByPackageIdOrderByTypeAscVersionDesc(id), actions(u, p));
        });
    }

    @Override
    public void refresh(MonitoringPackage p, List<PackageSite> ps) {
        refresh(p, ps, siteActivities.load(ids(ps)));
    }

    @Override
    public void refresh(MonitoringPackage p, List<PackageSite> ps, Map<Long, List<PackageSiteActivity>> bySite) {
        List<Long> ids = new ArrayList<>(ps.stream().map(PackageSite::getInspectionId).filter(java.util.Objects::nonNull).toList());
        ids.addAll(siteActivities.inspectionIds(bySite.values()));
        if (ids.isEmpty()) return;
        Map<Long, Inspection> byId = inspections.findAllById(ids).stream().collect(Collectors.toMap(Inspection::getId, i -> i));
        boolean any = false;
        for (PackageSite s : ps) {
            List<PackageSiteActivity> rows = bySite.get(s.getId());
            if (s.getInspectionId() == null && rows != null && !rows.isEmpty()) {
                if (s.getStatus() == SiteStatus.UNABLE_TO_VISIT) continue;
                siteActivities.refresh(s, rows, byId);
                if (s.getEvidenceStatus() == null && s.getStatus() == SiteStatus.COMPLETED) {
                    boolean out = rows.stream().map(r -> r.getInspectionId() == null ? null : byId.get(r.getInspectionId()))
                            .filter(java.util.Objects::nonNull).anyMatch(i -> outside(s, i));
                    s.setEvidenceStatus(out ? EvidenceStatus.OUTSIDE_BOUNDARY : EvidenceStatus.VALID);
                }
                if (s.getStatus() != SiteStatus.NOT_STARTED) any = true;
                continue;
            }
            Inspection i = s.getInspectionId() == null ? null : byId.get(s.getInspectionId());
            if (i == null || s.getStatus() == SiteStatus.UNABLE_TO_VISIT) continue;
            SiteStatus next = DONE.contains(i.getStatus()) ? SiteStatus.COMPLETED : SiteStatus.DRAFT;
            if (next != s.getStatus()) {
                s.setStatus(next);
                s.setCompletedAt(next == SiteStatus.COMPLETED ? (i.getSubmittedAt() != null ? i.getSubmittedAt() : Instant.now()) : null);
                s.setUpdatedAt(Instant.now());
            }
            if (s.getEvidenceStatus() == null && next == SiteStatus.COMPLETED) {
                s.setEvidenceStatus(outside(s, i) ? EvidenceStatus.OUTSIDE_BOUNDARY : EvidenceStatus.VALID);
            }
            any = true;
        }
        if (any && p.getStatus() == PackageStatus.INITIATED) p.setStatus(PackageStatus.IN_PROGRESS);
    }

    private boolean outside(PackageSite s, Inspection i) {
        if (s.getLatitude() == null || s.getLongitude() == null || i.getLatitude() == null || i.getLongitude() == null) return false;
        return haversine(s.getLatitude(), s.getLongitude(), i.getLatitude(), i.getLongitude()) > boundaryMeters;
    }

    public static double haversine(double lat1, double lon1, double lat2, double lon2) {
        double r = 6_371_000;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.asin(Math.sqrt(a));
    }

    /** Completed sites with evidence outside the boundary need a reason; rejected evidence blocks completion. */
    public static boolean isFinal(PackageSite s) {
        if (s.getStatus() == SiteStatus.UNABLE_TO_VISIT) return true;
        if (s.getStatus() != SiteStatus.COMPLETED) return false;
        if (s.getEvidenceStatus() == EvidenceStatus.REJECTED) return false;
        return s.getEvidenceStatus() != EvidenceStatus.OUTSIDE_BOUNDARY || (s.getEvidenceReason() != null && !s.getEvidenceReason().isBlank());
    }

    @Override
    public List<FormalReport> visibleReports(AppUser u, MonitoringPackage p) {
        List<FormalReport> all = reports.findByPackageIdOrderByTypeAscVersionDesc(p.getId());
        if (!u.getRole().isNational()) return all;
        return all.stream().filter(r -> r.getStatus() == in.gov.campa.monitoring.constant.ReportEnums.ReportStatus.APPROVED).toList();
    }

    @Override
    public List<String> actions(AppUser u, MonitoringPackage p) {
        List<String> a = new ArrayList<>();
        PackageStatus st = p.getStatus();
        boolean holder = u.getRole() == Role.FACILITATOR && u.getId().equals(p.getEntityUserId());
        if (holder && (st == PackageStatus.ASSIGNED || st == PackageStatus.NOT_INITIATED)) a.add("INITIATE");
        if (u.getRole().isTpme() && access.canView(u, p) && st.fieldWorkOpen()) a.add("FIELD_WORK");
        if (holder && st.fieldWorkOpen()) a.add("SUBMIT");
        if (holder && st.fieldWorkOpen()) a.add("DISTRIBUTE");
        a.addAll(reportService.reportActions(u, p));
        return a;
    }

    @Override
    public MonitoringPackage load(Long id) {
        return packages.findById(id).orElseThrow(() -> ApiException.notFound("Package"));
    }

    private PackageSite loadSite(Long id) {
        return sites.findById(id).orElseThrow(() -> ApiException.notFound("Site"));
    }

    private void requireFieldWork(MonitoringPackage p) {
        access.requireWritable(p);
        if (!p.getStatus().fieldWorkOpen())
            throw ApiException.badRequest(p.getStatus().locationsRevealed() ? "Field data has already been submitted for this package"
                    : "Initiate the package first");
    }

    private void markInProgress(MonitoringPackage p, AppUser u) {
        if (p.getStatus() == PackageStatus.INITIATED) {
            p.setStatus(PackageStatus.IN_PROGRESS);
            events.record(p.getId(), null, "FIELD_MONITORING_STARTED", null, u);
        }
    }

    private static List<Long> ids(List<PackageSite> ps) {
        return ps.stream().map(PackageSite::getId).toList();
    }

    private static void touch(PackageSite s, AppUser u) {
        s.setUpdatedByName(u.getFullName());
        s.setUpdatedAt(Instant.now());
    }

    private static String label(PackageSite s) {
        return Arrays.asList(s.getWorkCode(), s.getDivisionName()).stream().filter(java.util.Objects::nonNull)
                .collect(Collectors.joining(", "));
    }
}
