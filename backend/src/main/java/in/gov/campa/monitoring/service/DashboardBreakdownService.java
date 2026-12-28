package in.gov.campa.monitoring.service;

import java.util.List;

import in.gov.campa.monitoring.jpa.AppUser;

/**
 * Drill-down behind the National dashboard KPI cards: PARIVESH APO works, funds and area summed by State/UT, circle,
 * division, financial year or activity head, with State / circle / division / year filters.
 */
public interface DashboardBreakdownService {

    record Filter(Integer stateId, Long circleId, Long divId, String finYear) {
    }

    record Row(String key, String label, Integer stateId, Long circleId, Long divId, String finYear, long works, double fundApproved, double totalCost, double fundUtilised, double utilisedPct, double area, double approvedArea, long inspections, int divisions) {
    }

    record Totals(long works, double fundApproved, double totalCost, double fundUtilised, double utilisedPct, double area, double approvedArea, long inspections, int states, int divisions) {
    }

    record Breakdown(String groupBy, Filter filter, Totals totals, List<Row> rows, List<String> finYears) {
    }

    Breakdown breakdown(AppUser me, Filter f, String groupBy);

    /**
     * Pre-computes the unfiltered national view in the background so the first dashboard card click is instant.
     */
    void warmUp();
}
