package in.gov.campa.monitoring.dto;

/** Leaf APO activity with its full path and the log frame (form) bound to it. */
public record CampaActivityDto(
        Long id,
        Long activityId,
        Long headingId,
        String headingName,
        Long subActivityId,
        String subActivityName,
        Integer workTypeId,
        String workTypeName,
        String name,
        Integer category,
        String unitName,
        Long logframeId,
        String logframeCode,
        String logframeName,
        Long formTemplateId,
        boolean formPublished) {
}

