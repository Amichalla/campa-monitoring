package in.gov.campa.monitoring.service;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.FormTemplate;

public interface FormService {

    record FormRequest(Long activityId, String name, String description, JsonNode schema, Boolean published) {
    }

    FormTemplate get(Long id);

    FormTemplate create(AppUser actor, FormRequest r);

    /**
     * Saves a new version; previous versions remain attached to existing inspections.
     */
    FormTemplate update(AppUser actor, Long id, FormRequest r);

    FormTemplate generateForActivity(AppUser actor, Long activityId);

    /**
     * Copies a form (latest schema) as a new, unpublished form - optionally for another activity.
     */
    FormTemplate copy(AppUser actor, Long id, Long activityId, String name);

    void archive(AppUser actor, Long id);

    List<FormTemplate> versions(Long id);

    void validate(JsonNode schema);

    boolean isDesigner(AppUser actor);

    JsonNode schemaOf(FormTemplate f);
}
