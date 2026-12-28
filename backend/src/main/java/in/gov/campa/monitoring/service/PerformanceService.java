package in.gov.campa.monitoring.service;

import java.util.List;

import in.gov.campa.monitoring.jpa.AppUser;

/**
 * Person-wise performance of inspectors.
 * <ul>
 * <li>Workload weightage % = person's work weightage points / total points of all inspections in scope.</li>
 * <li>Weighted score = sum(score x work weight) / sum(work weight) over scored inspections (0-5).</li>
 * <li>Performance index (0-100) = 60% weighted score + 25% completion rate + 15% first-time-right rate.</li>
 * </ul>
 */
public interface PerformanceService {

    record PersonScore(Long userId, String name, String role, String teamLead, String facilitator, int assigned, int pending, int submitted, int approved, int returned, int overdue, int randomAssigned, double workloadPoints, double weightagePct, Double avgScore, Double weightedScore, Double avgLogframe, double completionPct, Double performanceIndex, String grade) {
    }

    List<PersonScore> people(AppUser actor, String finYear, String stateName);
}
