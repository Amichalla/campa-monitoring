package in.gov.campa.monitoring.service;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

import in.gov.campa.monitoring.dto.LogFrameDto;
import in.gov.campa.monitoring.dto.LogFrameMetaDto;
import in.gov.campa.monitoring.dto.LogFrameRequest;
import in.gov.campa.monitoring.jpa.AppUser;

/**
 * CRUD, seeding and publishing of designer log frames. Only National (CEO / National admin) may design.
 */
public interface LogFrameService {

    LogFrameMetaDto meta();

    List<LogFrameDto> list();

    LogFrameDto get(Long id);

    LogFrameDto create(AppUser actor, LogFrameRequest r);

    LogFrameDto update(AppUser actor, Long id, LogFrameRequest r);

    void delete(AppUser actor, Long id);

    JsonNode preview(Long id);

    /**
     * Preview of an unsaved definition (designer "Preview" button).
     */
    JsonNode previewDraft(JsonNode definition, String name);

    /**
     * Compiles to a FormTemplate: first publish creates the form, later publishes add a new form version.
     */
    LogFrameDto publish(AppUser actor, Long id, Long activityId);

    /**
     * Creates designer log frames from seed/logframes.json once (idempotent per code).
     */
    int seed();

    /**
     * Creates and publishes a reference log frame (system actor). Returns its id, or null when the code already exists so
     * edits / deletions made by National are never overwritten.
     */
    Long seedPublished(String code, String name, String category, String description, JsonNode def);
}
