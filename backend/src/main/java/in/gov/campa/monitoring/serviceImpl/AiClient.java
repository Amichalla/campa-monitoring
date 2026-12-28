package in.gov.campa.monitoring.serviceImpl;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import in.gov.campa.monitoring.config.AppProperties;

/**
 * Minimal REST client for OpenAI-compatible {@code /chat/completions} endpoints,
 * including OpenAI, Azure OpenAI, Ollama, and vLLM.
 */
@Component
public class AiClient {
    private static final Logger log = LoggerFactory.getLogger(AiClient.class);
    private final AppProperties.Ai cfg;
    private final RestClient http;

    /**
     * Creates an AI client with the configured endpoint and HTTP timeouts.
     *
     * @param props application properties containing the AI configuration
     */
    public AiClient(AppProperties props) {
        this.cfg = props.ai();
        var rf = new SimpleClientHttpRequestFactory();
        rf.setConnectTimeout(10_000);
        rf.setReadTimeout(60_000);
        this.http = RestClient.builder().requestFactory(rf).build();
    }

    /**
     * Checks whether AI integration is configured and enabled.
     *
     * @return {@code true} when AI requests can be made
     */
    public boolean enabled() {
        return cfg != null && cfg.enabled();
    }

    /**
     * Sends a chat-completion request and returns the assistant response text.
     *
     * @param messages ordered chat messages in role/content form
     * @param temperature sampling temperature for the completion
     * @param json whether to request a JSON-object response format
     * @return the assistant text, or {@code null} if AI is disabled or the call fails
     */
    public String complete(List<Map<String, String>> messages, double temperature, boolean json) {
        if (!enabled()) return null;
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            if (cfg.model() != null && !cfg.model().isBlank()) body.put("model", cfg.model());
            body.put("messages", messages);
            body.put("temperature", temperature);
            if (json) body.put("response_format", Map.of("type", "json_object"));
            String base = cfg.baseUrl().replaceAll("/+$", "");
            String url = base.contains("/chat/completions") ? base : base + "/chat/completions";
            var req = http.post().uri(url).contentType(MediaType.APPLICATION_JSON);
            if (cfg.apiKey() != null && !cfg.apiKey().isBlank()) {
                req = req.header("Authorization", "Bearer " + cfg.apiKey()).header("api-key", cfg.apiKey());
            }
            JsonNode res = req.body(body).retrieve().body(JsonNode.class);
            if (res == null) return null;
            String text = res.path("choices").path(0).path("message").path("content").asText(null);
            return text == null || text.isBlank() ? null : text.trim();
        } catch (Exception e) {
            log.warn("AI call failed: {}", e.getMessage());
            return null;
        }
    }
}
