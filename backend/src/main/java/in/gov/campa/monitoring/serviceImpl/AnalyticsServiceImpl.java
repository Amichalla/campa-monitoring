package in.gov.campa.monitoring.serviceImpl;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.dto.AnalyticsDtos.Compare;
import in.gov.campa.monitoring.dto.AnalyticsDtos.Query;
import in.gov.campa.monitoring.dto.AnalyticsDtos.Result;
import in.gov.campa.monitoring.dto.AnalyticsDtos.Row;
import in.gov.campa.monitoring.dto.AnalyticsDtos.Series;
import in.gov.campa.monitoring.dto.AnalyticsDtos.Summary;
import in.gov.campa.monitoring.dto.AnalyticsDtos.TrackedWork;
import in.gov.campa.monitoring.dto.AnalyticsDtos.TrackerResult;
import in.gov.campa.monitoring.dto.AnalyticsDtos.TrackerSummary;
import in.gov.campa.monitoring.dto.AnalyticsDtos.YearPart;
import in.gov.campa.monitoring.dto.DivisionDto;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.CampaActivity;
import in.gov.campa.monitoring.jpa.CampaWork;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.jpa.MasterCircle;
import in.gov.campa.monitoring.jpa.MasterDivision;
import in.gov.campa.monitoring.repository.CampaActivityRepository;
import in.gov.campa.monitoring.repository.CampaWorkRepository;
import in.gov.campa.monitoring.repository.LogFrameRepository;
import in.gov.campa.monitoring.repository.MasterCircleRepository;
import in.gov.campa.monitoring.repository.MasterDivisionRepository;
import in.gov.campa.monitoring.service.ActivityTreeService;
import in.gov.campa.monitoring.service.AnalyticsService;
import in.gov.campa.monitoring.service.LocationService;

/**
 * Activity-wise analytics over APO works (PARIVESH progress data) and TPM&E inspections, plus the multi-year
 * work-completion tracker. A work is 100% complete only when every activity of the work - across all the
 * financial years in which it appears - has its approved physical target carried out.
 */
@Service
public class AnalyticsServiceImpl implements AnalyticsService {
    public static final List<String> DIMENSIONS = List.of("activity", "logframe", "state", "circle", "division", "finYear",
            "heading", "subActivity", "workType");
    /** Max series a "split by" breakdown returns (largest by works; the rest are folded into "Others"). */
    public static final int MAX_SPLIT = 10;
    private static final Set<Inspection.Status> DONE = Set.of(Inspection.Status.SUBMITTED, Inspection.Status.VERIFIED,
            Inspection.Status.APPROVED);

    private final CampaWorkRepository works;
    private final ObjectMapper mapper;
    private final EntityManager em;
    private final LocationService locations;
    private final ActivityTreeService tree;
    private final CampaActivityRepository campaActivities;
    private final LogFrameRepository logframes;
    private final MasterDivisionRepository divisions;
    private final MasterCircleRepository circles;
    /**
     * Light copies of the works of a location scope (without the activity JSON) plus their parsed activity rows.
     * Only the few most recently used scopes are kept, so heap use stays bounded however many users query.
     */
    private final Map<String, Snapshot> scopeCache = java.util.Collections.synchronizedMap(new LinkedHashMap<>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Snapshot> eldest) {
            return size() > MAX_SCOPES;
        }
    });
    private static final int MAX_SCOPES = 3;
    private static final long CACHE_MS = 10 * 60_000L;
    /** Works are read in id order in pages of this size, so a whole-India scope never holds one huge result set. */
    private static final int PAGE = 5000;
    private final in.gov.campa.monitoring.serviceImpl.WorkQueryCache workCache;

    public AnalyticsServiceImpl(CampaWorkRepository works, ObjectMapper mapper, EntityManager em, LocationService locations,
            ActivityTreeService tree, CampaActivityRepository campaActivities, LogFrameRepository logframes,
            MasterDivisionRepository divisions, MasterCircleRepository circles, in.gov.campa.monitoring.serviceImpl.WorkQueryCache workCache) {
        this.workCache = workCache;
        this.works = works;
        this.mapper = mapper;
        this.em = em;
        this.locations = locations;
        this.tree = tree;
        this.campaActivities = campaActivities;
        this.logframes = logframes;
        this.divisions = divisions;
        this.circles = circles;
    }

    private record Snapshot(long version, long at, List<CampaWork> works, Map<Long, List<Item>> items) {}

    private record Insp(Long workId, String activityName, Double score, boolean done) {}

    // ------------------------------------------------------------------ activity analytics

    @Transactional(readOnly = true)
    @Override
    public Result activities(AppUser me, Query q, String groupBy) {
        return activities(me, q, groupBy, null);
    }

    @Transactional(readOnly = true)
    @Override
    public Result activities(AppUser me, Query q, String groupBy, String splitBy) {
        return workCache.get("analytics|" + userScope(me) + "|" + q + "|" + groupBy + "|" + splitBy + "|" + inspectionSignature(),
                () -> computeActivities(me, q, groupBy, splitBy));
    }

    private Result computeActivities(AppUser me, Query q, String groupBy, String splitBy) {
        String dim = DIMENSIONS.contains(groupBy) ? groupBy : "activity";
        List<CampaWork> scoped = load(me, q);
        Map<String, List<String>> facets = facets(scoped, q);
        List<CampaWork> ws = scoped.stream().filter(w -> matches(w, q)).toList();
        Set<String> only = q.activities() == null ? Set.of()
                : q.activities().stream().filter(Objects::nonNull).map(String::trim).filter(s -> !s.isEmpty())
                        .collect(Collectors.toCollection(java.util.LinkedHashSet::new));
        List<Item> items = ws.stream().flatMap(w -> items(w).stream())
                .filter(i -> only.isEmpty() || only.contains(i.name())).toList();
        Map<Long, List<Insp>> insp = inspections(me);
        Keys keys = new Keys();

        List<Row> rows = group(items, dim, insp, keys);
        Summary summary = summary(items, insp);
        Compare compare = null;
        if (!only.isEmpty()) {
            String cDim = "activity".equals(dim) ? "finYear" : dim;
            List<String> cats = group(items, cDim, insp, keys).stream().map(Row::label).toList();
            List<Series> series = new ArrayList<>();
            for (String a : only) {
                List<Item> mine = items.stream().filter(i -> i.name().equals(a)).toList();
                Map<String, Row> byLabel = group(mine, cDim, insp, keys).stream()
                        .collect(Collectors.toMap(Row::label, Function.identity(), (x, y) -> x));
                series.add(new Series(a, cats.stream().map(c -> byLabel.getOrDefault(c, empty(c))).toList()));
            }
            compare = new Compare(cDim, cats, series);
        }
        Compare split = null;
        if (splitBy != null && DIMENSIONS.contains(splitBy) && !splitBy.equals(dim)) {
            Map<String, List<Item>> bySplit = new LinkedHashMap<>();
            for (Item i : items) bySplit.computeIfAbsent(keys.key(i, splitBy), k -> new ArrayList<>()).add(i);
            List<Map.Entry<String, List<Item>>> parts = new ArrayList<>(bySplit.entrySet());
            if ("finYear".equals(splitBy)) parts.sort(Map.Entry.comparingByKey());
            else parts.sort(Comparator.comparingInt((Map.Entry<String, List<Item>> e) -> -e.getValue().size()));
            List<String> cats = rows.stream().map(Row::label).toList();
            List<Series> series = new ArrayList<>();
            List<Item> others = new ArrayList<>();
            for (int n = 0; n < parts.size(); n++) {
                if (n >= MAX_SPLIT && !"finYear".equals(splitBy)) {
                    others.addAll(parts.get(n).getValue());
                    continue;
                }
                series.add(seriesOf(parts.get(n).getKey(), parts.get(n).getValue(), dim, cats, insp, keys));
            }
            if (!others.isEmpty()) series.add(seriesOf("Others", others, dim, cats, insp, keys));
            split = new Compare(splitBy, cats, series);
        }
        return new Result(dim, summary, rows, compare, facets, split);
    }

    private Series seriesOf(String name, List<Item> list, String dim, List<String> cats, Map<Long, List<Insp>> insp, Keys keys) {
        Map<String, Row> byLabel = group(list, dim, insp, keys).stream()
                .collect(Collectors.toMap(Row::label, Function.identity(), (x, y) -> x));
        return new Series(name, cats.stream().map(c -> byLabel.getOrDefault(c, empty(c))).toList());
    }

    private List<Row> group(List<Item> items, String dim, Map<Long, List<Insp>> insp, Keys keys) {
        Map<String, List<Item>> g = new LinkedHashMap<>();
        for (Item i : items) g.computeIfAbsent(keys.key(i, dim), k -> new ArrayList<>()).add(i);
        List<Row> rows = new ArrayList<>();
        g.forEach((k, list) -> rows.add(row(k, list, dim, insp)));
        Comparator<Row> order = "finYear".equals(dim) ? Comparator.comparing(Row::label)
                : Comparator.comparingDouble(Row::fundApproved).reversed().thenComparing(Row::label);
        rows.sort(order);
        return rows;
    }

    private Row row(String label, List<Item> list, String dim, Map<Long, List<Insp>> insp) {
        Set<Long> ids = new HashSet<>();
        long done = 0;
        double ap = 0, co = 0, fa = 0, fu = 0;
        for (Item i : list) {
            ids.add(i.work().getWorkId());
            if (i.complete()) done++;
            ap += i.approved();
            co += Math.min(i.carried(), i.approved() > 0 ? i.approved() : i.carried());
            fa += i.fundApproved();
            fu += i.fundUtilised();
        }
        Set<String> names = "activity".equals(dim) ? Set.of(label) : null;
        long n = 0;
        double s = 0;
        long sn = 0;
        for (Long id : ids) {
            for (Insp x : insp.getOrDefault(id, List.of())) {
                if (names != null && x.activityName() != null && !names.contains(x.activityName())) continue;
                n++;
                if (x.done() && x.score() != null) {
                    s += x.score();
                    sn++;
                }
            }
        }
        return new Row(label, label, ids.size(), list.size(), done, round(ap), round(co), pct(co, ap), round(fa),
                round(fu), pct(fu, fa), pct(done, list.size()), n, sn == 0 ? null : round(s / sn));
    }

    private static Row empty(String label) {
        return new Row(label, label, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, null);
    }

    private Summary summary(List<Item> items, Map<Long, List<Insp>> insp) {
        Map<Long, List<Item>> byWork = items.stream().collect(Collectors.groupingBy(i -> i.work().getWorkId()));
        long completedWorks = byWork.values().stream().filter(l -> l.stream().allMatch(Item::complete)).count();
        Row all = row("all", items, "all", insp);
        return new Summary(all.works(), all.activities(), all.completedActivities(), completedWorks, all.fundApproved(),
                all.fundUtilised(), all.financialPct(), all.physicalPct(), all.completionPct(), all.inspections(),
                all.avgScore());
    }

    /**
     * Resolves the bucket of an activity row for a dimension. Circle comes from the PARIVESH division master; log frame
     * from the CAMPA activity the APO activity matches (heading -> sub-activity -> work type -> activity) and the log
     * frame bound to it. Lookups are built lazily, once per request.
     */
    public final class Keys {
        private Map<Long, String> circleOfDiv;
        private Map<Long, List<CampaActivity>> bySub;
        private Map<Long, String> logframeNames;
        private final Map<String, String> logframeMemo = new HashMap<>();

        public String key(Item i, String dim) {
            CampaWork w = i.work();
            String v = switch (dim) {
                case "state" -> w.getStateName();
                case "circle" -> circle(w);
                case "division" -> w.getDivisionName();
                case "finYear" -> w.getFinYear();
                case "heading" -> w.getMainName();
                case "subActivity" -> w.getMajorheadName();
                case "workType" -> w.getWorkTypeName();
                case "activity" -> i.name();
                case "logframe" -> logframe(i);
                default -> "All";
            };
            return v == null || v.isBlank() ? "Not specified" : v.trim();
        }

        private String circle(CampaWork w) {
            if (circleOfDiv == null) {
                Map<Long, String> names = new HashMap<>();
                for (MasterCircle c : circles.findAll()) if (c.getCircleId() != null) names.put(c.getCircleId(), c.getName());
                circleOfDiv = new HashMap<>();
                for (MasterDivision d : divisions.findAll())
                    if (d.getDivId() != null && d.getCircleId() != null) circleOfDiv.put(d.getDivId(), names.get(d.getCircleId()));
            }
            String c = w.getDivId() == null ? null : circleOfDiv.get(w.getDivId());
            return c == null ? "Circle not mapped" : c;
        }

        private String logframe(Item i) {
            CampaWork w = i.work();
            String memo = w.getMajorheadId() + "|" + w.getWorkType() + "|" + i.name();
            return logframeMemo.computeIfAbsent(memo, k -> {
                if (bySub == null) {
                    bySub = campaActivities.findAll().stream().filter(CampaActivity::isActive)
                            .filter(a -> a.getSubActivityId() != null)
                            .collect(Collectors.groupingBy(CampaActivity::getSubActivityId));
                    logframeNames = new HashMap<>();
                    logframes.findAll().forEach(l -> logframeNames.put(l.getId(), l.getName()));
                }
                List<CampaActivity> sub = w.getMajorheadId() == null ? List.of()
                        : bySub.getOrDefault(w.getMajorheadId().longValue(), List.of());
                return tree.match(sub, w.getWorkType(), i.name()).map(CampaActivity::getLogframeId)
                        .map(logframeNames::get).orElse("No log frame");
            });
        }
    }

    /** Options that cascade: each list only holds values present in works matching every other selected filter. */
    private Map<String, List<String>> facets(List<CampaWork> ws, Query q) {
        Map<String, List<String>> f = new LinkedHashMap<>();
        f.put("finYears", distinct(narrow(ws, q, "finYear"), CampaWork::getFinYear));
        f.put("headings", distinct(narrow(ws, q, "heading"), CampaWork::getMainName));
        f.put("subActivities", distinct(narrow(ws, q, "subActivity"), CampaWork::getMajorheadName));
        f.put("workTypes", distinct(narrow(ws, q, "workType"), CampaWork::getWorkTypeName));
        f.put("activities", narrow(ws, q, null).stream().flatMap(w -> items(w).stream()).map(Item::name)
                .collect(Collectors.toCollection(TreeSet::new)).stream().toList());
        return f;
    }

    private static List<CampaWork> narrow(List<CampaWork> ws, Query q, String skip) {
        return ws.stream().filter(w -> ("finYear".equals(skip) || !notBlank(q.finYear()) || q.finYear().equals(w.getFinYear()))
                && ("heading".equals(skip) || !notBlank(q.heading()) || q.heading().equals(w.getMainName()))
                && ("subActivity".equals(skip) || !notBlank(q.subActivity()) || q.subActivity().equals(w.getMajorheadName()))
                && ("workType".equals(skip) || !notBlank(q.workType()) || q.workType().equals(w.getWorkTypeName())))
                .toList();
    }

    private static List<String> distinct(Collection<CampaWork> ws, Function<CampaWork, String> f) {
        return ws.stream().map(f).filter(s -> s != null && !s.isBlank()).collect(Collectors.toCollection(TreeSet::new))
                .stream().toList();
    }

    // ------------------------------------------------------------------ multi-year tracker

    @Transactional(readOnly = true)
    @Override
    public TrackerResult tracker(AppUser me, Query q, String status, String search, int page, int size) {
        int sz = Math.max(5, Math.min(200, size));
        return workCache.get("tracker|" + userScope(me) + "|" + q + "|" + status + "|" + search + "|" + page + "|" + sz + "|"
                + inspectionSignature(), () -> computeTracker(me, q, status, search, page, sz));
    }

    private TrackerResult computeTracker(AppUser me, Query q, String status, String search, int page, int size) {
        List<CampaWork> scoped = load(me, q);
        List<List<CampaWork>> groups = link(scoped);
        String needle = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
        List<TrackedWork> all = new ArrayList<>();
        for (List<CampaWork> g : groups) {
            // A multi-year work is included when any of its years/parts matches the filters.
            if (g.stream().noneMatch(w -> matches(w, q))) continue;
            TrackedWork t = track(g);
            if (!needle.isEmpty() && t.workCodes().stream().noneMatch(c -> c.toLowerCase(Locale.ROOT).contains(needle))
                    && !String.valueOf(t.divisionName()).toLowerCase(Locale.ROOT).contains(needle)) continue;
            all.add(t);
        }
        long complete = all.stream().filter(t -> "COMPLETE".equals(t.status())).count();
        long notStarted = all.stream().filter(t -> "NOT_STARTED".equals(t.status())).count();
        long multi = all.stream().filter(t -> t.years().size() > 1).count();
        double avg = all.stream().mapToDouble(TrackedWork::completionPct).average().orElse(0);
        TrackerSummary summary = new TrackerSummary(all.size(), complete, all.size() - complete - notStarted, notStarted,
                multi, round(avg));

        Map<String, long[]> years = new java.util.TreeMap<>();
        for (TrackedWork t : all)
            for (YearPart p : t.parts()) {
                long[] a = years.computeIfAbsent(p.finYear() == null ? "Not specified" : p.finYear(), k -> new long[3]);
                a[0]++;
                a[1] += p.activities();
                a[2] += p.completed();
            }
        List<Row> byYear = years.entrySet().stream().map(e -> new Row(e.getKey(), e.getKey(), e.getValue()[0],
                e.getValue()[1], e.getValue()[2], 0, 0, 0, 0, 0, 0, pct(e.getValue()[2], e.getValue()[1]), 0, null))
                .toList();

        List<TrackedWork> filtered = status == null || status.isBlank() ? all
                : all.stream().filter(t -> t.status().equalsIgnoreCase(status)).toList();
        Map<String, Integer> rank = Map.of("IN_PROGRESS", 0, "NOT_STARTED", 1, "COMPLETE", 2);
        filtered = filtered.stream().sorted(Comparator.comparing((TrackedWork t) -> rank.getOrDefault(t.status(), 3))
                .thenComparing(t -> -t.years().size()).thenComparing(TrackedWork::workCode)).toList();
        int from = Math.min(page * size, filtered.size());
        int to = Math.min(from + size, filtered.size());
        return new TrackerResult(summary, List.copyOf(filtered.subList(from, to)), filtered.size(), page, size, byYear);
    }

    private TrackedWork track(List<CampaWork> g) {
        List<CampaWork> parts = g.stream().sorted(Comparator.comparing((CampaWork w) -> String.valueOf(w.getFinYear()))
                .thenComparing(CampaWork::getWorkId)).toList();
        int total = 0, done = 0;
        double ap = 0, co = 0, fa = 0, fu = 0;
        List<YearPart> yp = new ArrayList<>();
        List<String> pending = new ArrayList<>();
        for (CampaWork w : parts) {
            List<Item> its = items(w);
            int d = (int) its.stream().filter(Item::complete).count();
            yp.add(new YearPart(w.getFinYear(), w.getWorkId(), w.getWorkCode(), w.getWorkTypeName(), its.size(), d));
            total += its.size();
            done += d;
            for (Item i : its) {
                ap += i.approved();
                co += Math.min(i.carried(), i.approved() > 0 ? i.approved() : i.carried());
                fa += i.fundApproved();
                fu += i.fundUtilised();
                if (!i.complete() && pending.size() < 8)
                    pending.add(i.name() + (w.getFinYear() == null ? "" : " (" + w.getFinYear() + ")"));
            }
        }
        String status = total > 0 && done == total ? "COMPLETE" : done == 0 && co <= 0 ? "NOT_STARTED" : "IN_PROGRESS";
        CampaWork first = parts.get(0);
        List<String> codes = parts.stream().map(CampaWork::getWorkCode).filter(Objects::nonNull).distinct().toList();
        List<String> years = parts.stream().map(CampaWork::getFinYear).filter(Objects::nonNull).distinct().toList();
        return new TrackedWork(String.valueOf(first.getWorkId()), codes.isEmpty() ? String.valueOf(first.getWorkId()) : codes.get(0),
                codes, first.getStateName(), first.getDivisionName(), first.getMainName(), first.getMajorheadName(), years,
                total, done, pct(done, total), pct(co, ap), round(fa), round(fu), status, yp, pending);
    }

    @Override
    public List<List<CampaWork>> link(List<CampaWork> ws) {
        Map<Long, Long> parent = new HashMap<>();
        for (CampaWork w : ws) parent.put(w.getWorkId(), w.getWorkId());
        Map<String, List<CampaWork>> byKey = new HashMap<>();
        for (CampaWork w : ws) {
            if (w.getWorkCode() != null && !w.getWorkCode().isBlank())
                byKey.computeIfAbsent("code:" + w.getWorkCode().trim().toUpperCase(Locale.ROOT), k -> new ArrayList<>()).add(w);
            Set<String> kmls = new HashSet<>();
            for (Item i : items(w)) kmls.addAll(i.kmls());
            for (String k : kmls)
                byKey.computeIfAbsent("kml:" + w.getDivId() + ":" + w.getMajorheadName() + ":" + k, x -> new ArrayList<>()).add(w);
        }
        for (Map.Entry<String, List<CampaWork>> e : byKey.entrySet()) {
            List<CampaWork> l = e.getValue();
            if (l.size() < 2) continue;
            boolean kml = e.getKey().startsWith("kml:");
            if (kml && l.stream().map(CampaWork::getFinYear).distinct().count() < 2) continue;
            for (int i = 1; i < l.size(); i++) union(parent, l.get(0).getWorkId(), l.get(i).getWorkId());
        }
        Map<Long, List<CampaWork>> groups = new LinkedHashMap<>();
        for (CampaWork w : ws) groups.computeIfAbsent(find(parent, w.getWorkId()), k -> new ArrayList<>()).add(w);
        return new ArrayList<>(groups.values());
    }

    private static Long find(Map<Long, Long> p, Long x) {
        Long r = x;
        while (!p.get(r).equals(r)) r = p.get(r);
        while (!p.get(x).equals(r)) {
            Long n = p.get(x);
            p.put(x, r);
            x = n;
        }
        return r;
    }

    private static void union(Map<Long, Long> p, Long a, Long b) {
        Long ra = find(p, a), rb = find(p, b);
        if (!ra.equals(rb)) p.put(rb, ra);
    }

    // ------------------------------------------------------------------ data access

    @Override
    public List<CampaWork> load(AppUser me, Query q) {
        return snapshot(me, q).works();
    }

    private Snapshot snapshot(AppUser me, Query q) {
        Role r = me.getRole();
        if (!(r.isTpme() || r == Role.NATIONAL_ADMIN || r == Role.CEO || r == Role.STATE_REVIEWER || r == Role.DFO))
            throw ApiException.forbidden("Not allowed");
        String scope = userScope(me) + "|" + q.stateId() + "|" + q.circleId() + "|" + q.divId();
        long version = workCache.version();
        long now = System.currentTimeMillis();
        Snapshot c = scopeCache.get(scope);
        if (c != null && c.version() == version && now - c.at() < CACHE_MS) return c;

        List<Long> divIds = q.circleId() == null || q.stateId() == null ? null
                : locations.divisions(q.stateId(), q.circleId()).stream().map(DivisionDto::divId).toList();
        StringBuilder where = new StringBuilder();
        Map<String, Object> params = new HashMap<>();
        if (q.stateId() != null) { where.append(" and w.stateId = :st"); params.put("st", q.stateId()); }
        if (q.divId() != null) { where.append(" and w.divId = :dv"); params.put("dv", q.divId()); }
        if (divIds != null) {
            if (divIds.isEmpty()) where.append(" and 1 = 0");
            else { where.append(" and w.divId in :cd"); params.put("cd", divIds); }
        }
        if (r == Role.STATE_REVIEWER && notBlank(me.getStateName())) {
            where.append(" and lower(w.stateName) = :myst");
            params.put("myst", me.getStateName().trim().toLowerCase(Locale.ROOT));
        }
        if (r == Role.DFO && notBlank(me.getDivisionName())) {
            where.append(" and lower(w.divisionName) = :mydv");
            params.put("mydv", me.getDivisionName().trim().toLowerCase(Locale.ROOT));
        }
        String jpql = "select w.workId, w.workCode, w.stateId, w.stateName, w.divId, w.divisionName, w.finYear, w.mainName,"
                + " w.majorheadName, w.majorheadId, w.workType, w.workTypeName, w.approvedPhysical, w.carriedOut,"
                + " w.fundNational, w.utilisedFund, w.syncedAt, w.activitiesJson from CampaWork w where w.workId > :last"
                + where + " order by w.workId";

        // repeated names (state, division, heading, activity ...) share one String instance
        Map<String, String> strings = new HashMap<>();
        Function<String, String> pool = v -> v == null ? null : strings.computeIfAbsent(v, Function.identity());
        List<CampaWork> list = new ArrayList<>();
        Map<Long, List<Item>> items = new HashMap<>();
        long last = Long.MIN_VALUE;
        while (true) {
            var query = em.createQuery(jpql, Object[].class).setParameter("last", last).setMaxResults(PAGE);
            params.forEach(query::setParameter);
            List<Object[]> rows = query.getResultList();
            for (Object[] x : rows) {
                CampaWork w = new CampaWork();
                w.setWorkId((Long) x[0]);
                w.setWorkCode((String) x[1]);
                w.setStateId((Integer) x[2]);
                w.setStateName(pool.apply((String) x[3]));
                w.setDivId((Long) x[4]);
                w.setDivisionName(pool.apply((String) x[5]));
                w.setFinYear(pool.apply((String) x[6]));
                w.setMainName(pool.apply((String) x[7]));
                w.setMajorheadName(pool.apply((String) x[8]));
                w.setMajorheadId((Integer) x[9]);
                w.setWorkType((Integer) x[10]);
                w.setWorkTypeName(pool.apply((String) x[11]));
                w.setApprovedPhysical((Double) x[12]);
                w.setCarriedOut((Double) x[13]);
                w.setFundNational((Double) x[14]);
                w.setUtilisedFund((Double) x[15]);
                w.setSyncedAt((java.time.Instant) x[16]);
                w.setActivitiesJson(null);
                list.add(w);
                items.put(w.getWorkId(), parseItems(w, (String) x[17], pool));
                last = w.getWorkId();
            }
            if (rows.size() < PAGE) break;
        }
        Snapshot snap = new Snapshot(version, now, java.util.Collections.unmodifiableList(list), items);
        if (workCache.version() == version) scopeCache.put(scope, snap);
        return snap;
    }

    /** Role-dependent part of every cache key: State/UT and DFO users only ever see their own works. */
    private static String userScope(AppUser me) {
        Role r = me.getRole();
        return r + "|" + (r == Role.STATE_REVIEWER ? me.getStateName() : "") + "|" + (r == Role.DFO ? me.getDivisionName() : "");
    }

    /** Changes whenever an inspection is created, submitted or approved (results include inspection counts). */
    private String inspectionSignature() {
        Object[] r = em.createQuery("select count(i), max(i.id), count(i.approvedAt), max(i.approvedAt), max(i.submittedAt)"
                + " from Inspection i", Object[].class).getSingleResult();
        return r[0] + ":" + r[1] + ":" + r[2] + ":" + r[3] + ":" + r[4];
    }

    private static boolean matches(CampaWork w, Query q) {
        return (!notBlank(q.finYear()) || q.finYear().equals(w.getFinYear()))
                && (!notBlank(q.heading()) || q.heading().equals(w.getMainName()))
                && (!notBlank(q.subActivity()) || q.subActivity().equals(w.getMajorheadName()))
                && (!notBlank(q.workType()) || q.workType().equals(w.getWorkTypeName()));
    }

    /** Reporting roles (National, CEO, State/UT, DFO) only count inspections the team lead/facilitator approved. */
    private Map<Long, List<Insp>> inspections(AppUser me) {
        boolean reporting = !me.getRole().isTpme();
        List<Object[]> rows = em.createQuery("select i.work.workId, i.workActivityName, i.score, i.status from Inspection i"
                + " where i.work is not null", Object[].class).getResultList();
        Map<Long, List<Insp>> m = new HashMap<>();
        for (Object[] r : rows) {
            Inspection.Status st = (Inspection.Status) r[3];
            if (reporting && st != Inspection.Status.APPROVED) continue;
            m.computeIfAbsent((Long) r[0], k -> new ArrayList<>())
                    .add(new Insp((Long) r[0], (String) r[1], (Double) r[2], DONE.contains(st)));
        }
        return m;
    }

    @Override
    public List<Item> items(CampaWork w) {
        long version = workCache.version();
        synchronized (scopeCache) {
            for (Snapshot snap : scopeCache.values()) {
                if (snap.version() != version) continue;
                List<Item> hit = snap.items().get(w.getWorkId());
                if (hit != null) return hit;
            }
        }
        return parseItems(w, w.getActivitiesJson(), Function.identity());
    }

    private List<Item> parseItems(CampaWork w, String json, Function<String, String> pool) {
        List<Item> out = new ArrayList<>();
        try {
            JsonNode arr = mapper.readTree(json == null ? "[]" : json);
            if (arr.isTextual()) arr = mapper.readTree(arr.asText());
            for (JsonNode a : arr) {
                double ap = num(a, "approvedPhysical"), co = num(a, "carriedOut"), fa = num(a, "fundNational"),
                        fu = num(a, "utilisedFund");
                List<String> kml = new ArrayList<>();
                for (JsonNode k : a.path("kml")) {
                    String n = normKml(k.path("name").asText(""));
                    if (n != null) kml.add(n);
                }
                String name = a.path("name").asText("").trim();
                out.add(new Item(w, pool.apply(name.isEmpty() ? "Unnamed activity" : name), pool.apply(a.path("description").asText("")),
                        ap, co, fa, fu, complete(ap, co, fa, fu), kml.isEmpty() ? List.of() : List.copyOf(kml)));
            }
        } catch (Exception e) {
            out.clear();
        }
        if (out.isEmpty()) {
            double ap = nz(w.getApprovedPhysical()), co = nz(w.getCarriedOut()), fa = nz(w.getFundNational()),
                    fu = nz(w.getUtilisedFund());
            String name = notBlank(w.getMajorheadName()) ? w.getMajorheadName() : "Work";
            out.add(new Item(w, name, w.getWorkTypeName(), ap, co, fa, fu, complete(ap, co, fa, fu), List.of()));
        }
        return List.copyOf(out);
    }

    /** Physical target achieved; activities without a physical target are complete once their fund is utilised. */
    public static boolean complete(double approved, double carried, double fundApproved, double fundUtilised) {
        if (approved > 0) return carried >= approved * 0.999;
        if (carried > 0) return true;
        return fundApproved > 0 && fundUtilised >= fundApproved * 0.999;
    }

    public static String normKml(String raw) {
        if (raw == null) return null;
        String n = raw.toLowerCase(Locale.ROOT).replaceAll("\\.km[lz]$", "").replaceAll("[^a-z0-9]+", " ").trim();
        return n.length() < 5 ? null : n;
    }

    private static double num(JsonNode n, String f) {
        JsonNode v = n.path(f);
        if (v.isNumber()) return v.asDouble();
        try {
            return v.isTextual() ? Double.parseDouble(v.asText().trim()) : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static double nz(Double d) {
        return d == null ? 0 : d;
    }

    private static double pct(double part, double whole) {
        return whole <= 0 ? 0 : round(Math.min(100, part * 100 / whole));
    }

    private static double round(double d) {
        return Math.round(d * 100) / 100.0;
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
