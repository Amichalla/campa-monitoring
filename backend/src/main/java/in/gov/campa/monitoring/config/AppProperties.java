package in.gov.campa.monitoring.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
        String corsOrigins,
        String publicBaseUrl,
        String uploadDir,
        Jwt jwt,
        Bootstrap bootstrap,
        Parivesh parivesh,
        Campa campa,
        Ai ai,
        Push push,
        Bhashini bhashini) {

    public record Jwt(String secret, long ttlMinutes) {}

    /** sampleLogframes: seed the reference M&E log frames on start (off - National designs log frames from scratch). */
    public record Bootstrap(String adminUsername, String adminPassword, boolean demoUsers, boolean sampleLogframes) {}

    /** nationalUsers / stateUsers: comma separated PARIVESH usernames that always get that role. */
    public record Parivesh(String loginUrl, String secretKey, String defaultRole, String nationalUsers, String stateUsers) {}

    public record Campa(String progressUrl, String defaultFinYear) {}

    public record Ai(String baseUrl, String apiKey, String model) {
        public boolean enabled() {
            return baseUrl != null && !baseUrl.isBlank();
        }
    }

    public record Push(String publicKey, String privateKey, String subject) {}

    /**
     * Bhashini website-translation API. {@code origin} must be the portal URL registered with
     * Bhashini (localhost is accepted for development).
     */
    public record Bhashini(boolean enabled, String url, String origin, int timeoutSeconds) {}
}
