package in.gov.campa.monitoring.serviceImpl;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.MasterCircle;
import in.gov.campa.monitoring.jpa.MasterDivision;
import in.gov.campa.monitoring.repository.MasterCircleRepository;
import in.gov.campa.monitoring.repository.MasterDivisionRepository;
import in.gov.campa.monitoring.service.DashboardBreakdownService;

/**
 * Drill-down behind the National dashboard KPI cards: PARIVESH APO works, funds and area summed by State/UT, circle,
 * division, financial year or activity head, with State / circle / division / year filters.
 */
@Service
public class DashboardBreakdownServiceImpl implements DashboardBreakdownService {
    public static final List<String> GROUPS = List.of("state", "circle", "division", "finYear", "heading");
    /** First financial year PARIVESH CAMPA progress data is available for. */
    public static final int FIRST_FY = 2018;

    private final EntityManager em;
    private final MasterDivisionRepository divisions;
    private final MasterCircleRepository circles;

    public DashboardBreakdownServiceImpl(EntityManager em, MasterDivisionRepository divisions, MasterCircleRepository circles,
            in.gov.campa.monitoring.serviceImpl.WorkQueryCache workCache) {
        this.workCache = workCache;
        this.em = em;
        this.divisions = divisions;
        this.circles = circles;
    }

    /** Every financial year from 2018-2019 up to the current one (April-March, IST), newest first. */
    public static List<String> finYears(LocalDate today) {
        int cur = today.getMonthValue() >= 4 ? today.getYear() : today.getYear() - 1;
        List<String> out = new ArrayList<>();
        for (int y = cur; y >= FIRST_FY; y--) out.add(y + "-" + (y + 1));
        return out;
    }

    private record Agg(Integer stateId, String stateName, Long divId, String divisionName, String finYear, String heading,
            long works, double fund, double cost, double utilised, double area, double approvedArea) {}

    private record CachedAggs(long at, String signature, List<Agg> aggs) {}

    private static final long CACHE_MS = 30 * 60_000L;
    private final Map<String, CachedAggs> aggCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final in.gov.campa.monitoring.serviceImpl.WorkQueryCache workCache;

    @Transactional(readOnly = true)
    @Override
    public Breakdown breakdown(AppUser me, Filter f, String groupBy) {
        Role r = me.getRole();
        if (!(r == Role.NATIONAL_ADMIN || r == Role.CEO || r == Role.STATE_REVIEWER || r == Role.DFO))
            throw ApiException.forbidden("Dashboard details are for National, State/UT and DFO users");
        String dim = GROUPS.contains(groupBy) ? groupBy : "state";

        Map<Long, MasterDivision> divById = new HashMap<>();
        for (MasterDivision d : divisions.findAll()) if (d.getDivId() != null) divById.put(d.getDivId(), d);
        Map<Long, String> circleName = new HashMap<>();
        for (MasterCircle c : circles.findAll()) if (c.getCircleId() != null) circleName.put(c.getCircleId(), c.getName());

        Set<Long> circleDivs = null;
        if (f.circleId() != null) {
            circleDivs = new HashSet<>();
            for (MasterDivision d : divById.values())
                if (f.circleId().equals(d.getCircleId()) && (f.stateId() == null || f.stateId().equals(d.getStateId())))
                    circleDivs.add(d.getDivId());
        }

        StringBuilder where = new StringBuilder(" where 1=1");
        Map<String, Object> params = new HashMap<>();
        if (f.stateId() != null) { where.append(" and w.stateId = :st"); params.put("st", f.stateId()); }
        if (f.divId() != null) { where.append(" and w.divId = :dv"); params.put("dv", f.divId()); }
        if (circleDivs != null) {
            if (circleDivs.isEmpty()) where.append(" and 1=0");
            else { where.append(" and w.divId in :cd"); params.put("cd", circleDivs); }
        }
        if (f.finYear() != null && !f.finYear().isBlank()) { where.append(" and w.finYear = :fy"); params.put("fy", f.finYear()); }
        if (r == Role.STATE_REVIEWER && me.getStateName() != null) {
            where.append(" and lower(w.stateName) = :myst");
            params.put("myst", me.getStateName().trim().toLowerCase(Locale.ROOT));
        }
        if (r == Role.DFO && me.getDivisionName() != null) {
            where.append(" and lower(w.divisionName) = :mydv");
            params.put("mydv", me.getDivisionName().trim().toLowerCase(Locale.ROOT));
        }

        List<Agg> aggs = aggs(where.toString(), params);

        TypedQuery<Object[]> iq = em.createQuery("select w.stateId, w.divId, w.finYear, w.mainName, count(i) from Inspection i"
                + " join i.work w" + where + " group by w.stateId, w.divId, w.finYear, w.mainName", Object[].class);
        params.forEach(iq::setParameter);
        Map<String, Long> insp = new HashMap<>();
        for (Object[] x : iq.getResultList())
            insp.merge(x[0] + "|" + x[1] + "|" + x[2] + "|" + x[3], ((Number) x[4]).longValue(), Long::sum);

        Map<String, Acc> groups = new LinkedHashMap<>();
        Acc all = new Acc(null, null);
        for (Agg a : aggs) {
            MasterDivision d = a.divId() == null ? null : divById.get(a.divId());
            Long circleId = d == null ? null : d.getCircleId();
            String key, label;
            switch (dim) {
                case "circle" -> {
                    key = a.stateId() + ":" + circleId;
                    String cn = circleId == null ? null : circleName.get(circleId);
                    label = cn == null ? "Circle not mapped" : cn;
                    if (f.stateId() == null && a.stateName() != null) label += " (" + a.stateName() + ")";
                }
                case "division" -> {
                    key = String.valueOf(a.divId());
                    label = blank(a.divisionName()) ? "Division " + a.divId() : a.divisionName();
                    if (f.stateId() == null && a.stateName() != null) label += " (" + a.stateName() + ")";
                }
                case "finYear" -> {
                    key = blank(a.finYear()) ? "-" : a.finYear();
                    label = blank(a.finYear()) ? "Not specified" : a.finYear();
                }
                case "heading" -> {
                    key = blank(a.heading()) ? "-" : a.heading();
                    label = blank(a.heading()) ? "Not specified" : a.heading();
                }
                default -> {
                    key = String.valueOf(a.stateId());
                    label = blank(a.stateName()) ? "State " + a.stateId() : a.stateName();
                }
            }
            String fk = key, fl = label;
            Acc g = groups.computeIfAbsent(key, k -> new Acc(fk, fl));
            if (g.stateId == null) g.stateId = a.stateId();
            if ("circle".equals(dim)) g.circleId = circleId;
            if ("division".equals(dim)) {
                g.divId = a.divId();
                g.circleId = circleId;
            }
            if ("finYear".equals(dim)) g.finYear = a.finYear();
            long n = insp.getOrDefault(a.stateId() + "|" + a.divId() + "|" + a.finYear() + "|" + a.heading(), 0L);
            g.add(a, n);
            all.add(a, n);
        }
        List<Row> rows = new ArrayList<>();
        for (Acc g : groups.values()) rows.add(g.row(dim));
        Comparator<Row> order = "finYear".equals(dim) ? Comparator.comparing(Row::label).reversed()
                : Comparator.comparingDouble(Row::fundApproved).reversed().thenComparing(Row::label);
        rows.sort(order);
        Totals totals = new Totals(all.works, round(all.fund), round(all.cost), round(all.utilised), pct(all.utilised, all.fund),
                round(all.area), round(all.approvedArea), all.inspections, all.states.size(), all.divs.size());
        return new Breakdown(dim, f, totals, rows, finYears(LocalDate.now(ZoneId.of("Asia/Kolkata"))));
    }

    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    @Override
    public void warmUp() {
        Thread t = new Thread(() -> {
            try {
                aggs(" where 1=1", Map.of());
            } catch (RuntimeException ignored) {
                // warm-up is best effort; the first request computes it instead
            }
        }, "breakdown-warmup");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Sums per State / division / year / activity head. The grouped scan over ~2.6 lakh works is the slow part and only
     * changes when a PARIVESH sync writes rows, so it is cached per filter scope until a sync writes works.
     */
    private List<Agg> aggs(String where, Map<String, Object> params) {
        String cacheKey = where + "|" + new java.util.TreeMap<>(params);
        String signature = String.valueOf(workCache.version());
        long now = System.currentTimeMillis();
        CachedAggs hit = aggCache.get(cacheKey);
        if (hit != null && hit.signature().equals(signature) && now - hit.at() < CACHE_MS) return hit.aggs();

        // area counts only hectare units; achievement is capped at the approved physical target per work. Rows whose
        // "hectares" exceed MAX_PLAUSIBLE_HA are PARIVESH data-entry errors (rupees typed in the area field) and skipped.
        String capped = "case when coalesce(w.carriedOut,0) < coalesce(w.approvedPhysical,0) then coalesce(w.carriedOut,0)"
                + " else coalesce(w.approvedPhysical,0) end";
        String ha = "lower(coalesce(w.unitHeading,'')) like '%(ha%' and coalesce(w.approvedPhysical,0) <= "
                + in.gov.campa.monitoring.jpa.CampaWork.MAX_PLAUSIBLE_HA;
        TypedQuery<Object[]> q = em.createQuery("select w.stateId, w.stateName, w.divId, w.divisionName, w.finYear, w.mainName,"
                + " count(w), coalesce(sum(w.fundNational),0), coalesce(sum(w.totalCosting),0), coalesce(sum(w.utilisedFund),0),"
                + " coalesce(sum(case when " + ha + " then " + capped + " else 0 end),0),"
                + " coalesce(sum(case when " + ha + " then coalesce(w.approvedPhysical,0) else 0 end),0)"
                + " from CampaWork w" + where
                + " group by w.stateId, w.stateName, w.divId, w.divisionName, w.finYear, w.mainName", Object[].class);
        params.forEach(q::setParameter);
        List<Agg> aggs = new ArrayList<>();
        for (Object[] x : q.getResultList())
            aggs.add(new Agg((Integer) x[0], (String) x[1], (Long) x[2], (String) x[3], (String) x[4], (String) x[5],
                    ((Number) x[6]).longValue(), num(x[7]), num(x[8]), num(x[9]), num(x[10]), num(x[11])));
        aggCache.entrySet().removeIf(e -> !e.getValue().signature().equals(signature) || now - e.getValue().at() >= CACHE_MS);
        if (aggCache.size() < 200) aggCache.put(cacheKey, new CachedAggs(now, signature, List.copyOf(aggs)));
        return aggs;
    }

    private static final class Acc {
        final String key, label;
        Integer stateId;
        Long circleId, divId;
        String finYear;
        long works, inspections;
        double fund, cost, utilised, area, approvedArea;
        final Set<Integer> states = new HashSet<>();
        final Set<Long> divs = new HashSet<>();

        public Acc(String key, String label) {
            this.key = key;
            this.label = label;
        }

        public void add(Agg a, long insp) {
            works += a.works();
            fund += a.fund();
            cost += a.cost();
            utilised += a.utilised();
            area += a.area();
            approvedArea += a.approvedArea();
            inspections += insp;
            if (a.stateId() != null) states.add(a.stateId());
            if (a.divId() != null) divs.add(a.divId());
        }

        public Row row(String dim) {
            return new Row(key, label, stateId, circleId, divId, finYear, works, round(fund), round(cost), round(utilised),
                    pct(utilised, fund), round(area), round(approvedArea), inspections, divs.size());
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static double num(Object o) {
        return o == null ? 0 : ((Number) o).doubleValue();
    }

    private static double round(double d) {
        return Math.round(d * 100) / 100.0;
    }

    private static double pct(double part, double whole) {
        return whole <= 0 ? 0 : round(part * 100 / whole);
    }
}
