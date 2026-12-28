package in.gov.campa.monitoring.controller;

import org.springframework.http.ResponseEntity;
import in.gov.campa.monitoring.dto.ApiResponse;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.FormTemplate;
import in.gov.campa.monitoring.repository.ActivityRepository;
import in.gov.campa.monitoring.repository.FormTemplateRepository;
import in.gov.campa.monitoring.security.CurrentUser;
import in.gov.campa.monitoring.service.AiService;
import in.gov.campa.monitoring.service.FormService;
import in.gov.campa.monitoring.serviceImpl.FormGenerator;

/** REST controller for Form operations. */
@RestController
@RequestMapping("/api/forms")
public class FormController {
    private final FormTemplateRepository forms;
    private final FormService service;
    private final FormGenerator generator;
    private final ActivityRepository activities;
    private final AiService ai;
    private final CurrentUser current;

    /**
     * Creates the form controller with form repository, service, generator, and AI dependencies.
     */
    public FormController(FormTemplateRepository forms, FormService service, FormGenerator generator,
            ActivityRepository activities, AiService ai, CurrentUser current) {
        this.forms = forms;
        this.service = service;
        this.generator = generator;
        this.activities = activities;
        this.ai = ai;
        this.current = current;
    }

    /** Handles the list operation. */
    @GetMapping
    public ResponseEntity<ApiResponse<List<FormTemplate>>> list(@RequestParam(required = false) Long activityId,
            @RequestParam(defaultValue = "false") boolean includeDrafts) {
        try {
            if (activityId == null) return ApiResponse.ok(forms.findByCurrentTrueOrderByNameAsc());
            return ApiResponse.ok(includeDrafts && service.isDesigner(current.get())
                    ? forms.findByCurrentTrueAndActivityIdOrderByNameAsc(activityId)
                    : forms.findByCurrentTrueAndPublishedTrueAndActivityIdOrderByNameAsc(activityId));
        } catch (Exception ex) {
            return ApiResponse.fail("FormController.list", ex);
        }
    }

    /** Handles the get operation. */
    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<FormTemplate>> get(@PathVariable Long id) {
        try {
            return ApiResponse.ok(service.get(id));
        } catch (Exception ex) {
            return ApiResponse.fail("FormController.get", ex);
        }
    }

    /** Handles the versions operation. */
    @GetMapping("/{id}/versions")
    public ResponseEntity<ApiResponse<List<FormTemplate>>> versions(@PathVariable Long id) {
        try {
            return ApiResponse.ok(service.versions(id));
        } catch (Exception ex) {
            return ApiResponse.fail("FormController.versions", ex);
        }
    }

    /** Handles the create operation. */
    @PostMapping
    public ResponseEntity<ApiResponse<FormTemplate>> create(@RequestBody FormService.FormRequest req) {
        try {
            return ApiResponse.ok(service.create(current.get(), req));
        } catch (Exception ex) {
            return ApiResponse.fail("FormController.create", ex);
        }
    }

    /** Handles the update operation. */
    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<FormTemplate>> update(@PathVariable Long id, @RequestBody FormService.FormRequest req) {
        try {
            return ApiResponse.ok(service.update(current.get(), id, req));
        } catch (Exception ex) {
            return ApiResponse.fail("FormController.update", ex);
        }
    }

    /** Copy an existing form as a new draft, e.g. to reuse it for another activity. */
    @PostMapping("/{id}/copy")
    public ResponseEntity<ApiResponse<FormTemplate>> copy(@PathVariable Long id, @RequestBody(required = false) Map<String, Object> body) {
        try {
            Object a = body == null ? null : body.get("activityId");
            Object n = body == null ? null : body.get("name");
            return ApiResponse.ok(service.copy(current.get(), id, a == null || a.toString().isBlank() ? null : Long.valueOf(a.toString()),
                    n == null ? null : n.toString()));
        } catch (Exception ex) {
            return ApiResponse.fail("FormController.copy", ex);
        }
    }

    /** Handles the archive operation. */
    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> archive(@PathVariable Long id) {
        try {
            service.archive(current.get(), id);
            return ApiResponse.ok(null);
        } catch (Exception ex) {
            return ApiResponse.fail("FormController.archive", ex);
        }
    }

    /** Creates and saves a log-frame based form for the activity. */
    @PostMapping("/generate/{activityId}")
    public ResponseEntity<ApiResponse<FormTemplate>> generate(@PathVariable Long activityId) {
        try {
            return ApiResponse.ok(service.generateForActivity(current.get(), activityId));
        } catch (Exception ex) {
            return ApiResponse.fail("FormController.generate", ex);
        }
    }

    /** Preview-only AI suggestion (log frame + optional LLM refinement from a free-text prompt). */
    @PostMapping("/suggest")
    public ResponseEntity<ApiResponse<JsonNode>> suggest(@RequestBody Map<String, Object> body) {
        try {
            current.get();
            Object activityId = body.get("activityId");
            String prompt = (String) body.getOrDefault("prompt", "");
            String name = prompt;
            String group = null;
            if (activityId != null) {
                var a = activities.findById(Long.valueOf(activityId.toString()))
                        .orElseThrow(() -> ApiException.notFound("Activity"));
                name = a.getName();
                group = a.getGroupName();
            }
            if (name == null || name.isBlank()) throw ApiException.badRequest("Select an activity or describe the form");
            JsonNode base = generator.generate(name, group);
            return ApiResponse.ok(ai.refineForm(base, prompt));
        } catch (Exception ex) {
            return ApiResponse.fail("FormController.suggest", ex);
        }
    }
}
