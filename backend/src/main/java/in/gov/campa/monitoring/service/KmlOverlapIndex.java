package in.gov.campa.monitoring.service;

import java.time.Instant;
import java.util.List;

import in.gov.campa.monitoring.jpa.AppUser;

/**
 * All-pairs overlap index of the indexed KML boundaries (STR-tree + JTS intersection), rebuilt whenever a KML is
 * added or re-downloaded. Feeds the activity-wise "KML overlaps" report for National / State / DFO.
 */
public interface KmlOverlapIndex {

    record Option(String id, String name, long kmls) {
    }

    record ActivityRow(String activity, long kmls, long overlapping, long sameBoundary, long partial, long containsOrWithin, long pairs, long crossActivity, double overlapHa, double overlappingPct) {
    }

    record Summary(long kmls, long overlapping, long pairs, double overlapHa, long sameBoundary, List<ActivityRow> activities, List<Option> states, List<Option> divisions, List<String> finYears, Instant builtAt, long buildMs) {
    }

    record With(String uuid, String name, String activityName, String workCode, Long workId, String finYear, String divisionName, String kind, double overlapHa, double pctOfThis, double pctOfOther, boolean sameWork, boolean sameYear) {
    }

    record Row(String uuid, String name, Long workId, String workCode, String finYear, String stateName, String divisionName, String activityName, Double areaHa, int overlaps, double overlapHa, double maxPct, List<String> kinds, List<With> with) {
    }

    record Rows(String activity, long total, List<Row> items) {
    }

    /**
     * Filters + the caller's role scope. {@code otherWorksOnly} skips overlaps between activities of the same APO work
     * (the same site KML is normally uploaded for each of its activities) and keeps only clashes with other works.
     */
    record Scope(Integer stateId, Long divId, String finYear, boolean otherWorksOnly) {
    }

    Summary summary(AppUser me, Scope s);

    /**
     * KMLs of one activity (blank = all) in scope that overlap another boundary, worst first.
     */
    Rows list(AppUser me, Scope s, String activity, String kind);
}
