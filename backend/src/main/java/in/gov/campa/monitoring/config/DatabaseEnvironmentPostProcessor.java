package in.gov.campa.monitoring.config;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;

import org.apache.commons.logging.Log;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.boot.logging.DeferredLogFactory;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * MySQL 8 is the only supported database. Makes sure the MySQL Hibernate dialect is always set, so a wrong password /
 * host is reported as the real JDBC error (Access denied, Communications link failure ...) instead of "Unable to
 * determine Dialect without JDBC metadata" in Tomcat's catalina log. Also logs which database the app is using
 * (password never logged) and warns when the JDBC URL is not a MySQL URL.
 */
public class DatabaseEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {
    public static final String DIALECT = "spring.jpa.database-platform";
    public static final String MYSQL_DIALECT = "org.hibernate.dialect.MySQLDialect";

    private final Log log;

    public DatabaseEnvironmentPostProcessor(DeferredLogFactory logs) {
        this.log = logs.getLog(DatabaseEnvironmentPostProcessor.class);
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment env, SpringApplication app) {
        String url = env.getProperty("spring.datasource.url", "");
        String dialect = env.getProperty(DIALECT);
        if (dialect == null || dialect.isBlank()) {
            dialect = MYSQL_DIALECT;
            env.getPropertySources().addLast(new MapPropertySource("campaDialect", Map.of(DIALECT, dialect)));
        }
        if (!isMySql(url))
            log.warn("spring.datasource.url is not a MySQL JDBC URL - only MySQL 8 is supported: " + url);
        String pwd = env.getProperty("spring.datasource.password", "");
        log.info(String.format("Database: url=%s user=%s password=%s profiles=%s dialect=%s ddl-auto=%s", url,
                env.getProperty("spring.datasource.username", ""), pwd.isEmpty() ? "<EMPTY>" : "<set>",
                Arrays.toString(env.getActiveProfiles()), dialect, env.getProperty("spring.jpa.hibernate.ddl-auto")));
        if (pwd.isEmpty())
            log.warn("DB_PASSWORD is empty - set it in the Tomcat context XML (conf/Catalina/localhost/<war-name>.xml)");
    }

    public static boolean isMySql(String url) {
        return url != null && url.toLowerCase(Locale.ROOT).startsWith("jdbc:mysql:");
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
