package in.gov.campa.monitoring.security;

import java.time.Duration;
import java.util.Iterator;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import in.gov.campa.monitoring.config.AppProperties;
import in.gov.campa.monitoring.exception.ApiException;

/**
 * Calls the PARIVESH integration login API:
 * POST {loginUrl}?secretKey=... with {"username","password"}.
 * Response envelope: {"data": ..., "message": ..., "error": ..., "status": "200"}.
 */
@Component
public class PariveshClient {
    private static final Logger log = LoggerFactory.getLogger(PariveshClient.class);

    private final AppProperties.Parivesh cfg;
    private final ObjectMapper mapper;
    private final RestClient http;

    public PariveshClient(AppProperties props, ObjectMapper mapper) {
        this.cfg = props.parivesh();
        this.mapper = mapper;
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(Duration.ofSeconds(15));
        f.setReadTimeout(Duration.ofSeconds(30));
        this.http = RestClient.builder().requestFactory(f).build();
    }

    public record PariveshProfile(String username, String fullName, String email, String mobile, String designation,
            String roleName, String stateName, String divisionName, String token) {}

    public PariveshProfile login(String username, String password) {
        if (cfg.secretKey() == null || cfg.secretKey().isBlank())
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "PARIVESH login is not configured. Set PARIVESH_SECRET_KEY on the server.");
        String url = UriComponentsBuilder.fromUriString(cfg.loginUrl())
                .queryParam("secretKey", cfg.secretKey()).toUriString();
        JsonNode root = null;
        String status = "";
        JsonNode data = null;
        boolean ok = false;
        // PARIVESH's internal auth server intermittently times out (status 500) - retry those a few times.
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            String body;
            try {
                body = http.post().uri(url).contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of("username", username, "password", password))
                        .retrieve().body(String.class);
            } catch (RestClientResponseException e) {
                body = e.getResponseBodyAsString();
            } catch (Exception e) {
                log.warn("PARIVESH unreachable (attempt {}): {}", attempt, e.getMessage());
                if (attempt < MAX_ATTEMPTS) { pause(attempt); continue; }
                throw new ApiException(HttpStatus.BAD_GATEWAY, "PARIVESH server is not reachable. Try again later.");
            }
            try {
                root = mapper.readTree(body == null ? "{}" : body);
            } catch (Exception e) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "Unexpected response from PARIVESH");
            }
            status = root.path("status").asText("");
            data = root.path("data");
            ok = (status.isEmpty() || status.startsWith("2")) && !data.isMissingNode() && !data.isNull()
                    && !(data.isTextual() && data.asText().isBlank());
            if (ok || !status.startsWith("5") || attempt == MAX_ATTEMPTS) break;
            log.warn("PARIVESH server error (attempt {}): {} - retrying", attempt, root.path("error").asText(""));
            pause(attempt);
        }
        if (!ok) {
            String err = root.path("error").asText("");
            String detail = root.path("message").asText("");
            if (detail.isBlank()) detail = err;
            log.warn("PARIVESH login rejected for {}: status={}, error={}, message={}", username, status, err,
                    root.path("message").asText(""));
            if (status.startsWith("5"))
                throw new ApiException(HttpStatus.BAD_GATEWAY,
                        "PARIVESH server is temporarily unavailable. Please try again in a moment.");
            String msg = err.contains("Invalid login credentials") ? "Invalid PARIVESH username or password"
                    : detail.isBlank() ? "PARIVESH login failed" : "PARIVESH login failed: " + detail;
            throw new ApiException(HttpStatus.UNAUTHORIZED, msg);
        }
        String token = data.isTextual() ? data.asText()
                : first(data, "token", "accessToken", "access_token", "jwt", "authToken");
        JsonNode user = data.isObject() && data.has("user") ? data.get("user") : data;
        if (user.isObject()) {
            var names = new java.util.ArrayList<String>();
            user.fieldNames().forEachRemaining(names::add);
            log.info("PARIVESH login ok for {} - profile fields {}, role {}", username, names,
                    first(user, "role", "roleName", "role_name", "userRole", "roles"));
        } else {
            log.info("PARIVESH login ok for {} - response carries only a token (no profile / role)", username);
        }
        return new PariveshProfile(
                firstOr(user, username, "username", "userName", "email", "emailId", "loginId"),
                firstOr(user, username, "name", "fullName", "full_name", "userFullName", "displayName", "firstName"),
                firstOr(user, username.contains("@") ? username : null, "email", "emailId", "email_id"),
                first(user, "mobile", "mobileNo", "mobile_no", "phone"),
                first(user, "designation", "designationName"),
                first(user, "role", "roleName", "role_name", "userRole", "roles"),
                first(user, "state", "stateName", "state_name"),
                first(user, "division", "divisionName", "division_name", "district"),
                token);
    }

    private static final int MAX_ATTEMPTS = 4;

    private static void pause(int attempt) {
        try {
            Thread.sleep(700L * attempt);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String firstOr(JsonNode n, String fallback, String... keys) {
        String v = first(n, keys);
        return v == null ? fallback : v;
    }

    private static String first(JsonNode n, String... keys) {
        if (n == null || !n.isObject()) return null;
        for (String k : keys) {
            Iterator<String> it = n.fieldNames();
            while (it.hasNext()) {
                String f = it.next();
                if (f.equalsIgnoreCase(k)) {
                    JsonNode v = n.get(f);
                    if (v.isArray() && !v.isEmpty()) v = v.get(0);
                    if (v.isObject()) v = v.has("name") ? v.get("name") : v.elements().next();
                    if (v != null && !v.isNull() && !v.asText().isBlank()) return v.asText();
                }
            }
        }
        return null;
    }
}
