package in.gov.campa.monitoring.dto;

import java.time.Instant;

/** One activity of a monitoring site with the log frame (form) used for it and its inspection status. */
public record SiteActivityDto(
        Long id,
        int seq,
        String activityName,
        String description,
        Long campaActivityId,
        String campaPath,
        Long logframeId,
        String logframeCode,
        String logframeName,
        Long inspectionId,
        String status,
        Double score,
        Instant completedAt,
        /** Status of the activity's inspection form (SUBMITTED = waiting for approval, APPROVED = shared). */
        String inspectionStatus,
        /** The one user who approves the submitted form (team lead of the ground worker). */
        Long approverId) {
}
