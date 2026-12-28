package in.gov.campa.monitoring.serviceImpl;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.EntityManager;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.index.strtree.STRtree;
import org.locationtech.jts.io.WKTReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.CampaWork;
import in.gov.campa.monitoring.repository.CampaWorkRepository;
import in.gov.campa.monitoring.service.KmlOverlapIndex;
import in.gov.campa.monitoring.service.KmlService;

/**
 * All-pairs overlap index of the indexed KML boundaries (STR-tree + JTS intersection), rebuilt whenever a KML is
 * added or re-downloaded. Feeds the activity-wise "KML overlaps" report for National / State / DFO.
 */
@Service
public class KmlOverlapIndexImpl implements KmlOverlapIndex {
    private static final Logger log = LoggerFactory.getLogger(KmlOverlapIndexImpl.class);
    public static final String NO_ACTIVITY = "Activity not specified";

    private final EntityManager em;
    private final CampaWorkRepository works;
    private final KmlService kml;

    private volatile Snapshot snap;

    /** One indexed KML and the APO work / activity it was uploaded against. */
    private record Info(String uuid, String name, Double areaHa, Long workId, String workCode, String finYear,
            Integer stateId, String stateName, Long divId, String divisionName, String activityName, String mainName) {}

    /** One overlapping pair (a < b by uuid). */
    record Pair(String a, String b, String kind, double overlapHa, double pctA, double pctB) {}

    public KmlOverlapIndexImpl(EntityManager em, CampaWorkRepository works, KmlService kml) {
        this.em = em;
        this.works = works;
        this.kml = kml;
    }

    // ------------------------------------------------------------------ DTOs



    private record Snapshot(String signature, Map<String, Info> docs, List<Pair> pairs, Map<String, List<Pair>> byDoc,
            Instant builtAt, long ms) {}


    private static List<Pair> pairsOf(Snapshot sn, Info i, boolean otherWorksOnly) {
        List<Pair> ps = sn.byDoc.getOrDefault(i.uuid(), List.of());
        if (!otherWorksOnly || ps.isEmpty()) return ps;
        List<Pair> out = new ArrayList<>(ps.size());
        for (Pair p : ps) {
            Info o = sn.docs.get(p.a().equals(i.uuid()) ? p.b() : p.a());
            if (!sameWork(i, o)) out.add(p);
        }
        return out;
    }

    private static boolean sameWork(Info a, Info b) {
        return a != null && b != null && a.workId() != null && a.workId().equals(b.workId());
    }

    // ------------------------------------------------------------------ queries

    @Override
    public Summary summary(AppUser me, Scope s) {
        Snapshot sn = current();
        List<Info> roleScoped = sn.docs.values().stream().filter(roleFilter(me)).toList();
        List<Info> scoped = roleScoped.stream().filter(filter(s)).toList();

        Map<String, long[]> counts = new HashMap<>();
        Map<String, Double> ha = new HashMap<>();
        Map<String, Set<Pair>> pairsOf = new HashMap<>();
        Set<Pair> allPairs = new HashSet<>();
        long overlapping = 0, same = 0;
        for (Info i : scoped) {
            String act = activity(i);
            long[] c = counts.computeIfAbsent(act, k -> new long[6]);
            c[0]++;
            List<Pair> ps = pairsOf(sn, i, s.otherWorksOnly());
            if (ps.isEmpty()) continue;
            c[1]++;
            overlapping++;
            boolean isSame = ps.stream().anyMatch(p -> "SAME_BOUNDARY".equals(p.kind()));
            if (isSame) {
                c[2]++;
                same++;
            } else if (ps.stream().anyMatch(p -> "PARTIAL".equals(p.kind()))) c[3]++;
            else c[4]++;
            for (Pair p : ps) {
                Info other = sn.docs.get(p.a().equals(i.uuid()) ? p.b() : p.a());
                if (other != null && !activity(other).equals(act)) c[5]++;
                pairsOf.computeIfAbsent(act, k -> new HashSet<>()).add(p);
                allPairs.add(p);
            }
        }
        for (var e : pairsOf.entrySet()) ha.put(e.getKey(), e.getValue().stream().mapToDouble(Pair::overlapHa).sum());

        List<ActivityRow> rows = new ArrayList<>();
        for (var e : counts.entrySet()) {
            long[] c = e.getValue();
            Set<Pair> ps = pairsOf.getOrDefault(e.getKey(), Set.of());
            rows.add(new ActivityRow(e.getKey(), c[0], c[1], c[2], c[3], c[4], ps.size(), c[5],
                    KmlParser.round(ha.getOrDefault(e.getKey(), 0d), 2), c[0] == 0 ? 0 : KmlParser.round(c[1] * 100.0 / c[0], 1)));
        }
        rows.sort(Comparator.comparingLong(ActivityRow::overlapping).reversed().thenComparing(ActivityRow::activity));

        List<Info> forStates = roleScoped.stream().filter(i -> s.finYear() == null || s.finYear().equals(i.finYear())).toList();
        List<Info> forDivs = forStates.stream().filter(i -> s.stateId() == null || s.stateId().equals(i.stateId())).toList();
        List<Info> forYears = roleScoped.stream().filter(i -> (s.stateId() == null || s.stateId().equals(i.stateId()))
                && (s.divId() == null || s.divId().equals(i.divId()))).toList();
        return new Summary(scoped.size(), overlapping, allPairs.size(),
                KmlParser.round(allPairs.stream().mapToDouble(Pair::overlapHa).sum(), 2), same, rows,
                options(forStates, i -> i.stateId() == null ? null : String.valueOf(i.stateId()), Info::stateName),
                options(forDivs, i -> i.divId() == null ? null : String.valueOf(i.divId()), Info::divisionName),
                forYears.stream().map(Info::finYear).filter(Objects::nonNull).distinct().sorted(Comparator.reverseOrder()).toList(),
                sn.builtAt, sn.ms);
    }

    @Override
    public Rows list(AppUser me, Scope s, String activity, String kind) {
        Snapshot sn = current();
        String act = activity == null || activity.isBlank() ? null : activity.trim();
        String k = kind == null || kind.isBlank() ? null : kind.trim().toUpperCase(Locale.ROOT);
        List<Row> out = new ArrayList<>();
        sn.docs.values().stream().filter(roleFilter(me)).filter(filter(s))
                .filter(i -> act == null || activity(i).equalsIgnoreCase(act)).forEach(i -> {
                    List<Pair> ps = pairsOf(sn, i, s.otherWorksOnly());
                    if (ps.isEmpty()) return;
                    List<With> with = new ArrayList<>();
                    Set<String> kinds = new java.util.TreeSet<>();
                    double haSum = 0, max = 0;
                    for (Pair p : ps) {
                        boolean mineA = p.a().equals(i.uuid());
                        String kd = mineA ? p.kind() : flip(p.kind());
                        double pThis = mineA ? p.pctA() : p.pctB(), pOther = mineA ? p.pctB() : p.pctA();
                        Info o = sn.docs.get(mineA ? p.b() : p.a());
                        kinds.add(kd);
                        haSum += p.overlapHa();
                        max = Math.max(max, pThis);
                        with.add(new With(o == null ? null : o.uuid(), o == null ? null : o.name(), o == null ? null : activity(o),
                                o == null ? null : o.workCode(), o == null ? null : o.workId(), o == null ? null : o.finYear(),
                                o == null ? null : o.divisionName(), kd, p.overlapHa(), pThis, pOther, sameWork(i, o),
                                o != null && i.finYear() != null && i.finYear().equals(o.finYear())));
                    }
                    if (k != null && !kinds.contains(k)) return;
                    with.sort(Comparator.comparing(With::sameWork).thenComparing(With::pctOfThis, Comparator.reverseOrder()));
                    out.add(new Row(i.uuid(), i.name(), i.workId(), i.workCode(), i.finYear(), i.stateName(), i.divisionName(),
                            activity(i), i.areaHa(), ps.size(), KmlParser.round(haSum, 4), KmlParser.round(max, 2),
                            List.copyOf(kinds), with.size() > 50 ? with.subList(0, 50) : with));
                });
        out.sort(Comparator.comparingDouble(Row::maxPct).reversed().thenComparing(Row::overlapHa, Comparator.reverseOrder()));
        return new Rows(act, out.size(), out.size() > 2000 ? out.subList(0, 2000) : out);
    }

    /** Re-reads the KML table when it changed since the last build (cheap count/max check otherwise). */
    private Snapshot current() {
        String sig = signature();
        Snapshot s = snap;
        if (s != null && s.signature.equals(sig)) return s;
        synchronized (this) {
            s = snap;
            if (s != null && s.signature.equals(sig)) return s;
            snap = s = build(sig);
            return s;
        }
    }

    private String signature() {
        Object[] r = (Object[]) em.createQuery("select count(d), max(d.fetchedAt) from KmlDoc d where d.status = 'OK'")
                .getSingleResult();
        return r[0] + "|" + r[1];
    }

    // ------------------------------------------------------------------ build

    private Snapshot build(String sig) {
        long t0 = System.currentTimeMillis();
        List<Object[]> rows = em.createQuery("select d.uuid, d.name, d.areaHa, d.workId, d.stateId, d.divId, d.wkt, d.geomHash"
                + " from KmlDoc d where d.status = 'OK' and d.wkt is not null", Object[].class).getResultList();
        Set<Long> workIds = new HashSet<>();
        for (Object[] r : rows) if (r[3] != null) workIds.add((Long) r[3]);
        Map<Long, CampaWork> byId = new HashMap<>();
        List<Long> ids = new ArrayList<>(workIds);
        for (int i = 0; i < ids.size(); i += 500)
            for (CampaWork w : works.findAllById(ids.subList(i, Math.min(ids.size(), i + 500)))) byId.put(w.getWorkId(), w);

        Map<String, Info> docs = new LinkedHashMap<>();
        Map<String, Geometry> geoms = new HashMap<>();
        Map<String, String> hashes = new HashMap<>();
        STRtree tree = new STRtree();
        WKTReader reader = new WKTReader();
        for (Object[] r : rows) {
            String uuid = (String) r[0];
            Geometry g;
            try {
                g = reader.read((String) r[6]);
                if (!g.isValid()) g = g.buffer(0);
            } catch (Exception e) {
                continue;
            }
            if (g.isEmpty()) continue;
            CampaWork w = r[3] == null ? null : byId.get((Long) r[3]);
            String actName = null;
            if (w != null) {
                JsonNode a = kml.activityWith(w, uuid);
                if (a != null) actName = a.path("name").asText(null);
            }
            docs.put(uuid, new Info(uuid, (String) r[1], (Double) r[2], (Long) r[3], w == null ? null : w.getWorkCode(),
                    w == null ? null : w.getFinYear(), r[4] != null ? (Integer) r[4] : w == null ? null : w.getStateId(),
                    w == null ? null : w.getStateName(), r[5] != null ? (Long) r[5] : w == null ? null : w.getDivId(),
                    w == null ? null : w.getDivisionName(), actName == null || actName.isBlank() ? null : actName.trim(),
                    w == null ? null : w.getMainName()));
            geoms.put(uuid, g);
            hashes.put(uuid, (String) r[7]);
            tree.insert(g.getEnvelopeInternal(), uuid);
        }

        List<Pair> pairs = new ArrayList<>();
        for (var e : geoms.entrySet()) {
            String a = e.getKey();
            Geometry ga = e.getValue();
            @SuppressWarnings("unchecked")
            List<String> hits = tree.query(ga.getEnvelopeInternal());
            for (String b : hits) {
                if (a.compareTo(b) >= 0) continue;
                Geometry gb = geoms.get(b);
                Pair p = pair(a, ga, hashes.get(a), b, gb, hashes.get(b));
                if (p != null) pairs.add(p);
            }
        }
        Map<String, List<Pair>> byDoc = new HashMap<>();
        for (Pair p : pairs) {
            byDoc.computeIfAbsent(p.a(), k -> new ArrayList<>()).add(p);
            byDoc.computeIfAbsent(p.b(), k -> new ArrayList<>()).add(p);
        }
        long ms = System.currentTimeMillis() - t0;
        log.info("KML overlap index: {} boundaries, {} overlapping pairs in {} ms", docs.size(), pairs.size(), ms);
        return new Snapshot(sig, docs, pairs, byDoc, Instant.now(), ms);
    }

    /** Same rules as the single-KML overlap tab (KmlService.overlapsOf). */
    public static Pair pair(String a, Geometry ga, String ha, String b, Geometry gb, String hb) {
        if (!ga.getEnvelopeInternal().intersects(gb.getEnvelopeInternal()) || !ga.intersects(gb)) return null;
        Geometry inter;
        try {
            inter = ga.intersection(gb);
        } catch (Exception e) {
            try {
                inter = ga.buffer(0).intersection(gb.buffer(0));
            } catch (Exception e2) {
                return null;
            }
        }
        double area = KmlParser.areaM2(inter);
        boolean same = ha != null && ha.equals(hb);
        if (!same && area < KmlServiceImpl.MIN_OVERLAP_M2) return null;
        double aa = KmlParser.areaM2(ga), ab = KmlParser.areaM2(gb);
        double pa = aa <= 0 ? 0 : Math.min(100, area * 100 / aa);
        double pb = ab <= 0 ? 0 : Math.min(100, area * 100 / ab);
        String kind = same || (pa >= 99 && pb >= 99) ? "SAME_BOUNDARY" : pb >= 99 ? "CONTAINS" : pa >= 99 ? "WITHIN" : "PARTIAL";
        return new Pair(a, b, kind, KmlParser.round(area / 10_000, 4), KmlParser.round(pa, 2), KmlParser.round(pb, 2));
    }

    // ------------------------------------------------------------------ helpers

    private static String flip(String kind) {
        return switch (kind) {
            case "CONTAINS" -> "WITHIN";
            case "WITHIN" -> "CONTAINS";
            default -> kind;
        };
    }

    public static String activity(Info i) {
        return i.activityName() == null ? NO_ACTIVITY : i.activityName();
    }

    private static Predicate<Info> roleFilter(AppUser me) {
        Role r = me.getRole();
        if (r == Role.STATE_REVIEWER && notBlank(me.getStateName())) {
            String st = me.getStateName().trim();
            return i -> i.stateName() != null && i.stateName().trim().equalsIgnoreCase(st);
        }
        if (r == Role.DFO && notBlank(me.getDivisionName())) {
            String dv = me.getDivisionName().trim();
            return i -> i.divisionName() != null && i.divisionName().trim().equalsIgnoreCase(dv);
        }
        return i -> true;
    }

    private static Predicate<Info> filter(Scope s) {
        return i -> (s.stateId() == null || s.stateId().equals(i.stateId())) && (s.divId() == null || s.divId().equals(i.divId()))
                && (s.finYear() == null || s.finYear().equals(i.finYear()));
    }

    private static List<Option> options(List<Info> list, java.util.function.Function<Info, String> id,
            java.util.function.Function<Info, String> name) {
        Map<String, String> names = new HashMap<>();
        Map<String, Long> n = new HashMap<>();
        for (Info i : list) {
            String k = id.apply(i);
            if (k == null) continue;
            names.putIfAbsent(k, name.apply(i) == null ? k : name.apply(i));
            n.merge(k, 1L, Long::sum);
        }
        return n.keySet().stream().map(k -> new Option(k, names.get(k), n.get(k)))
                .sorted(Comparator.comparing(Option::name, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
