package in.gov.campa.monitoring.service;

import com.fasterxml.jackson.databind.JsonNode;

public interface ActivityService {

    record SyncResult(boolean apiReachable, int created, int total, String message) {
    }

    /**
     * Log frame library from the M&E framework (Table 9).
     */
    JsonNode logframes();

    /**
     * Find the log frame that best matches an activity name (keyword match).
     */
    JsonNode matchLogframe(String activityName, String groupName);

    int seedFromLogframes();

    /**
     * Pull activity / sub-activity list from the CAMPA progress API. When the API is unavailable,
     * activities from the M&E framework log frames are used instead.
     */
    SyncResult syncFromCampa(String finYear);
}
