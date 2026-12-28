package in.gov.campa.monitoring.dto;

import java.time.Instant;

import com.fasterxml.jackson.databind.JsonNode;

/** Log frame with its designer definition ({@code definition} is null in list responses). */
public record LogFrameDto(
        Long id,
        String code,
        String name,
        String category,
        String description,
        String status,
        int version,
        Integer publishedVersion,
        boolean dirty,
        Long formTemplateId,
        Long activityId,
        int sectionCount,
        int indicatorCount,
        int fieldCount,
        /** CAMPA activities (heading -> sub-activity -> work type -> activity) monitored with this log frame. */
        long linkedActivityCount,
        String updatedByName,
        Instant updatedAt,
        JsonNode definition) {
}
