package in.gov.campa.monitoring.controller;

import org.springframework.http.ResponseEntity;
import in.gov.campa.monitoring.dto.ApiResponse;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import in.gov.campa.monitoring.dto.LogFrameDto;
import in.gov.campa.monitoring.dto.LogFrameMetaDto;
import in.gov.campa.monitoring.dto.LogFrameRequest;
import in.gov.campa.monitoring.dto.PublishRequest;
import in.gov.campa.monitoring.security.CurrentUser;
import in.gov.campa.monitoring.service.LogFrameService;

/** REST controller for LogFrame operations. */
@RestController
@RequestMapping("/api/logframes")
public class LogFrameController {
    private static final Logger log = LoggerFactory.getLogger(LogFrameController.class);

    private final LogFrameService service;
    private final CurrentUser current;
    /** Creates the LogFrame controller and initializes its dependencies. */

    public LogFrameController(LogFrameService service, CurrentUser current) {
        log.debug("Initializing LogFrameController");
        this.service = service;
        this.current = current;
    }

    /** Handles the list operation. */
    @GetMapping
    public ResponseEntity<ApiResponse<List<LogFrameDto>>> list() {
        try {
            log.info("Fetching logframe list");
            try {
                current.get();
                List<LogFrameDto> result = service.list();
                log.debug("Fetched {} logframes", result.size());
                return ApiResponse.ok(result);
            } catch (RuntimeException e) {
                log.error("Failed to fetch logframe list", e);
                throw e;
            }
        } catch (Exception ex) {
            return ApiResponse.fail("LogFrameController.list", ex);
        }
    }

    /** Handles the meta operation. */
    @GetMapping("/meta")
    public ResponseEntity<ApiResponse<LogFrameMetaDto>> meta() {
        try {
            log.info("Fetching logframe metadata");
            try {
                current.get();
                LogFrameMetaDto result = service.meta();
                log.debug("Fetched logframe metadata");
                return ApiResponse.ok(result);
            } catch (RuntimeException e) {
                log.error("Failed to fetch logframe metadata", e);
                throw e;
            }
        } catch (Exception ex) {
            return ApiResponse.fail("LogFrameController.meta", ex);
        }
    }

    /** Handles the get operation. */
    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<LogFrameDto>> get(@PathVariable Long id) {
        try {
            log.info("Fetching logframe id={}", id);
            try {
                current.get();
                LogFrameDto result = service.get(id);
                log.debug("Fetched logframe id={}", id);
                return ApiResponse.ok(result);
            } catch (RuntimeException e) {
                log.error("Failed to fetch logframe id={}", id, e);
                throw e;
            }
        } catch (Exception ex) {
            return ApiResponse.fail("LogFrameController.get", ex);
        }
    }

    /** Handles the create operation. */
    @PostMapping
    public ResponseEntity<ApiResponse<LogFrameDto>> create(@Valid @RequestBody LogFrameRequest req) {
        try {
            log.info("Creating logframe name={}", req.name());
            try {
                LogFrameDto result = service.create(current.get(), req);
                log.debug("Created logframe id={}", result.id());
                return ApiResponse.ok(result);
            } catch (RuntimeException e) {
                log.error("Failed to create logframe name={}", req.name(), e);
                throw e;
            }
        } catch (Exception ex) {
            return ApiResponse.fail("LogFrameController.create", ex);
        }
    }

    /** Handles the update operation. */
    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<LogFrameDto>> update(@PathVariable Long id, @Valid @RequestBody LogFrameRequest req) {
        try {
            log.info("Updating logframe id={}", id);
            try {
                LogFrameDto result = service.update(current.get(), id, req);
                log.debug("Updated logframe id={}", id);
                return ApiResponse.ok(result);
            } catch (RuntimeException e) {
                log.error("Failed to update logframe id={}", id, e);
                throw e;
            }
        } catch (Exception ex) {
            return ApiResponse.fail("LogFrameController.update", ex);
        }
    }

    /** Handles the delete operation. */
    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        try {
            log.info("Deleting logframe id={}", id);
            try {
                service.delete(current.get(), id);
                log.debug("Deleted logframe id={}", id);
            } catch (RuntimeException e) {
                log.error("Failed to delete logframe id={}", id, e);
                throw e;
            }
            return ApiResponse.ok(null);
        } catch (Exception ex) {
            return ApiResponse.fail("LogFrameController.delete", ex);
        }
    }

    /** Handles the preview operation. */
    @GetMapping("/{id}/preview")
    public ResponseEntity<ApiResponse<JsonNode>> preview(@PathVariable Long id) {
        try {
            log.info("Generating logframe preview id={}", id);
            try {
                current.get();
                JsonNode result = service.preview(id);
                log.debug("Generated logframe preview id={}", id);
                return ApiResponse.ok(result);
            } catch (RuntimeException e) {
                log.error("Failed to generate logframe preview id={}", id, e);
                throw e;
            }
        } catch (Exception ex) {
            return ApiResponse.fail("LogFrameController.preview", ex);
        }
    }

    public record DraftPreview(String name, JsonNode definition) {}

    /** Handles the preview draft operation. */
    @PostMapping("/preview")
    public ResponseEntity<ApiResponse<JsonNode>> previewDraft(@RequestBody DraftPreview req) {
        try {
            log.info("Generating draft logframe preview name={}", req.name());
            try {
                current.get();
                JsonNode result = service.previewDraft(req.definition(), req.name());
                log.debug("Generated draft logframe preview name={}", req.name());
                return ApiResponse.ok(result);
            } catch (RuntimeException e) {
                log.error("Failed to generate draft logframe preview name={}", req.name(), e);
                throw e;
            }
        } catch (Exception ex) {
            return ApiResponse.fail("LogFrameController.previewDraft", ex);
        }
    }

    /** Handles the publish operation. */
    @PostMapping("/{id}/publish")
    public ResponseEntity<ApiResponse<LogFrameDto>> publish(@PathVariable Long id, @RequestBody(required = false) PublishRequest req) {
        try {
            log.info("Publishing logframe id={} activityId={}", id, req == null ? null : req.activityId());
            try {
                LogFrameDto result = service.publish(current.get(), id, req == null ? null : req.activityId());
                log.debug("Published logframe id={}", id);
                return ApiResponse.ok(result);
            } catch (RuntimeException e) {
                log.error("Failed to publish logframe id={}", id, e);
                throw e;
            }
        } catch (Exception ex) {
            return ApiResponse.fail("LogFrameController.publish", ex);
        }
    }

    /** Handles the seed operation. */
    @PostMapping("/seed")
    public ResponseEntity<ApiResponse<Map<String, Integer>>> seed() {
        try {
            log.info("Seeding logframes");
            try {
                var u = current.get();
                if (!u.getRole().isNational()) {
                    throw in.gov.campa.monitoring.exception.ApiException.forbidden("National only");
                }
                Map<String, Integer> result = Map.of("created", service.seed());
                log.debug("Seeded {} logframes", result.get("created"));
                return ApiResponse.ok(result);
            } catch (RuntimeException e) {
                log.error("Failed to seed logframes", e);
                throw e;
            }
        } catch (Exception ex) {
            return ApiResponse.fail("LogFrameController.seed", ex);
        }
    }
}
