package in.gov.campa.monitoring.dto;

import java.time.Instant;
import java.util.List;

public record SiteDto(
        Long id,
        Long workId,
        String workCode,
        String divisionName,
        String logframeCode,
        String activityName,
        String workTypeName,
        Double latitude,
        Double longitude,
        String stratum,
        String status,
        String syncStatus,
        String evidenceStatus,
        String evidenceReason,
        String unableReason,
        Long inspectionId,
        Instant completedAt,
        String updatedByName,
        /** APO activities of the work, each monitored with its own log frame form (empty for single-form legacy sites). */
        List<SiteActivityDto> activities,
        Long assignedToId,
        String assignedToName) {
}
