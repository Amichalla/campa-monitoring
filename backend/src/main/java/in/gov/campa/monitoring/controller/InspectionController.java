package in.gov.campa.monitoring.controller;

import org.springframework.http.ResponseEntity;
import in.gov.campa.monitoring.dto.ApiResponse;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import in.gov.campa.monitoring.dto.InspectionDto;
import in.gov.campa.monitoring.dto.ReviewRequest;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.security.CurrentUser;
import in.gov.campa.monitoring.service.InspectionService;
import in.gov.campa.monitoring.serviceImpl.DeviceServiceImpl;

/** REST controller for Inspection operations. */
@RestController
@RequestMapping("/api/inspections")
public class InspectionController {
    private final InspectionService service;
    private final CurrentUser current;
    private final ObjectMapper mapper;

    /**
     * Creates the inspection controller with inspection, authentication, and JSON services.
     */
    public InspectionController(InspectionService service, CurrentUser current, ObjectMapper mapper) {
        this.service = service;
        this.current = current;
        this.mapper = mapper;
    }

    /** Handles the list operation. */
    @GetMapping
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<List<InspectionDto>>> list(@RequestParam(required = false) Inspection.Status status,
            @RequestParam(required = false) Long activityId,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String q) {
        try {
            return ApiResponse.ok(service.list(current.get(), new InspectionService.Filter(status, activityId, state, q)).stream()
                    .map(i -> InspectionDto.of(i, mapper, false)).toList());
        } catch (Exception ex) {
            return ApiResponse.fail("InspectionController.list", ex);
        }
    }

    /** Handles the get operation. */
    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<InspectionDto>> get(@PathVariable Long id) {
        try {
            return ApiResponse.ok(InspectionDto.of(service.getVisible(current.get(), id), mapper, true, current.get().getRole()));
        } catch (Exception ex) {
            return ApiResponse.fail("InspectionController.get", ex);
        }
    }

    /** Handles the create operation. */
    @PostMapping
    @Transactional
    public ResponseEntity<ApiResponse<InspectionDto>> create(@RequestBody InspectionService.CreateRequest req) {
        try {
            return ApiResponse.ok(InspectionDto.of(service.create(current.get(), req), mapper, true, current.get().getRole()));
        } catch (Exception ex) {
            return ApiResponse.fail("InspectionController.create", ex);
        }
    }

    /** Logbook schema for the inspection (form + injected APO work verification section). */
    @GetMapping("/{id}/schema")
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<JsonNode>> schema(@PathVariable Long id) {
        try {
            return ApiResponse.ok(service.schemaOf(service.getVisible(current.get(), id)));
        } catch (Exception ex) {
            return ApiResponse.fail("InspectionController.schema", ex);
        }
    }

    /** Handles the save operation. */
    @PutMapping("/{id}/answers")
    @Transactional
    public ResponseEntity<ApiResponse<InspectionDto>> save(@PathVariable Long id, @RequestBody JsonNode answers,
            @RequestHeader(value = DeviceServiceImpl.HEADER, required = false) String deviceId,
            @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        try {
            return ApiResponse.ok(InspectionDto.of(service.saveAnswers(current.get(), id, answers, deviceId, userAgent), mapper, true,
                    current.get().getRole()));
        } catch (Exception ex) {
            return ApiResponse.fail("InspectionController.save", ex);
        }
    }

    /** Handles the submit operation. */
    @PostMapping("/{id}/submit")
    @Transactional
    public ResponseEntity<ApiResponse<InspectionDto>> submit(@PathVariable Long id, @RequestBody JsonNode answers,
            @RequestHeader(value = DeviceServiceImpl.HEADER, required = false) String deviceId,
            @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        try {
            return ApiResponse.ok(InspectionDto.of(service.submit(current.get(), id, answers, deviceId, userAgent), mapper, true,
                    current.get().getRole()));
        } catch (Exception ex) {
            return ApiResponse.fail("InspectionController.submit", ex);
        }
    }

    public record ReviewRequest(String action, String comment) {}

    /** Handles the review operation. */
    @PostMapping("/{id}/review")
    @Transactional
    public ResponseEntity<ApiResponse<InspectionDto>> review(@PathVariable Long id, @RequestBody ReviewRequest req) {
        try {
            return ApiResponse.ok(InspectionDto.of(service.review(current.get(), id, req.action(), req.comment()), mapper, true, current.get().getRole()));
        } catch (Exception ex) {
            return ApiResponse.fail("InspectionController.review", ex);
        }
    }

    /** Handles the summary operation. */
    @PostMapping("/{id}/ai-summary")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> summary(@PathVariable Long id) {
        try {
            var i = service.regenerateSummary(current.get(), id);
            return ApiResponse.ok(Map.of("aiSummary", i.getAiSummary(), "score", i.getScore() == null ? "" : i.getScore(),
                    "grade", i.getGrade() == null ? "" : i.getGrade()));
        } catch (Exception ex) {
            return ApiResponse.fail("InspectionController.summary", ex);
        }
    }
}
