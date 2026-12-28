package in.gov.campa.monitoring.serviceImpl.apo;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Single clock / timestamp conversion for the APO engine. Values are truncated to microseconds (the column precision)
 * so a stored time never rounds above the instant later compared with it, and raw-JDBC timestamps are written in the same
 * zone Hibernate uses ({@code hibernate.jdbc.time_zone}); otherwise lease / due-time comparisons between JPA-written and
 * JDBC-written columns would drift by the server's UTC offset.
 */
@Component
public class ApoTime {
    private static volatile ZoneId zone = ZoneId.systemDefault();

    public ApoTime(Environment env) {
        String z = env.getProperty("spring.jpa.properties.hibernate.jdbc.time_zone");
        if (z != null && !z.isBlank()) zone = ZoneId.of(z.trim());
    }

    public static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    /** JDBC parameter for an instant, consistent with Hibernate's conversion. */
    public static Timestamp ts(Instant instant) {
        return instant == null ? null : Timestamp.valueOf(LocalDateTime.ofInstant(instant.truncatedTo(ChronoUnit.MICROS), zone));
    }

    public static Timestamp nowTs() {
        return ts(now());
    }
}
