package in.gov.campa.monitoring.serviceImpl;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import in.gov.campa.monitoring.config.AppProperties;

/**
 * Client for the Bhashini website-translation API
 * ({@code POST /v2/translate-text}, body {@code {sourceLanguage, targetLanguage, textData[]}},
 * response {@code [{source, target}]}). Bhashini authorises the call by the registered site
 * origin, so the configured portal origin is sent as Origin/Referer.
 */
@Component
public class BhashiniClient {
    private static final Logger log = LoggerFactory.getLogger(BhashiniClient.class);

    private final AppProperties.Bhashini cfg;
    private final ObjectMapper mapper;
    private final HttpClient http;

    public BhashiniClient(AppProperties props, ObjectMapper mapper) {
        this.cfg = props.bhashini();
        this.mapper = mapper;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    public boolean enabled() {
        return cfg != null && cfg.enabled() && cfg.url() != null && !cfg.url().isBlank();
    }

    /**
     * Translates one batch from English. Returns the translations in input order; throws when
     * Bhashini rejects the request so the caller can fall back to the source text.
     */
    public List<String> translate(String targetLanguage, List<String> texts) throws Exception {
        String body = mapper.writeValueAsString(Map.of(
                "sourceLanguage", "en",
                "targetLanguage", targetLanguage,
                "textData", texts));
        String origin = origin();
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(cfg.url()))
                .timeout(Duration.ofSeconds(cfg.timeoutSeconds() > 0 ? cfg.timeoutSeconds() : 20))
                .header("Content-Type", "application/json")
                .header("X-Utility-Version", "v3")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        if (origin != null) req.header("Origin", origin).header("Referer", origin + "/");
        HttpResponse<String> res = http.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() != 200) {
            throw new IllegalStateException("Bhashini " + res.statusCode() + ": " + abbreviate(res.body()));
        }
        JsonNode root = mapper.readTree(res.body());
        if (!root.isArray()) throw new IllegalStateException("Unexpected Bhashini response: " + abbreviate(res.body()));

        Map<String, String> bySource = new HashMap<>();
        for (JsonNode n : root) {
            if (n.hasNonNull("source") && n.hasNonNull("target")) bySource.put(n.get("source").asText(), n.get("target").asText());
        }
        boolean aligned = root.size() == texts.size();
        return java.util.stream.IntStream.range(0, texts.size()).mapToObj(i -> {
            String src = texts.get(i);
            if (bySource.containsKey(src)) return bySource.get(src);
            JsonNode n = aligned ? root.get(i) : null;
            return n != null && n.hasNonNull("target") ? n.get("target").asText() : null;
        }).toList();
    }

    private String origin() {
        String o = cfg.origin();
        if (o == null || o.isBlank()) return null;
        try {
            URI u = URI.create(o.trim());
            return u.getScheme() + "://" + u.getAuthority();
        } catch (IllegalArgumentException e) {
            log.warn("Invalid app.bhashini.origin '{}'", o);
            return null;
        }
    }

    private static String abbreviate(String s) {
        return s == null ? "" : s.length() > 300 ? s.substring(0, 300) + "..." : s;
    }
}
