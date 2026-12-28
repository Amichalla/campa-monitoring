package in.gov.campa.monitoring.dto;

import java.util.List;
import java.util.Map;

/** Contracts of /api/analytics. */
public final class AnalyticsDtos {
    private AnalyticsDtos() {}

    /** Filters shared by every analytics endpoint; blank values mean "all". */
    public record Query(Integer stateId, Long circleId, Long divId, String finYear, String heading, String subActivity,
            String workType, List<String> activities) {}

    /** One aggregated bucket (activity / division / year …). */
    public record Row(String key, String label, long works, long activities, long completedActivities,
            double approvedPhysical, double carriedOut, double physicalPct, double fundApproved, double fundUtilised,
            double financialPct, double completionPct, long inspections, Double avgScore) {}

    public record Summary(long works, long activities, long completedActivities, long completedWorks,
            double fundApproved, double fundUtilised, double financialPct, double physicalPct, double completionPct,
            long inspections, Double avgScore) {}

    /** Same dimension, one series per compared activity. */
    public record Series(String name, List<Row> rows) {}

    public record Compare(String dimension, List<String> categories, List<Series> series) {}

    /** split: rows of groupBy broken down by a second dimension (one series per value), null unless splitBy is given. */
    public record Result(String groupBy, Summary summary, List<Row> rows, Compare compare, Map<String, List<String>> facets,
            Compare split) {}

    // ---- multi-year work completion tracker -------------------------------------------------------

    public record YearPart(String finYear, Long workId, String workCode, String workType, int activities, int completed) {}

    public record TrackedWork(String key, String workCode, List<String> workCodes, String stateName, String divisionName,
            String heading, String subActivity, List<String> years, int totalActivities, int completedActivities,
            double completionPct, double physicalPct, double fundApproved, double fundUtilised, String status,
            List<YearPart> parts, List<String> pendingActivities) {}

    public record TrackerSummary(long works, long complete, long inProgress, long notStarted, long multiYear,
            double avgCompletionPct) {}

    public record TrackerResult(TrackerSummary summary, List<TrackedWork> items, long total, int page, int size,
            List<Row> byYear) {}
}
