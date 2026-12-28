package in.gov.campa.monitoring.serviceImpl;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.jpa.Inspection.Status;
import in.gov.campa.monitoring.repository.InspectionRepository;

/**
 * Monitoring performance report and ranking for National and State/UT authorities.
 * <ul>
 * <li>Scope: National sees every State/UT, a State/UT authority only its own, a Portal Facilitator only its own work.</li>
 * <li>Rows can be grouped by Monitoring Entity (facilitator), State/UT, activity, year, division or Field Enumerator.</li>
 * <li>Performance index (0-100) = 50% quality (weighted log-frame score out of 5) + 30% completion (forms submitted or
 * approved) + 20% first-time-right (submitted without being returned).</li>
 * <li>Ranking: the best five and the lowest five groups by performance index (ties: more approved forms first).</li>
 * </ul>
 */
@Service
public class PerformanceReportService {

    public enum GroupBy { FACILITATOR, STATE, ACTIVITY, YEAR, DIVISION, ENUMERATOR }

    public record Filter(String groupBy, String stateName, String finYear, String division, String activity, Long facilitatorId) {}

    public record Row(String key, String label, String subLabel, String stateName, int total, int pending, int submitted, int approved,
            int returned, int overdue, double completionPct, double firstTimeRightPct, Double avgScore, Double weightedScore,
            double performanceIndex, String grade, Integer rank) {}

    public record Options(List<String> states, List<String> years, List<String> divisions, List<String> activities,
            List<Map<String, Object>> facilitators) {}

    public record Report(String groupBy, String scope, List<Row> rows, List<Row> top, List<Row> bottom, Row overall, Options options) {}

    private final InspectionRepository inspections;

    public PerformanceReportService(InspectionRepository inspections) {
        this.inspections = inspections;
    }

    @Transactional(readOnly = true)
    public Report report(AppUser actor, Filter f) {
        GroupBy by = parse(f.groupBy());
        List<Inspection> all = inspections.findAll(scope(actor));
        Options options = options(all);
        List<Inspection> list = all.stream().filter(i -> match(i, f)).toList();

        Map<String, List<Inspection>> groups = new LinkedHashMap<>();
        for (Inspection i : list) groups.computeIfAbsent(key(by, i), k -> new ArrayList<>()).add(i);
        groups.remove(null);
        List<Row> rows = new ArrayList<>();
        groups.forEach((k, l) -> rows.add(row(k, by, l)));
        rows.sort(RANKING);
        List<Row> ranked = new ArrayList<>();
        for (int n = 0; n < rows.size(); n++) ranked.add(withRank(rows.get(n), n + 1));

        List<Row> top = ranked.subList(0, Math.min(5, ranked.size()));
        int rest = ranked.size() - top.size();
        List<Row> bottom = new ArrayList<>(ranked.subList(ranked.size() - Math.min(5, rest), ranked.size()));
        java.util.Collections.reverse(bottom);
        String scope = actor.getRole() == Role.STATE_REVIEWER ? actor.getStateName()
                : actor.getRole() == Role.FACILITATOR ? actor.getOrganisation() : "National";
        return new Report(by.name(), scope, ranked, List.copyOf(top), bottom, list.isEmpty() ? null : row("ALL", null, list), options);
    }

    private static final Comparator<Row> RANKING = Comparator.comparingDouble(Row::performanceIndex).reversed()
            .thenComparing(Comparator.comparingInt(Row::approved).reversed()).thenComparing(Row::label, Comparator.nullsLast(String::compareTo));

    private Specification<Inspection> scope(AppUser u) {
        if (!java.util.Set.of(Role.NATIONAL_ADMIN, Role.CEO, Role.STATE_REVIEWER, Role.FACILITATOR).contains(u.getRole()))
            throw ApiException.forbidden("Performance reports are available to National, State/UT and Portal Facilitator");
        return (root, q, cb) -> switch (u.getRole()) {
            case NATIONAL_ADMIN, CEO -> cb.conjunction();
            case STATE_REVIEWER -> cb.equal(cb.lower(root.get("stateName")), low(u.getStateName()));
            case FACILITATOR -> cb.equal(root.get("facilitator").get("id"), u.getId());
            default -> cb.disjunction();
        };
    }

    private static boolean match(Inspection i, Filter f) {
        if (!blank(f.stateName()) && !low(f.stateName()).equals(low(i.getStateName()))) return false;
        if (!blank(f.finYear()) && !f.finYear().equals(i.getFinYear())) return false;
        if (!blank(f.division()) && !low(f.division()).equals(low(i.getDivisionName()))) return false;
        if (!blank(f.activity()) && !low(f.activity()).equals(low(activity(i)))) return false;
        if (f.facilitatorId() != null && (i.getFacilitator() == null || !f.facilitatorId().equals(i.getFacilitator().getId()))) return false;
        return true;
    }

    private static String key(GroupBy by, Inspection i) {
        return switch (by) {
            case FACILITATOR -> i.getFacilitator() == null ? "none" : String.valueOf(i.getFacilitator().getId());
            case STATE -> nz(i.getStateName(), "Not set");
            case ACTIVITY -> nz(activity(i), "Not set");
            case YEAR -> nz(i.getFinYear(), "Not set");
            case DIVISION -> nz(i.getDivisionName(), "Not set") + "|" + nz(i.getStateName(), "");
            case ENUMERATOR -> i.getInspector() == null ? null : String.valueOf(i.getInspector().getId());
        };
    }

    private Row row(String key, GroupBy by, List<Inspection> l) {
        Inspection first = l.get(0);
        String label, sub = null, state = sameState(l);
        if (by == null) label = "Overall";
        else switch (by) {
            case FACILITATOR -> {
                AppUser f = first.getFacilitator();
                label = f == null ? "Not assigned" : nz(f.getOrganisation(), f.getFullName());
                sub = f == null ? null : "Portal Facilitator: " + f.getFullName();
            }
            case ENUMERATOR -> {
                AppUser u = first.getInspector();
                label = u.getFullName();
                sub = (u.getFacilitator() == null ? "" : nz(u.getFacilitator().getOrganisation(), u.getFacilitator().getFullName()))
                        + (u.getTeamLead() == null ? "" : " / TL " + u.getTeamLead().getFullName());
            }
            case DIVISION -> {
                label = nz(first.getDivisionName(), "Not set");
                sub = first.getStateName();
            }
            default -> label = key;
        }
        LocalDate today = LocalDate.now();
        int pending = 0, submitted = 0, approved = 0, returned = 0, overdue = 0, scored = 0;
        double sum = 0, wsum = 0, wscore = 0;
        for (Inspection i : l) {
            Status s = i.getStatus();
            switch (s) {
                case ASSIGNED, DRAFT -> pending++;
                case RETURNED -> {
                    pending++;
                    returned++;
                }
                case SUBMITTED, VERIFIED -> submitted++;
                case APPROVED -> approved++;
            }
            boolean open = TeamWorkService.OPEN.contains(s);
            if (open && i.getDueDate() != null && i.getDueDate().isBefore(today)) overdue++;
            Double sc = i.getScore() != null ? i.getScore() : i.getLogframeScore();
            if (sc != null && !open) {
                double w = i.getWorkWeight() == null ? 1.0 : i.getWorkWeight();
                sum += sc;
                scored++;
                wscore += sc * w;
                wsum += w;
            }
        }
        int done = submitted + approved;
        double completion = done * 100.0 / l.size();
        double ftr = done + returned == 0 ? 0 : done * 100.0 / (done + returned);
        Double weighted = wsum == 0 ? null : r2(wscore / wsum);
        double quality = weighted == null ? 0 : Math.min(5, weighted) / 5 * 100;
        double index = r1(0.5 * quality + 0.3 * completion + 0.2 * ftr);
        return new Row(key, label, sub, state, l.size(), pending, submitted, approved, returned, overdue, r1(completion), r1(ftr),
                scored == 0 ? null : r2(sum / scored), weighted, index, grade(index), null);
    }

    private static Row withRank(Row r, int rank) {
        return new Row(r.key(), r.label(), r.subLabel(), r.stateName(), r.total(), r.pending(), r.submitted(), r.approved(), r.returned(),
                r.overdue(), r.completionPct(), r.firstTimeRightPct(), r.avgScore(), r.weightedScore(), r.performanceIndex(), r.grade(), rank);
    }

    private static Options options(List<Inspection> all) {
        TreeSet<String> states = new TreeSet<>(), years = new TreeSet<>(Comparator.reverseOrder()), divisions = new TreeSet<>(),
                activities = new TreeSet<>();
        Map<Long, Map<String, Object>> fac = new LinkedHashMap<>();
        for (Inspection i : all) {
            add(states, i.getStateName());
            add(years, i.getFinYear());
            add(divisions, i.getDivisionName());
            add(activities, activity(i));
            AppUser f = i.getFacilitator();
            if (f != null) fac.computeIfAbsent(f.getId(), id -> Map.of("id", id, "name",
                    nz(f.getOrganisation(), f.getFullName()) + " (" + f.getFullName() + ")", "stateName", nz(f.getStateName(), "")));
        }
        return new Options(List.copyOf(states), List.copyOf(years), List.copyOf(divisions), List.copyOf(activities),
                fac.values().stream().sorted(Comparator.comparing((Map<String, Object> m) -> (String) m.get("name"))).toList());
    }

    private static String activity(Inspection i) {
        if (i.getWorkActivityName() != null && !i.getWorkActivityName().isBlank()) return i.getWorkActivityName().trim();
        return i.getActivity() == null ? null : i.getActivity().getName();
    }

    private static String sameState(List<Inspection> l) {
        String s = l.get(0).getStateName();
        for (Inspection i : l) if (!Objects.equals(low(s), low(i.getStateName()))) return null;
        return s;
    }

    private static GroupBy parse(String s) {
        if (blank(s)) return GroupBy.FACILITATOR;
        try {
            return GroupBy.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("groupBy must be one of facilitator, state, activity, year, division, enumerator");
        }
    }

    private static String grade(double idx) {
        if (idx >= 85) return "Outstanding";
        if (idx >= 70) return "Very Good";
        if (idx >= 55) return "Good";
        if (idx >= 40) return "Average";
        return "Needs improvement";
    }

    private static void add(TreeSet<String> set, String v) {
        if (!blank(v)) set.add(v.trim());
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String low(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    private static String nz(String s, String d) {
        return blank(s) ? d : s;
    }

    private static double r1(double d) {
        return Math.round(d * 10) / 10.0;
    }

    private static double r2(double d) {
        return Math.round(d * 100) / 100.0;
    }
}
