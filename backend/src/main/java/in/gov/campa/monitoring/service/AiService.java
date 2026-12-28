package in.gov.campa.monitoring.service;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.Inspection;

/**
 * AI features. Uses an LLM when AI_BASE_URL is configured; every method has a deterministic, rule-based fallback
 * so the portal works fully offline / on NIC infrastructure without external AI.
 */
public interface AiService {

    record ChatTurn(String role, String content) {
    }

    boolean llmEnabled();

    JsonNode refineForm(JsonNode base, String prompt);

    String inspectionSummary(Inspection i, JsonNode schema, JsonNode answers, ScoringService.Result r);

    String chat(AppUser user, String message, List<ChatTurn> history, String statsContext);
}
