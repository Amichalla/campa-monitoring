package in.gov.campa.monitoring.serviceImpl;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.dto.BindRequest;
import in.gov.campa.monitoring.dto.CampaActivityDto;
import in.gov.campa.monitoring.dto.HeadingDto;
import in.gov.campa.monitoring.dto.SyncResultDto;
import in.gov.campa.monitoring.dto.WorkTypeDto;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.CampaActivity;
import in.gov.campa.monitoring.jpa.CampaHeading.Level;
import in.gov.campa.monitoring.jpa.CampaHeading;
import in.gov.campa.monitoring.jpa.CampaWorkType;
import in.gov.campa.monitoring.jpa.LogFrame;
import in.gov.campa.monitoring.repository.CampaActivityRepository;
import in.gov.campa.monitoring.repository.CampaHeadingRepository;
import in.gov.campa.monitoring.repository.CampaWorkTypeRepository;
import in.gov.campa.monitoring.repository.LogFrameRepository;
import in.gov.campa.monitoring.repository.PackageSiteActivityRepository;
import in.gov.campa.monitoring.service.ActivityTreeService;

/**
 * CAMPA activity tree from PARIVESH: heading (Section 6(a), Rule 5(2) ...) -> sub-activity (Compensatory Afforestation ...)
 * -> work type (Pre-plantation ...) -> activity (Fencing ...). National binds a log frame to each activity; that log frame's
 * published form is what field teams fill when the activity is monitored.
 */
@Service
public class ActivityTreeServiceImpl implements ActivityTreeService {
    private static final Logger log = LoggerFactory.getLogger(ActivityTreeServiceImpl.class);
    public static final int[] WORK_TYPES = { 1, 4, 2, 3, 5 };
    /** Work type used for activities that PARIVESH lists identically under every work type. */
    public static final int ALL_WORK_TYPES = 0;

    private final CampaHeadingRepository headings;
    private final CampaWorkTypeRepository workTypes;
    private final CampaActivityRepository activities;
    private final LogFrameRepository logframes;
    private final PariveshMasterClient parivesh;
    private final PackageSiteActivityRepository siteActivities;

    public ActivityTreeServiceImpl(CampaHeadingRepository headings, CampaWorkTypeRepository workTypes, CampaActivityRepository activities,
            LogFrameRepository logframes, PariveshMasterClient parivesh, PackageSiteActivityRepository siteActivities) {
        this.siteActivities = siteActivities;
        this.headings = headings;
        this.workTypes = workTypes;
        this.activities = activities;
        this.logframes = logframes;
        this.parivesh = parivesh;
    }

    // ------------------------------------------------------------------ queries

    @Transactional(readOnly = true)
    @Override
    public List<HeadingDto> headings() {
        List<CampaActivity> all = activities.findByActiveTrueOrderByHeadingIdAscSubActivityIdAscWorkTypeIdAscSortOrderAsc();
        return headings.findByLevelAndActiveTrueOrderBySortOrderAscIdAsc(Level.HEADING).stream()
                .map(h -> dto(h, all.stream().filter(a -> a.getHeadingId().equals(h.getId())).toList())).toList();
    }

    @Transactional(readOnly = true)
    @Override
    public List<HeadingDto> subActivities(Long headingId) {
        if (headingId == null) throw ApiException.badRequest("headingId is required");
        List<CampaActivity> all = activities.findByHeadingIdAndActiveTrueOrderBySubActivityIdAscWorkTypeIdAscSortOrderAsc(headingId);
        return headings.findByParentIdAndActiveTrueOrderBySortOrderAscIdAsc(headingId).stream()
                .filter(h -> h.getLevel() == Level.SUB_ACTIVITY)
                .map(h -> dto(h, all.stream().filter(a -> a.getSubActivityId().equals(h.getId())).toList())).toList();
    }

    @Transactional(readOnly = true)
    @Override
    public List<WorkTypeDto> workTypes(Long subActivityId) {
        List<CampaActivity> acts = subActivityId == null ? List.of()
                : activities.findBySubActivityIdAndActiveTrueOrderByWorkTypeIdAscSortOrderAsc(subActivityId);
        return workTypes.findAllByOrderByOrderSeqAsc().stream().map(w -> {
            List<CampaActivity> mine = acts.stream().filter(a -> a.getWorkTypeId().equals(w.getId())).toList();
            return new WorkTypeDto(w.getId(), w.getName(), w.getOrderSeq(), mine.size(), mine.stream().filter(a -> a.getLogframeId() != null).count());
        }).filter(w -> subActivityId == null || w.activityCount() > 0).toList();
    }

    @Transactional(readOnly = true)
    @Override
    public List<CampaActivityDto> activities(Long headingId, Long subActivityId, Integer workTypeId, Long logframeId, String q) {
        List<CampaActivity> list;
        if (logframeId != null) list = activities.findByLogframeIdOrderBySubActivityIdAscWorkTypeIdAscSortOrderAsc(logframeId);
        else if (subActivityId != null && workTypeId != null)
            list = activities.findBySubActivityIdAndWorkTypeIdAndActiveTrueOrderBySortOrderAscIdAsc(subActivityId, workTypeId);
        else if (subActivityId != null) list = activities.findBySubActivityIdAndActiveTrueOrderByWorkTypeIdAscSortOrderAsc(subActivityId);
        else if (headingId != null) list = activities.findByHeadingIdAndActiveTrueOrderBySubActivityIdAscWorkTypeIdAscSortOrderAsc(headingId);
        else list = activities.findByActiveTrueOrderByHeadingIdAscSubActivityIdAscWorkTypeIdAscSortOrderAsc();
        if (workTypeId != null) list = list.stream().filter(a -> a.getWorkTypeId().equals(workTypeId)).toList();
        if (q != null && !q.isBlank()) {
            String needle = q.trim().toLowerCase(Locale.ROOT);
            list = list.stream().filter(a -> a.getName().toLowerCase(Locale.ROOT).contains(needle)).toList();
        }
        return dtos(list);
    }

    @Transactional(readOnly = true)
    @Override
    public Optional<CampaActivityDto> activity(Long id) {
        return activities.findById(id).map(a -> dtos(List.of(a)).get(0));
    }

    @Transactional(readOnly = true)
    @Override
    public Map<Long, String> paths(Collection<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return dtos(activities.findByIdIn(ids)).stream().collect(Collectors.toMap(CampaActivityDto::id,
                c -> c.subActivityName() + " > " + c.workTypeName() + " > " + c.name()));
    }

    // ------------------------------------------------------------------ binding

    @Transactional
    @Override
    public List<CampaActivityDto> bind(AppUser actor, BindRequest r) {
        if (actor == null || !Role.NATIONAL.contains(actor.getRole()))
            throw ApiException.forbidden("Only National (CEO / National admin) can link log frames to activities");
        if (r.logframeId() != null && !logframes.existsById(r.logframeId())) throw ApiException.notFound("Log frame");
        List<CampaActivity> list = activities.findByIdIn(r.activityIds());
        if (list.size() != new HashSet<>(r.activityIds()).size()) throw ApiException.notFound("Activity");
        if (r.logframeId() != null) {
            List<String> taken = list.stream().filter(a -> a.getLogframeId() != null && !a.getLogframeId().equals(r.logframeId()))
                    .map(CampaActivity::getName).distinct().toList();
            if (!taken.isEmpty())
                throw ApiException.badRequest("A form is built only once per activity. Already linked to another log frame: "
                        + String.join(", ", taken.subList(0, Math.min(5, taken.size()))) + (taken.size() > 5 ? " …" : "")
                        + ". Unmap it first if you really want to replace that form.");
        }
        list.forEach(a -> a.setLogframeId(r.logframeId()));
        List<CampaActivityDto> out = dtos(list);
        propagate(list.stream().map(a -> norm(a.getName())).collect(Collectors.toSet()));
        return out;
    }

    @Transactional(readOnly = true)
    @Override
    public Map<Long, Long> effectiveLogframes() {
        List<CampaActivity> all = activities.findAll();
        Map<String, Long> byNameAndType = new HashMap<>();
        Map<String, Long> byName = new HashMap<>();
        all.stream().filter(a -> a.getLogframeId() != null).sorted(java.util.Comparator.comparing(CampaActivity::getId)).forEach(a -> {
            byNameAndType.putIfAbsent(norm(a.getName()) + "|" + a.getWorkTypeId(), a.getLogframeId());
            byName.putIfAbsent(norm(a.getName()), a.getLogframeId());
        });
        Map<Long, Long> out = new HashMap<>();
        for (CampaActivity a : all) {
            Long lf = a.getLogframeId();
            if (lf == null) lf = byNameAndType.get(norm(a.getName()) + "|" + a.getWorkTypeId());
            if (lf == null) lf = byName.get(norm(a.getName()));
            if (lf != null) out.put(a.getId(), lf);
        }
        return out;
    }

    /**
     * Package rows not yet completed follow the new mapping, for every activity sharing a (re)mapped name; open forms
     * pick up the log-frame form when opened.
     */
    private void propagate(Set<String> names) {
        if (names.isEmpty() || siteActivities == null) return;
        Map<Long, Long> eff = effectiveLogframes();
        Map<Long, List<Long>> byLogframe = new HashMap<>();
        List<Long> unmapped = new ArrayList<>();
        for (CampaActivity a : activities.findAll()) {
            if (!names.contains(norm(a.getName()))) continue;
            Long lf = eff.get(a.getId());
            if (lf == null) unmapped.add(a.getId());
            else byLogframe.computeIfAbsent(lf, k -> new ArrayList<>()).add(a.getId());
        }
        var done = in.gov.campa.monitoring.constant.SiteEnums.SiteStatus.COMPLETED;
        byLogframe.forEach((lfId, ids) -> logframes.findById(lfId)
                .ifPresent(l -> siteActivities.relinkLogframe(ids, l.getId(), l.getCode(), l.getName(), done)));
        if (!unmapped.isEmpty()) siteActivities.relinkLogframe(unmapped, null, null, null, done);
    }

    @Transactional
    @Override
    public int bindByName(Long logframeId, Set<String> names, Long subActivityId) {
        return bindByName(logframeId, names, subActivityId, Set.of());
    }

    @Transactional
    @Override
    public int bindByName(Long logframeId, Set<String> names, Long subActivityId, Set<Long> replaceable) {
        Set<String> wanted = names.stream().map(ActivityTreeServiceImpl::norm).collect(Collectors.toSet());
        int n = 0;
        Set<String> bound = new HashSet<>();
        for (CampaActivity a : activities.findByActiveTrueOrderByHeadingIdAscSubActivityIdAscWorkTypeIdAscSortOrderAsc()) {
            if (a.getLogframeId() != null && !replaceable.contains(a.getLogframeId())) continue;
            if (logframeId.equals(a.getLogframeId()) || !wanted.contains(norm(a.getName()))) continue;
            if (subActivityId != null && !subActivityId.equals(a.getSubActivityId())) continue;
            a.setLogframeId(logframeId);
            bound.add(norm(a.getName()));
            n++;
        }
        propagate(bound);
        return n;
    }

    // ------------------------------------------------------------------ resolution

    @Transactional(readOnly = true)
    @Override
    public Optional<CampaActivity> resolve(Long subActivityId, Integer workTypeId, String activityName) {
        if (subActivityId == null) return Optional.empty();
        return match(activities.findBySubActivityIdAndActiveTrueOrderByWorkTypeIdAscSortOrderAsc(subActivityId), workTypeId, activityName);
    }

    @Transactional(readOnly = true)
    @Override
    public List<CampaActivity> ofSubActivity(Long subActivityId) {
        return subActivityId == null ? List.of() : activities.findBySubActivityIdAndActiveTrueOrderByWorkTypeIdAscSortOrderAsc(subActivityId);
    }

    @Override
    public Optional<CampaActivity> match(List<CampaActivity> sub, Integer workTypeId, String activityName) {
        if (activityName == null || activityName.isBlank() || sub.isEmpty()) return Optional.empty();
        List<CampaActivity> same = workTypeId == null ? sub
                : sub.stream().filter(a -> a.getWorkTypeId().equals(workTypeId) || a.getWorkTypeId() == ALL_WORK_TYPES).toList();
        String key = norm(activityName);
        for (List<CampaActivity> pool : List.of(same, sub))
            for (CampaActivity a : pool) if (norm(a.getName()).equals(key)) return Optional.of(a);
        CampaActivity best = null;
        double bestScore = 0;
        for (CampaActivity a : sub) {
            double s = similarity(key, norm(a.getName())) + (same.contains(a) ? 0.1 : 0);
            if (s > bestScore) {
                bestScore = s;
                best = a;
            }
        }
        return bestScore >= 0.5 ? Optional.of(best) : Optional.empty();
    }

    public static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }

    public static double similarity(String a, String b) {
        Set<String> x = tokens(a);
        Set<String> y = tokens(b);
        if (x.isEmpty() || y.isEmpty()) return 0;
        Set<String> inter = new HashSet<>(x);
        inter.retainAll(y);
        Set<String> union = new HashSet<>(x);
        union.addAll(y);
        return (double) inter.size() / union.size();
    }

    private static Set<String> tokens(String s) {
        Set<String> stop = Set.of("of", "and", "the", "for", "as", "per", "to", "in", "a", "site");
        return Arrays.stream(s.split(" ")).filter(t -> t.length() > 1 && !stop.contains(t))
                .map(t -> t.length() > 4 && t.endsWith("s") ? t.substring(0, t.length() - 1) : t).collect(Collectors.toSet());
    }

    // ------------------------------------------------------------------ seed & sync

    @Transactional
    @Override
    public int seed(JsonNode tree) {
        for (JsonNode w : tree.path("workTypes")) {
            CampaWorkType t = workTypes.findById(w.path("id").asInt()).orElseGet(CampaWorkType::new);
            t.setId(w.path("id").asInt());
            t.setName(w.path("name").asText());
            t.setOrderSeq(w.path("order_seq").asInt());
            workTypes.save(t);
        }
        int order = 0;
        for (JsonNode h : tree.path("headings")) upsertHeading(fromJson(h), Level.HEADING, order++);
        order = 0;
        for (JsonNode h : tree.path("subActivities")) upsertHeading(fromJson(h), Level.SUB_ACTIVITY, order++);
        Map<Long, Long> parentOf = headings.findAll().stream().filter(h -> h.getLevel() == Level.SUB_ACTIVITY)
                .collect(Collectors.toMap(CampaHeading::getId, CampaHeading::getParentId));
        Map<String, Integer> sort = new HashMap<>();
        int n = 0;
        for (JsonNode a : tree.path("activities")) {
            PariveshMasterClient.Heading h = fromJson(a);
            int wt = a.path("work_type").asInt();
            Long main = parentOf.get(h.parentId());
            if (main == null) continue;
            n += upsertActivity(h, main, wt, sort.merge(h.parentId() + "/" + wt, 1, Integer::sum)) ? 1 : 0;
        }
        return n;
    }

    @Override
    public long activityCount() {
        return activities.count();
    }

    @Transactional
    @Override
    public SyncResultDto sync() {
        List<PariveshMasterClient.Heading> mains;
        try {
            mains = parivesh.subHeadings(0, 0).stream().filter(h -> h.category() != null && h.category() == 1).toList();
        } catch (IllegalStateException e) {
            return new SyncResultDto("ACTIVITIES", false, 0, 0, "PARIVESH activity API unavailable - existing data kept");
        }
        int order = 0;
        for (PariveshMasterClient.Heading h : mains) upsertHeading(h, Level.HEADING, order++);
        List<PariveshMasterClient.Heading> subs = new ArrayList<>();
        for (PariveshMasterClient.Heading m : mains) subs.addAll(safe(() -> parivesh.subHeadings(m.id(), 0)));
        order = 0;
        for (PariveshMasterClient.Heading s : subs) upsertHeading(s, Level.SUB_ACTIVITY, order++);
        Map<Long, Long> parentOf = subs.stream().collect(Collectors.toMap(PariveshMasterClient.Heading::id,
                PariveshMasterClient.Heading::parentId, (a, b) -> a));
        int created = 0;
        int seen = 0;
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            Map<String, Future<List<PariveshMasterClient.Heading>>> jobs = new java.util.LinkedHashMap<>();
            for (PariveshMasterClient.Heading s : subs)
                for (int wt : WORK_TYPES) jobs.put(s.id() + "/" + wt, pool.submit(() -> safe(() -> parivesh.subHeadings(s.id(), wt))));
            activities.findAll().forEach(a -> a.setActive(false));
            for (PariveshMasterClient.Heading s : subs) {
                Map<Integer, List<PariveshMasterClient.Heading>> byType = new java.util.LinkedHashMap<>();
                for (int wt : WORK_TYPES) byType.put(wt, jobs.get(s.id() + "/" + wt).get());
                // PARIVESH repeats the same list (Creation / Maintenance ...) for every work type of Rule 5(2)-style
                // sub-activities; such lists are stored once under work type 0 ("All work types").
                Set<List<Long>> distinct = byType.values().stream().map(l -> l.stream().map(PariveshMasterClient.Heading::id).toList())
                        .collect(Collectors.toSet());
                if (distinct.size() == 1 && !byType.get(1).isEmpty()) byType = Map.of(ALL_WORK_TYPES, byType.get(1));
                for (var e : byType.entrySet()) {
                    int i = 0;
                    for (PariveshMasterClient.Heading a : e.getValue()) {
                        seen++;
                        if (upsertActivity(a, parentOf.get(s.id()), e.getKey(), ++i)) created++;
                    }
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("Activity sync interrupted: " + e.getMessage(), e);
        } finally {
            pool.shutdown();
        }
        return new SyncResultDto("ACTIVITIES", true, created, seen - created,
                "Synced " + mains.size() + " headings, " + subs.size() + " sub-activities, " + seen + " activities from PARIVESH");
    }

    private static List<PariveshMasterClient.Heading> safe(java.util.function.Supplier<List<PariveshMasterClient.Heading>> s) {
        try {
            return s.get();
        } catch (IllegalStateException e) {
            log.warn("{}", e.getMessage());
            return List.of();
        }
    }

    private void upsertHeading(PariveshMasterClient.Heading h, Level level, int order) {
        CampaHeading e = headings.findById(h.id()).orElseGet(CampaHeading::new);
        e.setId(h.id());
        e.setParentId(h.parentId() == 0 ? null : h.parentId());
        e.setLevel(level);
        e.setCategory(h.category());
        e.setName(h.name());
        e.setKmlFlag(h.kml());
        e.setSpeciesFlag(h.species());
        e.setAreaFlag(h.area());
        e.setCaSiteFlag(h.caSite());
        e.setDescriptionSiteFlag(h.descriptionSite());
        e.setSortOrder(order);
        e.setActive(true);
        e.setSyncedAt(Instant.now());
        headings.save(e);
    }

    private boolean upsertActivity(PariveshMasterClient.Heading h, Long headingId, int workType, int order) {
        if (headingId == null || h.name().isBlank()) return false;
        Optional<CampaActivity> found = activities.findBySubActivityIdAndWorkTypeIdAndActivityId(h.parentId(), workType, h.id());
        CampaActivity a = found.orElseGet(CampaActivity::new);
        a.setActivityId(h.id());
        a.setHeadingId(headingId);
        a.setSubActivityId(h.parentId());
        a.setWorkTypeId(workType);
        a.setName(h.name());
        a.setCategory(h.category());
        a.setUnitParentId(h.unitParentId());
        a.setUnitName(h.unitName());
        a.setSortOrder(order);
        a.setActive(true);
        a.setSyncedAt(Instant.now());
        activities.save(a);
        return found.isEmpty();
    }

    private static PariveshMasterClient.Heading fromJson(JsonNode n) {
        return new PariveshMasterClient.Heading(n.path("id").asLong(), n.path("parent_id").asLong(),
                n.path("category").isNumber() ? n.path("category").asInt() : null, n.path("heading").asText("").trim(),
                n.path("unit_parent_id").isNumber() ? n.path("unit_parent_id").asLong() : null,
                n.path("unit_name").isNull() ? null : n.path("unit_name").asText(null), n.path("kml_flag").asBoolean(false),
                n.path("species_flag").asBoolean(false), n.path("area_flag").asBoolean(false), n.path("ca_site_flag").asBoolean(false),
                n.path("description_site_flag").asBoolean(false));
    }

    // ------------------------------------------------------------------ mapping

    private HeadingDto dto(CampaHeading h, List<CampaActivity> acts) {
        return new HeadingDto(h.getId(), h.getParentId(), h.getLevel().name(), h.getCategory(), h.getName(), h.isKmlFlag(),
                h.isSpeciesFlag(), h.isAreaFlag(), h.isCaSiteFlag(), acts.size(), acts.stream().filter(a -> a.getLogframeId() != null).count());
    }

    @Override
    public List<CampaActivityDto> dtos(Collection<CampaActivity> list) {
        if (list.isEmpty()) return List.of();
        Map<Long, String> names = headings.findAll().stream().collect(Collectors.toMap(CampaHeading::getId, CampaHeading::getName));
        Map<Integer, String> wt = workTypes.findAll().stream().collect(Collectors.toMap(CampaWorkType::getId, CampaWorkType::getName));
        Set<Long> lfIds = list.stream().map(CampaActivity::getLogframeId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, LogFrame> lfs = lfIds.isEmpty() ? Map.of()
                : logframes.findAllById(lfIds).stream().collect(Collectors.toMap(LogFrame::getId, Function.identity()));
        return list.stream().map(a -> {
            LogFrame l = a.getLogframeId() == null ? null : lfs.get(a.getLogframeId());
            return new CampaActivityDto(a.getId(), a.getActivityId(), a.getHeadingId(), names.get(a.getHeadingId()), a.getSubActivityId(),
                    names.get(a.getSubActivityId()), a.getWorkTypeId(), wt.get(a.getWorkTypeId()), a.getName(), a.getCategory(),
                    a.getUnitName(), l == null ? null : l.getId(), l == null ? null : l.getCode(), l == null ? null : l.getName(),
                    l == null ? null : l.getFormTemplateId(), l != null && l.getFormTemplateId() != null);
        }).toList();
    }
}
