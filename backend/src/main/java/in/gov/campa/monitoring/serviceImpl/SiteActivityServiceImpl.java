package in.gov.campa.monitoring.serviceImpl;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;

import in.gov.campa.monitoring.constant.SiteEnums.SiteStatus;
import in.gov.campa.monitoring.dto.CampaActivityDto;
import in.gov.campa.monitoring.dto.SiteActivityDto;
import in.gov.campa.monitoring.jpa.CampaActivity;
import in.gov.campa.monitoring.jpa.CampaWork;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.jpa.LogFrame;
import in.gov.campa.monitoring.jpa.PackageSite;
import in.gov.campa.monitoring.jpa.PackageSiteActivity;
import in.gov.campa.monitoring.jpa.apo.ProgressActivity;
import in.gov.campa.monitoring.repository.CampaWorkRepository;
import in.gov.campa.monitoring.repository.InspectionRepository;
import in.gov.campa.monitoring.repository.LogFrameRepository;
import in.gov.campa.monitoring.repository.PackageSiteActivityRepository;
import in.gov.campa.monitoring.repository.apo.ProgressActivityRepository;
import in.gov.campa.monitoring.service.ActivityTreeService;
import in.gov.campa.monitoring.service.SiteActivityService;

/**
 * Activity-wise monitoring of a site: every APO activity of the work gets its own row, resolved to the CAMPA master
 * activity (sub-activity + work type + name) and the log frame linked to it. Site status rolls up from the rows.
 */
@Service
public class SiteActivityServiceImpl implements SiteActivityService {
    private static final Set<Inspection.Status> DONE = Set.of(Inspection.Status.SUBMITTED, Inspection.Status.VERIFIED,
            Inspection.Status.APPROVED);

    private final PackageSiteActivityRepository rows;
    private final CampaWorkRepository works;
    private final WorkInspectionSupport workSupport;
    private final ActivityTreeService tree;
    private final LogFrameRepository logframes;
    private final InspectionRepository inspections;
    private final MonitoringMapper mapper;
    private final ProgressActivityRepository progress;

    public SiteActivityServiceImpl(PackageSiteActivityRepository rows, CampaWorkRepository works, WorkInspectionSupport workSupport,
            ActivityTreeService tree, LogFrameRepository logframes, InspectionRepository inspections, MonitoringMapper mapper,
            ProgressActivityRepository progress) {
        this.progress = progress;
        this.rows = rows;
        this.works = works;
        this.workSupport = workSupport;
        this.tree = tree;
        this.logframes = logframes;
        this.inspections = inspections;
        this.mapper = mapper;
    }

    @Override
    public Map<Long, List<PackageSiteActivity>> ensure(List<PackageSite> sites) {
        Map<Long, List<PackageSiteActivity>> bySite = load(sites.stream().map(PackageSite::getId).toList());
        relink(sites, bySite);
        List<PackageSite> missing = sites.stream().filter(s -> s.getInspectionId() == null && !bySite.containsKey(s.getId())).toList();
        if (missing.isEmpty()) return bySite;
        Map<Long, CampaWork> workMap = works.findAllById(missing.stream().map(PackageSite::getWorkId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(CampaWork::getWorkId, w -> w));
        Links lfCache = new Links();
        Map<Long, List<CampaActivity>> subCache = new HashMap<>();
        Set<Long> feedRefs = missing.stream().filter(s -> !workMap.containsKey(s.getWorkId()))
                .flatMap(s -> refs(s.getApoActivityRefs()).stream()).collect(Collectors.toSet());
        Map<Long, ProgressActivity> feed = new HashMap<>();
        if (!feedRefs.isEmpty()) progress.findByExternalProgressIdIn(feedRefs).forEach(pa -> feed.putIfAbsent(pa.getExternalProgressId(), pa));
        List<PackageSiteActivity> created = new ArrayList<>();
        for (PackageSite s : missing) {
            CampaWork w = workMap.get(s.getWorkId());
            Set<Long> refs = refs(s.getApoActivityRefs());
            if (w == null) {
                if (refs.isEmpty()) continue;
                List<PackageSiteActivity> list = new ArrayList<>();
                int seq = 0;
                for (ProgressActivity pa : refs.stream().sorted().map(feed::get).filter(Objects::nonNull).toList()) {
                    List<CampaActivity> paSub = pa.getSubActivityId() == null ? List.of()
                            : subCache.computeIfAbsent(pa.getSubActivityId().longValue(), tree::ofSubActivity);
                    PackageSiteActivity r = row(s, null, List.of(), ++seq, pa.getExternalProgressId(),
                            pa.getActivityName() == null ? "Activity" : pa.getActivityName(), "", lfCache);
                    tree.match(paSub, pa.getWorkTypeId(), r.getActivityName()).ifPresent(c -> link(r, c, lfCache));
                    list.add(r);
                }
                created.addAll(list);
                bySite.put(s.getId(), list);
                continue;
            }
            List<CampaActivity> sub = w.getMajorheadId() == null ? List.of()
                    : subCache.computeIfAbsent(w.getMajorheadId().longValue(), tree::ofSubActivity);
            JsonNode acts = workSupport.activities(w);
            List<PackageSiteActivity> list = new ArrayList<>();
            if (acts.isEmpty()) {
                list.add(row(s, w, sub, 0, null, s.getActivityName() == null ? w.getMajorheadName() : s.getActivityName(), "", lfCache));
            } else {
                for (int k = 0; k < acts.size(); k++) {
                    JsonNode a = acts.get(k);
                    Long ref = a.path("id").isNumber() ? a.path("id").asLong() : null;
                    // APO-package sites monitor only the activity lines sampled into the package
                    if (!refs.isEmpty() && (ref == null || !refs.contains(ref))) continue;
                    // seq stays the 1-based position in the work's activity list so it matches the wa{n}_ form keys
                    list.add(row(s, w, sub, k + 1, ref, a.path("name").asText("Activity"), a.path("description").asText(""), lfCache));
                }
                if (list.isEmpty())
                    list.add(row(s, w, sub, 0, null, s.getActivityName() == null ? w.getMajorheadName() : s.getActivityName(), "", lfCache));
            }
            created.addAll(list);
            bySite.put(s.getId(), list);
        }
        rows.saveAll(created);
        return bySite;
    }

    /**
     * Rows created before the activity master was matched (or before the master was loaded) and not yet opened as a
     * form are matched again, so the log-frame form National mapped to the activity applies to them too.
     */
    private void relink(List<PackageSite> sites, Map<Long, List<PackageSiteActivity>> bySite) {
        Links lfCache = new Links();
        List<PackageSiteActivity> changed = new ArrayList<>();
        for (PackageSiteActivity r : bySite.values().stream().flatMap(List::stream).toList()) {
            if (r.getCampaActivityId() == null || r.getStatus() == SiteStatus.COMPLETED) continue;
            LogFrame l = lfCache.of(r.getCampaActivityId());
            if (l != null && !l.getId().equals(r.getLogframeId())) {
                apply(r, l);
                r.setUpdatedAt(Instant.now());
                changed.add(r);
            }
        }
        Map<Long, PackageSite> siteById = sites.stream().collect(Collectors.toMap(PackageSite::getId, s -> s, (a, b) -> a));
        List<PackageSiteActivity> todo = bySite.values().stream().flatMap(List::stream)
                .filter(r -> r.getCampaActivityId() == null && r.getInspectionId() == null).toList();
        if (todo.isEmpty()) {
            if (!changed.isEmpty()) rows.saveAll(changed);
            return;
        }
        Set<Long> workIds = todo.stream().map(r -> siteById.get(r.getSiteId())).filter(Objects::nonNull).map(PackageSite::getWorkId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, CampaWork> workMap = works.findAllById(workIds).stream().collect(Collectors.toMap(CampaWork::getWorkId, w -> w));
        Set<Long> feedRefs = todo.stream().map(PackageSiteActivity::getWorkActivityRef).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ProgressActivity> feed = new HashMap<>();
        if (!feedRefs.isEmpty()) progress.findByExternalProgressIdIn(feedRefs).forEach(pa -> feed.putIfAbsent(pa.getExternalProgressId(), pa));
        Map<Long, List<CampaActivity>> subCache = new HashMap<>();
        for (PackageSiteActivity r : todo) {
            PackageSite s = siteById.get(r.getSiteId());
            CampaWork w = s == null ? null : workMap.get(s.getWorkId());
            ProgressActivity pa = r.getWorkActivityRef() == null ? null : feed.get(r.getWorkActivityRef());
            Integer subId = w != null && w.getMajorheadId() != null ? w.getMajorheadId()
                    : pa != null && pa.getSubActivityId() != null ? pa.getSubActivityId().intValue() : null;
            Integer workType = w != null ? w.getWorkType() : pa != null ? pa.getWorkTypeId() : null;
            if (subId == null) continue;
            List<CampaActivity> sub = subCache.computeIfAbsent(subId.longValue(), tree::ofSubActivity);
            tree.match(sub, workType, r.getActivityName()).ifPresent(c -> {
                link(r, c, lfCache);
                r.setUpdatedAt(Instant.now());
                changed.add(r);
            });
        }
        if (!changed.isEmpty()) rows.saveAll(changed);
    }

    private static Set<Long> refs(String csv) {
        if (csv == null || csv.isBlank()) return Set.of();
        Set<Long> out = new java.util.HashSet<>();
        for (String t : csv.split(",")) {
            String v = t.trim();
            if (!v.isEmpty()) out.add(Long.parseLong(v));
        }
        return out;
    }

    @Override
    public Map<Long, List<PackageSiteActivity>> load(Collection<Long> siteIds) {
        if (siteIds.isEmpty()) return new HashMap<>();
        return rows.findBySiteIdInOrderBySiteIdAscSeqAsc(siteIds).stream()
                .collect(Collectors.groupingBy(PackageSiteActivity::getSiteId, HashMap::new, Collectors.toList()));
    }

    private PackageSiteActivity row(PackageSite s, CampaWork w, List<CampaActivity> sub, int seq, Long ref, String name, String desc,
            Links lfCache) {
        PackageSiteActivity r = new PackageSiteActivity();
        r.setPackageId(s.getPackageId());
        r.setSiteId(s.getId());
        r.setSeq(seq);
        r.setWorkActivityRef(ref);
        r.setActivityName(cut(name.trim(), 400));
        r.setDescription(cut(desc == null ? "" : desc.trim(), 1000));
        if (w != null) tree.match(sub, w.getWorkType(), name).ifPresent(c -> link(r, c, lfCache));
        return r;
    }

    private void link(PackageSiteActivity r, CampaActivity c, Links lfCache) {
        r.setCampaActivityId(c.getId());
        apply(r, lfCache.of(c.getId()));
    }

    private static void apply(PackageSiteActivity r, LogFrame l) {
        r.setLogframeId(l == null ? null : l.getId());
        r.setLogframeCode(l == null ? null : l.getCode());
        r.setLogframeName(l == null ? null : l.getName());
    }

    /** Effective activity -> log frame lookups for one batch (loaded once, see {@link ActivityTreeService#effectiveLogframes}). */
    private final class Links {
        private Map<Long, Long> effective;
        private final Map<Long, LogFrame> frames = new HashMap<>();

        LogFrame of(Long campaActivityId) {
            if (campaActivityId == null) return null;
            if (effective == null) effective = tree.effectiveLogframes();
            Long id = effective.get(campaActivityId);
            return id == null ? null : frames.computeIfAbsent(id, k -> logframes.findById(k).orElse(null));
        }
    }

    @Override
    public Long formFor(PackageSiteActivity r) {
        if (r.getCampaActivityId() != null && r.getStatus() != SiteStatus.COMPLETED) {
            LogFrame l = new Links().of(r.getCampaActivityId());
            if (l != null && !l.getId().equals(r.getLogframeId())) apply(r, l);
        }
        if (r.getLogframeId() == null) return null;
        return logframes.findById(r.getLogframeId()).map(LogFrame::getFormTemplateId).orElse(null);
    }

    @Override
    public void refresh(PackageSite s, List<PackageSiteActivity> list, Map<Long, Inspection> byId) {
        if (list == null || list.isEmpty() || s.getStatus() == SiteStatus.UNABLE_TO_VISIT) return;
        for (PackageSiteActivity r : list) {
            Inspection i = r.getInspectionId() == null ? null : byId.get(r.getInspectionId());
            if (i == null) continue;
            SiteStatus next = DONE.contains(i.getStatus()) ? SiteStatus.COMPLETED
                    : i.getStatus() == Inspection.Status.ASSIGNED ? SiteStatus.NOT_STARTED : SiteStatus.DRAFT;
            if (next != r.getStatus() || !Objects.equals(r.getScore(), i.getScore())) {
                r.setStatus(next);
                r.setScore(i.getScore());
                r.setCompletedAt(next == SiteStatus.COMPLETED ? (i.getSubmittedAt() != null ? i.getSubmittedAt() : Instant.now()) : null);
                r.setUpdatedAt(Instant.now());
            }
        }
        boolean all = list.stream().allMatch(r -> r.getStatus() == SiteStatus.COMPLETED);
        boolean any = list.stream().anyMatch(r -> r.getStatus() != SiteStatus.NOT_STARTED);
        SiteStatus site = all ? SiteStatus.COMPLETED : any ? SiteStatus.DRAFT : SiteStatus.NOT_STARTED;
        if (site != s.getStatus()) {
            s.setStatus(site);
            s.setCompletedAt(all ? list.stream().map(PackageSiteActivity::getCompletedAt).filter(Objects::nonNull)
                    .max(Instant::compareTo).orElse(Instant.now()) : null);
            s.setUpdatedAt(Instant.now());
        }
    }

    @Override
    public List<Long> inspectionIds(Collection<List<PackageSiteActivity>> all) {
        return all.stream().flatMap(List::stream).map(PackageSiteActivity::getInspectionId).filter(Objects::nonNull).toList();
    }

    @Override
    public Map<Long, String> paths(Collection<List<PackageSiteActivity>> all) {
        return tree.paths(all.stream().flatMap(List::stream).map(PackageSiteActivity::getCampaActivityId).filter(Objects::nonNull)
                .collect(Collectors.toSet()));
    }

    @Override
    public List<SiteActivityDto> dtos(List<PackageSiteActivity> list, Map<Long, String> paths, Map<Long, Approval> approvals) {
        if (list == null || list.isEmpty()) return List.of();
        return list.stream().map(r -> {
            Approval a = r.getInspectionId() == null ? null : approvals.get(r.getInspectionId());
            return mapper.siteActivity(r, r.getCampaActivityId() == null ? null : paths.get(r.getCampaActivityId()),
                    a == null ? null : a.status(), a == null ? null : a.approverId());
        }).toList();
    }

    /** Same rule as InspectionServiceImpl.approver: the team lead for a ground worker's form, otherwise the facilitator. */
    @Override
    public Map<Long, Approval> approvals(Collection<List<PackageSiteActivity>> all) {
        List<Long> ids = inspectionIds(all);
        Map<Long, Approval> out = new HashMap<>();
        for (int k = 0; k < ids.size(); k += 1000) {
            for (Object[] r : inspections.approvalInfo(ids.subList(k, Math.min(ids.size(), k + 1000)))) {
                Long inspector = (Long) r[2], tl = (Long) r[4], fac = (Long) r[5];
                boolean gw = r[3] == in.gov.campa.monitoring.constant.Role.GROUND_WORKER;
                Long approver = gw && tl != null && !tl.equals(inspector) ? tl : fac;
                out.put((Long) r[0], new Approval(((Enum<?>) r[1]).name(), approver));
            }
        }
        return out;
    }

    private static String cut(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n);
    }
}
