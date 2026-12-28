package in.gov.campa.monitoring.service;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import in.gov.campa.monitoring.dto.SiteActivityDto;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.jpa.PackageSite;
import in.gov.campa.monitoring.jpa.PackageSiteActivity;

/**
 * Activity-wise monitoring of a site: every APO activity of the work gets its own row, resolved to the CAMPA master
 * activity (sub-activity + work type + name) and the log frame linked to it. Site status rolls up from the rows.
 */
public interface SiteActivityService {

    /**
     * Creates the activity rows for sites that have none yet. Sites already monitored with a single whole-work form
     * (legacy) are left as they are.
     */
    Map<Long, List<PackageSiteActivity>> ensure(List<PackageSite> sites);

    Map<Long, List<PackageSiteActivity>> load(Collection<Long> siteIds);

    /**
     * Published form for the activity's log frame, re-read at open time so a log frame linked after selection is used.
     * Returns null when no published log frame is linked (the work-level form is used instead).
     */
    Long formFor(PackageSiteActivity r);

    /**
     * Pulls inspection status into the activity rows and rolls them up into the site status.
     */
    void refresh(PackageSite s, List<PackageSiteActivity> list, Map<Long, Inspection> byId);

    List<Long> inspectionIds(Collection<List<PackageSiteActivity>> all);

    /**
     * Activity DTOs for many sites; {@code paths} comes from {@link #paths(Collection)} (one lookup per package).
     */
    Map<Long, String> paths(Collection<List<PackageSiteActivity>> all);

    List<SiteActivityDto> dtos(List<PackageSiteActivity> list, Map<Long, String> paths, Map<Long, Approval> approvals);

    /** Inspection form status and its approver. */
    record Approval(String status, Long approverId) {}

    /** Approval info of the activity forms of many sites (batched). */
    Map<Long, Approval> approvals(Collection<List<PackageSiteActivity>> all);
}
