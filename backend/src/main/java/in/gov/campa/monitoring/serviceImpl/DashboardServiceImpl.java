package in.gov.campa.monitoring.serviceImpl;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.repository.InspectionRepository;
import in.gov.campa.monitoring.repository.UserRepository;
import in.gov.campa.monitoring.service.DashboardService;
import in.gov.campa.monitoring.service.InspectionService;

@Service
public class DashboardServiceImpl implements DashboardService {
    private final InspectionRepository inspections;
    private final InspectionService inspectionService;
    private final UserRepository users;

    public DashboardServiceImpl(InspectionRepository inspections, InspectionService inspectionService, UserRepository users) {
        this.inspections = inspections;
        this.inspectionService = inspectionService;
        this.users = users;
    }

    @Transactional(readOnly = true)
    @Override
    public Map<String, Object> stats(AppUser u) {
        Map<String, Object> out = new LinkedHashMap<>();
        List<Inspection> ins = inspections.findAll(inspectionService.scope(u, null));
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (Inspection.Status s : Inspection.Status.values()) byStatus.put(s.name(), 0L);
        ins.forEach(i -> byStatus.merge(i.getStatus().name(), 1L, Long::sum));
        out.put("inspections", byStatus);
        out.put("inspectionTotal", ins.size());
        var scored = ins.stream().filter(i -> i.getScore() != null).toList();
        out.put("averageScore", scored.isEmpty() ? null
                : Math.round(scored.stream().mapToDouble(Inspection::getScore).average().orElse(0) * 100) / 100.0);
        Map<String, Long> grades = new LinkedHashMap<>();
        for (String g : List.of("Excellent", "Very Good", "Good", "Average", "Poor")) grades.put(g, 0L);
        scored.forEach(i -> grades.merge(i.getGrade() == null ? "Poor" : i.getGrade(), 1L, Long::sum));
        out.put("grades", grades);
        out.put("byActivity", group(ins, i -> i.getActivity() == null ? "Other" : i.getActivity().getName()));
        out.put("byState", group(ins, i -> i.getStateName() == null || i.getStateName().isBlank() ? "Unspecified" : i.getStateName()));

        if (u.getRole() == Role.FACILITATOR) {
            var team = users.findByFacilitatorIdOrderByRoleAscFullNameAsc(u.getId());
            out.put("team", Map.of("teamLeads", team.stream().filter(x -> x.getRole() == Role.TEAM_LEAD).count(),
                    "groundWorkers", team.stream().filter(x -> x.getRole() == Role.GROUND_WORKER).count()));
        } else if (u.getRole() == Role.NATIONAL_ADMIN) {
            Map<String, Long> roles = new LinkedHashMap<>();
            for (Role r : Role.values()) roles.put(r.name(), users.countByRole(r));
            out.put("users", roles);
        }
        return out;
    }

    private static List<Map<String, Object>> group(List<Inspection> ins, Function<Inspection, String> key) {
        return ins.stream().collect(Collectors.groupingBy(key)).entrySet().stream().map(e -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", e.getKey());
            m.put("count", e.getValue().size());
            var sc = e.getValue().stream().filter(i -> i.getScore() != null).mapToDouble(Inspection::getScore).average();
            m.put("averageScore", sc.isPresent() ? Math.round(sc.getAsDouble() * 100) / 100.0 : null);
            m.put("approved", e.getValue().stream().filter(i -> i.getStatus() == Inspection.Status.APPROVED).count());
            return m;
        }).sorted(Comparator.comparing((Map<String, Object> m) -> (Integer) m.get("count")).reversed()).toList();
    }
}
