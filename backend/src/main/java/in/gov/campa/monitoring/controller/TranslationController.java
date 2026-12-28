package in.gov.campa.monitoring.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import in.gov.campa.monitoring.dto.ApiResponse;
import in.gov.campa.monitoring.service.TranslationService;
import in.gov.campa.monitoring.service.TranslationService.Language;
import in.gov.campa.monitoring.service.TranslationService.TranslateRequest;
import in.gov.campa.monitoring.service.TranslationService.TranslateResult;

/** Bhashini-backed translation used by the portal's language selector (public: also used on the login page). */
@RestController
@RequestMapping("/api/i18n")
public class TranslationController {
    private final TranslationService translation;

    public TranslationController(TranslationService translation) {
        this.translation = translation;
    }

    /** Lists the languages offered in the language selector. */
    @GetMapping("/languages")
    public ResponseEntity<ApiResponse<List<Language>>> languages() {
        try {
            return ApiResponse.ok(translation.languages());
        } catch (Exception ex) {
            return ApiResponse.fail("TranslationController.languages", ex);
        }
    }

    /** Translates a batch of English texts into the target language. */
    @PostMapping("/translate")
    public ResponseEntity<ApiResponse<TranslateResult>> translate(@RequestBody TranslateRequest request) {
        try {
            return ApiResponse.ok(translation.translate(request));
        } catch (Exception ex) {
            return ApiResponse.fail("TranslationController.translate", ex);
        }
    }
}
