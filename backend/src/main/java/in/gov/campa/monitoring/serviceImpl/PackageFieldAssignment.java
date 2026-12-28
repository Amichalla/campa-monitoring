package in.gov.campa.monitoring.serviceImpl;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.constant.SiteEnums.SiteStatus;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.Activity;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.CampaWork;
import in.gov.campa.monitoring.jpa.FormTemplate;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.jpa.MonitoringPackage;
import in.gov.campa.monitoring.jpa.PackageSite;
import in.gov.campa.monitoring.jpa.PackageSiteActivity;
import in.gov.campa.monitoring.jpa.apo.ProgressActivity;
import in.gov.campa.monitoring.repository.CampaWorkRepository;
import in.gov.campa.monitoring.repository.FormTemplateRepository;
import in.gov.campa.monitoring.repository.InspectionRepository;
import in.gov.campa.monitoring.repository.PackageSiteRepository;
import in.gov.campa.monitoring.repository.UserRepository;
import in.gov.campa.monitoring.repository.apo.ProgressActivityRepository;
import in.gov.campa.monitoring.service.FormService;
import in.gov.campa.monitoring.service.NotificationService;
import in.gov.campa.monitoring.service.SiteActivityService;

/**
 * Distributes the works/sites of an initiated package to the TPM&E entity's ground workers and pre-creates one
 * log-frame form (inspection) per monitored activity.
 * <ul>
 * <li>A site (work) goes to one ground worker as a whole, so one visit covers all its activities.</li>
 * <li>Workers of the site's division are preferred; when the division has none, the State/UT pool is used.</li>
 * <li>Least-loaded first (activities, then sites), biggest sites first, so the load is as even as possible.</li>
 * <li>The form is the one National mapped to the activity's log frame; the worker's team lead approves it.</li>
 * </ul>
 * Re-running only distributes sites that are not yet assigned (e.g. after ground workers are added).
 */
@Service
public class PackageFieldAssignment {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(PackageFieldAssignment.class);
    public static final String MODE = "TPME_PACKAGE";

    private final UserRepository users;
    private final PackageSiteRepository sites;
    private final SiteActivityService siteActivities;
    private final InspectionRepository inspections;
    private final CampaWorkRepository works;
    private final ProgressActivityRepository progress;
    private final WorkInspectionSupport workSupport;
    private final FormTemplateRepository forms;
    private final FormService formService;
    private final NotificationService notifications;
    @org.springframework.beans.factory.annotation.Autowired @org.springframework.context.annotation.Lazy
    private in.gov.campa.monitoring.service.PortalNotifier notifier;
    private final ObjectMapper mapper;

    public PackageFieldAssignment(UserRepository users, PackageSiteRepository sites, SiteActivityService siteActivities,
            InspectionRepository inspections, CampaWorkRepository works, ProgressActivityRepository progress,
            WorkInspectionSupport workSupport, FormTemplateRepository forms, FormService formService,
            NotificationService notifications, ObjectMapper mapper) {
        this.users = users;
        this.sites = sites;
        this.siteActivities = siteActivities;
        this.inspections = inspections;
        this.works = works;
        this.progress = progress;
        this.workSupport = workSupport;
        this.forms = forms;
        this.formService = formService;
        this.notifications = notifications;
        this.mapper = mapper;
    }

    public record Result(int sites, int forms, int workers, int unassigned) {}

    /** Active ground workers of the package's TPM&E entity in the package's State/UT (all of the entity's when none). */
    public List<AppUser> groundWorkers(MonitoringPackage p) {
        if (p.getEntityUserId() == null) return List.of();
        List<AppUser> all = users.findByFacilitatorIdOrderByRoleAscFullNameAsc(p.getEntityUserId()).stream()
                .filter(u -> u.getRole() == Role.GROUND_WORKER && u.isActive()).toList();
        List<AppUser> state = all.stream().filter(u -> norm(u.getStateName()).equals(norm(p.getStateName()))).toList();
        return state.isEmpty() ? all : state;
    }

    /** The user plus, for a team lead, the ground workers reporting to them. */
    public Set<Long> teamOf(AppUser u) {
        Set<Long> out = new java.util.HashSet<>();
        out.add(u.getId());
        if (u.getRole() == Role.TEAM_LEAD) users.findByTeamLeadIdOrderByFullNameAsc(u.getId()).forEach(x -> out.add(x.getId()));
        return out;
    }

    public void requireWorkers(MonitoringPackage p) {
        if (groundWorkers(p).isEmpty())
            throw ApiException.badRequest("Add at least one active field enumerator for " + p.getStateName()
                    + " in Team & Users - works are distributed to field enumerators on initiation");
    }

    @Transactional
    public Result distribute(MonitoringPackage p, AppUser actor) {
        List<AppUser> pool = groundWorkers(p);
        if (pool.isEmpty()) return new Result(0, 0, 0, 0);
        long t0 = System.currentTimeMillis();
        List<PackageSite> ps = sites.findByPackageIdOrderByDivisionNameAscLogframeCodeAscIdAsc(p.getId());
        Map<Long, List<PackageSiteActivity>> bySite = siteActivities.ensure(ps);
        long t1 = System.currentTimeMillis();

        Map<Long, int[]> load = new LinkedHashMap<>();
        pool.forEach(u -> load.put(u.getId(), new int[2]));
        for (PackageSite s : ps) {
            int[] l = s.getAssignedToId() == null ? null : load.get(s.getAssignedToId());
            if (l != null) {
                l[0] += size(bySite.get(s.getId()));
                l[1]++;
            }
        }
        Map<String, List<AppUser>> byDivision = pool.stream().filter(u -> !norm(u.getDivisionName()).isEmpty())
                .collect(Collectors.groupingBy(u -> norm(u.getDivisionName())));

        List<PackageSite> todo = ps.stream()
                .filter(s -> s.getAssignedToId() == null && s.getInspectionId() == null && s.getStatus() != SiteStatus.UNABLE_TO_VISIT)
                .sorted(Comparator.comparingInt((PackageSite s) -> -size(bySite.get(s.getId()))).thenComparing(PackageSite::getId))
                .toList();
        if (todo.isEmpty()) return new Result(0, 0, 0, 0);

        Map<Long, CampaWork> workMap = works.findAllById(todo.stream().map(PackageSite::getWorkId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(CampaWork::getWorkId, Function.identity()));
        Set<Long> refs = todo.stream().filter(s -> !workMap.containsKey(s.getWorkId()))
                .flatMap(s -> bySite.getOrDefault(s.getId(), List.of()).stream()).map(PackageSiteActivity::getWorkActivityRef)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ProgressActivity> paMap = refs.isEmpty() ? Map.of()
                : progress.findByExternalProgressIdIn(refs).stream()
                        .collect(Collectors.toMap(ProgressActivity::getExternalProgressId, Function.identity(), (a, b) -> a));

        Map<Long, AppUser> byId = pool.stream().collect(Collectors.toMap(AppUser::getId, Function.identity()));
        Map<Long, int[]> given = new LinkedHashMap<>();
        Cache cache = new Cache();
        List<Inspection> made = new ArrayList<>();
        Instant now = Instant.now();
        int unassigned = 0;
        for (PackageSite s : todo) {
            List<AppUser> candidates = byDivision.getOrDefault(norm(s.getDivisionName()), pool);
            AppUser gw = candidates.stream().min(Comparator.comparingInt((AppUser u) -> load.get(u.getId())[0])
                    .thenComparingInt(u -> load.get(u.getId())[1]).thenComparing(AppUser::getId)).orElse(null);
            if (gw == null) {
                unassigned++;
                continue;
            }
            List<PackageSiteActivity> rows = bySite.getOrDefault(s.getId(), List.of());
            CampaWork w = workMap.get(s.getWorkId());
            for (PackageSiteActivity r : rows) {
                if (r.getInspectionId() != null) continue;
                Inspection i = inspections.save(newInspection(p, actor, gw, s, r, w, paMap.get(r.getWorkActivityRef()), cache));
                made.add(i);
                r.setInspectionId(i.getId());
                r.setStatus(SiteStatus.NOT_STARTED);
                r.setUpdatedAt(now);
            }
            s.setAssignedToId(gw.getId());
            s.setAssignedToName(gw.getFullName());
            s.setUpdatedAt(now);
            int n = rows.size();
            load.get(gw.getId())[0] += n;
            load.get(gw.getId())[1]++;
            int[] g = given.computeIfAbsent(gw.getId(), k -> new int[2]);
            g[0]++;
            g[1] += n;
        }
        sites.saveAll(todo);
        notify(p, given, byId);
        log.info("Package {} distributed: {} sites, {} forms to {} workers in {} ms (activity rows {} ms)", p.getId(),
                todo.size() - unassigned, made.size(), given.size(), System.currentTimeMillis() - t0, t1 - t0);
        return new Result(todo.size() - unassigned, made.size(), given.size(), unassigned);
    }

    /** One activity form opened directly by a field user (no distribution), for a work known only from PARIVESH. */
    @Transactional
    public Inspection openRow(MonitoringPackage p, AppUser actor, AppUser inspector, PackageSite s, PackageSiteActivity r) {
        ProgressActivity pa = r.getWorkActivityRef() == null ? null
                : progress.findByExternalProgressIdIn(Set.of(r.getWorkActivityRef())).stream().findFirst().orElse(null);
        return inspections.save(newInspection(p, actor, inspector, s, r, null, pa, new Cache()));
    }

    private Inspection newInspection(MonitoringPackage p, AppUser actor, AppUser gw, PackageSite s, PackageSiteActivity r, CampaWork w,
            ProgressActivity pa, Cache cache) {
        Activity activity = cache.activity(w != null ? w.getLogframeCode() : r.getLogframeCode());
        Long formId = cache.formFor(r);
        FormTemplate form = formId != null ? cache.form(formId) : cache.formOf(activity);
        Integer only = w != null && r.getSeq() > 0 ? r.getSeq() : null;

        Inspection i = new Inspection();
        i.setWork(w);
        if (w != null) i.setWorkWeight(WorkInspectionSupport.weight(w));
        i.setAssignmentMode(MODE);
        i.setAssignmentSeed(p.getId());
        i.setActivity(activity);
        i.setForm(form);
        String site = w != null ? WorkInspectionSupport.siteName(w) : (s.getWorkCode() != null ? s.getWorkCode() : "Work " + s.getWorkId());
        i.setSiteName(cut(site + " / " + r.getActivityName(), 250));
        i.setWorkActivitySeq(only);
        i.setWorkActivityName(r.getActivityName());
        i.setCampaActivityId(r.getCampaActivityId());
        ObjectNode answers = w != null ? workSupport.prefill(w, only) : prefill(p, s, pa);
        i.setStateName(w != null ? answers.path("state").asText(null) : WorkInspectionSupport.title(p.getStateName()));
        i.setDivisionName(s.getDivisionName());
        i.setFinYear(w != null && w.getFinYear() != null ? w.getFinYear() : p.getCycle());
        i.setLatitude(s.getLatitude());
        i.setLongitude(s.getLongitude());
        i.setInspector(gw);
        i.setAssignedBy(actor);
        i.setTeamLead(gw.getTeamLead());
        i.setFacilitator(gw.getFacilitator());
        i.setStatus(Inspection.Status.ASSIGNED);
        i.setAnswersJson(answers.toString());
        return i;
    }

    /** Pre-filled answers for a work that is only known from the PARIVESH progress feed. */
    private ObjectNode prefill(MonitoringPackage p, PackageSite s, ProgressActivity pa) {
        ObjectNode a = mapper.createObjectNode();
        a.put("site_name", s.getWorkCode() != null ? s.getWorkCode() : "Work " + s.getWorkId());
        a.put("state", WorkInspectionSupport.title(p.getStateName()));
        if (s.getDivisionName() != null) a.put("division", s.getDivisionName());
        String fy = pa != null && pa.getOriginalFinancialYear() != null ? pa.getOriginalFinancialYear() : p.getCycle();
        if (fy != null && fy.length() == 9) a.put("apo_year", fy.substring(0, 5) + fy.substring(7));
        if (pa != null && pa.getApprovedPhysicalHa() != null) a.put("area_ha", pa.getApprovedPhysicalHa().doubleValue());
        if (s.getLatitude() != null && s.getLongitude() != null)
            a.set("apo_location", mapper.createObjectNode().put("lat", s.getLatitude()).put("lng", s.getLongitude()));
        return a;
    }

    private void notify(MonitoringPackage p, Map<Long, int[]> given, Map<Long, AppUser> byId) {
        String pkg = MonitoringMapper.packageLabel(p.getPackageNo()) + " - " + p.getStateName() + " (" + p.getCycle() + ")";
        Map<Long, int[]> perLead = new HashMap<>();
        Map<Long, AppUser> leads = new HashMap<>();
        given.forEach((id, g) -> {
            AppUser gw = byId.get(id);
            notifier.workAssigned(gw,
                    g[0] + " work(s) / " + g[1] + " activity form(s) of " + pkg + " assigned to you", "/inspections");
            AppUser tl = gw.getTeamLead();
            if (tl != null) {
                leads.put(tl.getId(), tl);
                int[] t = perLead.computeIfAbsent(tl.getId(), k -> new int[2]);
                t[0] += g[0];
                t[1] += g[1];
            }
        });
        perLead.forEach((id, t) -> notifications.notifyUser(leads.get(id), "Team assigned monitoring works",
                t[0] + " work(s) / " + t[1] + " activity form(s) of " + pkg + " assigned to your field enumerators - approve their forms",
                "/inspections"));
    }

    private final class Cache {
        private final Map<String, Activity> activities = new HashMap<>();
        private final Map<Long, FormTemplate> formsById = new HashMap<>();
        private final Map<Long, FormTemplate> formsByActivity = new HashMap<>();

        Activity activity(String code) {
            if (!activities.containsKey(code == null ? "" : code)) {
                Activity a = workSupport.findActivity(code);
                activities.put(code == null ? "" : code, a);
            }
            return activities.get(code == null ? "" : code);
        }

        FormTemplate form(Long id) {
            return formsById.computeIfAbsent(id, formService::get);
        }

        FormTemplate formOf(Activity a) {
            if (a == null) return null;
            return formsByActivity.computeIfAbsent(a.getId(), id -> forms.findByCurrentTrueAndPublishedTrueAndActivityIdOrderByNameAsc(id)
                    .stream().findFirst().orElseGet(() -> formService.generateForActivity(null, id)));
        }

        /** {@link SiteActivityService#formFor} memoised per (CAMPA activity, log-frame) pair. */
        Long formFor(PackageSiteActivity r) {
            String key = r.getCampaActivityId() + "|" + r.getLogframeId();
            Mapped m = mapped.get(key);
            if (m == null) {
                Long form = siteActivities.formFor(r);
                m = new Mapped(r.getLogframeId(), r.getLogframeCode(), r.getLogframeName(), form);
                mapped.put(key, m);
            } else if (m.logframeId() != null) {
                r.setLogframeId(m.logframeId());
                r.setLogframeCode(m.code());
                r.setLogframeName(m.name());
            }
            return m.form();
        }

        private final Map<String, Mapped> mapped = new HashMap<>();
    }

    private record Mapped(Long logframeId, String code, String name, Long form) {
    }

    private static int size(List<?> l) {
        return l == null ? 0 : l.size();
    }

    static String norm(String s) {
        return s == null ? "" : s.trim().toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", " ");
    }

    private static String cut(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n);
    }
}
