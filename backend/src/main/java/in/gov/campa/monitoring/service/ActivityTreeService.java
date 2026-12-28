package in.gov.campa.monitoring.service;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;

import in.gov.campa.monitoring.dto.BindRequest;
import in.gov.campa.monitoring.dto.CampaActivityDto;
import in.gov.campa.monitoring.dto.HeadingDto;
import in.gov.campa.monitoring.dto.SyncResultDto;
import in.gov.campa.monitoring.dto.WorkTypeDto;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.CampaActivity;

/**
 * CAMPA activity tree from PARIVESH: heading (Section 6(a), Rule 5(2) ...) -> sub-activity (Compensatory Afforestation ...)
 * -> work type (Pre-plantation ...) -> activity (Fencing ...). National binds a log frame to each activity; that log frame's
 * published form is what field teams fill when the activity is monitored.
 */
public interface ActivityTreeService {

    List<HeadingDto> headings();

    List<HeadingDto> subActivities(Long headingId);

    /**
     * Work types having activities under the sub-activity (all work types when {@code subActivityId} is null).
     */
    List<WorkTypeDto> workTypes(Long subActivityId);

    List<CampaActivityDto> activities(Long headingId, Long subActivityId, Integer workTypeId, Long logframeId, String q);

    Optional<CampaActivityDto> activity(Long id);

    /**
     * id -> "Sub-activity > Work type > Activity" for many activities in one query.
     */
    Map<Long, String> paths(Collection<Long> ids);

    List<CampaActivityDto> bind(AppUser actor, BindRequest r);

    /**
     * activity id -> log frame to use for it: its own mapping, else the log frame National mapped to an activity with
     * the same name (same work type preferred). A log-frame form built once for an activity applies to that activity in
     * every sub-activity path and every package. Activities without any applicable log frame are absent.
     */
    Map<Long, Long> effectiveLogframes();

    /**
     * Links a log frame to every activity whose name matches (used by the reference-data seeder).
     */
    int bindByName(Long logframeId, Set<String> names, Long subActivityId);

    /**
     * Same as {@link #bindByName} but also takes over activities currently linked to one of {@code replaceable}
     * (e.g. a superseded combined seed log frame). Activities linked to any other log frame are left alone.
     */
    int bindByName(Long logframeId, Set<String> names, Long subActivityId, Set<Long> replaceable);

    /**
     * Finds the CAMPA activity for an APO work activity name: exact (normalised) name under the work's sub-activity and
     * work type, then any work type of the sub-activity, then the closest token overlap.
     */
    Optional<CampaActivity> resolve(Long subActivityId, Integer workTypeId, String activityName);

    List<CampaActivity> ofSubActivity(Long subActivityId);

    /**
     * {@link #resolve} against an already loaded list of the sub-activity's activities.
     */
    Optional<CampaActivity> match(List<CampaActivity> sub, Integer workTypeId, String activityName);

    /**
     * Loads the bundled snapshot {workTypes[], headings[], subActivities[], activities[]} (PARIVESH field names).
     */
    int seed(JsonNode tree);

    long activityCount();

    /**
     * Re-crawls the whole tree from PARIVESH (5 headings x sub-activities x 5 work types, fetched in parallel).
     */
    SyncResultDto sync();

    List<CampaActivityDto> dtos(Collection<CampaActivity> list);
}
