package in.gov.campa.monitoring.config;

import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * ddl-auto=update never widens an existing column, so databases created when inspection.assignment_mode was
 * VARCHAR(10) reject "TPME_PACKAGE". Widens it once on start (MySQL 8).
 */
@Component
public class InspectionSchemaFix {
    private static final Logger log = LoggerFactory.getLogger(InspectionSchemaFix.class);
    public static final int MODE_LENGTH = 20;
    public static final String ALTER_SQL = "ALTER TABLE inspection MODIFY assignment_mode VARCHAR(" + MODE_LENGTH + ")";

    private final DataSource dataSource;

    public InspectionSchemaFix(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public void widenAssignmentMode() {
        try (Connection c = dataSource.getConnection()) {
            int size = columnSize(c);
            if (size < 0 || size >= MODE_LENGTH) return;
            try (var st = c.createStatement()) {
                st.execute(ALTER_SQL);
            }
            log.info("Widened inspection.assignment_mode from {} to {} characters", size, MODE_LENGTH);
        } catch (SQLException e) {
            log.warn("Could not widen inspection.assignment_mode: {}", e.getMessage());
        }
    }

    private static int columnSize(Connection c) throws SQLException {
        var md = c.getMetaData();
        for (String table : new String[] { "inspection", "INSPECTION" })
            for (String col : new String[] { "assignment_mode", "ASSIGNMENT_MODE" })
                try (var rs = md.getColumns(c.getCatalog(), null, table, col)) {
                    if (rs.next()) return rs.getInt("COLUMN_SIZE");
                }
        return -1;
    }

}
