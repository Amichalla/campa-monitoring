package in.gov.campa.monitoring.dto;

/** Optional activity to attach the published form to (defaults to the activity with the same code). */
public record PublishRequest(Long activityId) {
}
