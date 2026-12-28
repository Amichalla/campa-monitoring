package in.gov.campa.monitoring.service;

import java.util.List;

import in.gov.campa.monitoring.dto.AnalyticsDtos.Query;
import in.gov.campa.monitoring.dto.AnalyticsDtos.Result;
import in.gov.campa.monitoring.dto.AnalyticsDtos.TrackerResult;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.CampaWork;

/**
 * Activity-wise analytics over APO works (PARIVESH progress data) and TPM&E inspections, plus the multi-year
 * work-completion tracker. A work is 100% complete only when every activity of the work - across all the
 * financial years in which it appears - has its approved physical target carried out.
 */
public interface AnalyticsService {

    /**
     * One APO activity row of a work.
     */
    record Item(CampaWork work, String name, String description, double approved, double carried, double fundApproved, double fundUtilised, boolean complete, List<String> kmls) {
    }

    Result activities(AppUser me, Query q, String groupBy);

    /**
     * @param splitBy optional second dimension: each row of {@code groupBy} is broken down into one series per value
     *                of {@code splitBy} (stacked / multi-series charts), returned in {@link Result#split()}.
     */
    Result activities(AppUser me, Query q, String groupBy, String splitBy);

    TrackerResult tracker(AppUser me, Query q, String status, String search, int page, int size);

    /**
     * Groups APO rows that belong to the same physical work across financial years: identical work code, or the
     * same KML boundary of the same sub-activity in the same division appearing in different years.
     */
    List<List<CampaWork>> link(List<CampaWork> ws);

    /**
     * Works visible to the user, narrowed by the location filters (other filters are applied in memory).
     */
    List<CampaWork> load(AppUser me, Query q);

    /**
     * Activity rows of a work; a work without APO activity detail counts as one activity of its own.
     */
    List<Item> items(CampaWork w);
}
