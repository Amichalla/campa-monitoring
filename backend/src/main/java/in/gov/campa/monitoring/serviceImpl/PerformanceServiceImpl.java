package in.gov.campa.monitoring.serviceImpl;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.Inspection.Status;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.service.InspectionService;
import in.gov.campa.monitoring.service.PerformanceService;

/**
 * Person-wise performance of inspectors.
 * <ul>
 * <li>Workload weightage % = person's work weightage points / total points of all inspections in scope.</li>
 * <li>Weighted score = sum(score x work weight) / sum(work weight) over scored inspections (0-5).</li>
 * <li>Performance index (0-100) = 60% weighted score + 25% completion rate + 15% first-time-right rate.</li>
 * </ul>
 */
@Service
public class PerformanceServiceImpl implements PerformanceService {
    private final InspectionService inspections;

    public PerformanceServiceImpl(InspectionService inspections) {
        this.inspections = inspections;
    }

    @Transactional(readOnly = true)
    @Override
    public List<PersonScore> people(AppUser actor, String finYear, String stateName) {
        List<Inspection> list = inspections.list(actor, new InspectionService.Filter(null, null, stateName, null)).stream()
                .filter(i -> finYear == null || finYear.isBlank() || finYear.equals(i.getFinYear()))
                .filter(i -> i.getInspector() != null).toList();
        Map<Long, List<Inspection>> by = new LinkedHashMap<>();
        for (Inspection i : list) by.computeIfAbsent(i.getInspector().getId(), k -> new ArrayList<>()).add(i);
        double total = list.stream().mapToDouble(PerformanceServiceImpl::w).sum();
        LocalDate today = LocalDate.now();
        List<PersonScore> out = new ArrayList<>();
        for (var e : by.entrySet()) {
            List<Inspection> l = e.getValue();
            AppUser u = l.get(0).getInspector();
            int pending = 0, submitted = 0, approved = 0, returned = 0, overdue = 0, random = 0;
            double points = 0, sum = 0, wsum = 0, wscore = 0, lsum = 0;
            int scored = 0, lscored = 0;
            for (Inspection i : l) {
                points += w(i);
                if ("RANDOM".equals(i.getAssignmentMode())) random++;
                switch (i.getStatus()) {
                    case ASSIGNED, DRAFT -> pending++;
                    case RETURNED -> {
                        pending++;
                        returned++;
                    }
                    case SUBMITTED, VERIFIED -> submitted++;
                    case APPROVED -> approved++;
                }
                boolean open = List.of(Status.ASSIGNED, Status.DRAFT, Status.RETURNED).contains(i.getStatus());
                if (open && i.getDueDate() != null && i.getDueDate().isBefore(today)) overdue++;
                if (i.getScore() != null && !open) {
                    sum += i.getScore();
                    scored++;
                    wscore += i.getScore() * w(i);
                    wsum += w(i);
                }
                if (i.getLogframeScore() != null && !open) {
                    lsum += i.getLogframeScore();
                    lscored++;
                }
            }
            int done = submitted + approved;
            double completion = l.isEmpty() ? 0 : done * 100.0 / l.size();
            Double weighted = wsum == 0 ? null : r2(wscore / wsum);
            double ftr = done + returned == 0 ? 1 : done * 1.0 / (done + returned);
            Double index = weighted == null ? null : r1(60 * weighted / 5 + 25 * completion / 100 + 15 * ftr);
            out.add(new PersonScore(u.getId(), u.getFullName(), u.getRole().getLabel(),
                    u.getTeamLead() == null ? null : u.getTeamLead().getFullName(),
                    u.getFacilitator() == null ? null : u.getFacilitator().getFullName(), l.size(), pending, submitted,
                    approved, returned, overdue, random, r2(points), total == 0 ? 0 : r1(points * 100 / total),
                    scored == 0 ? null : r2(sum / scored), weighted, lscored == 0 ? null : r2(lsum / lscored),
                    r1(completion), index, grade(index)));
        }
        out.sort(Comparator.comparing((PersonScore p) -> p.performanceIndex() == null ? -1 : p.performanceIndex()).reversed()
                .thenComparing(PersonScore::name));
        return out;
    }

    private static double w(Inspection i) {
        return i.getWorkWeight() == null ? 1.0 : i.getWorkWeight();
    }

    private static String grade(Double idx) {
        if (idx == null) return null;
        if (idx >= 85) return "Outstanding";
        if (idx >= 70) return "Very Good";
        if (idx >= 55) return "Good";
        if (idx >= 40) return "Average";
        return "Needs improvement";
    }

    private static double r1(double d) {
        return Math.round(d * 10) / 10.0;
    }

    private static double r2(double d) {
        return Math.round(d * 100) / 100.0;
    }
}
