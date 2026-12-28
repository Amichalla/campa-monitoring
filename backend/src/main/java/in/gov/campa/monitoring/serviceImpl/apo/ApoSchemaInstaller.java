package in.gov.campa.monitoring.serviceImpl.apo;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Locale;
import javax.sql.DataSource;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Adds the APO foreign keys that {@code ddl-auto=update} cannot create (the entities reference ids, not associations,
 * to keep the bulk SQL paths free of ORM graph loading). Idempotent: existing constraints are detected through JDBC
 * metadata. Runs after {@link ApoBootstrap} so the seed is in place; a failing constraint (pre-existing orphan rows) is
 * logged and skipped rather than blocking start-up. The same constraints are in db/apo/V1__apo_package_engine.sql.
 */
@Slf4j
@Component
@Order(50)
@RequiredArgsConstructor
public class ApoSchemaInstaller implements ApplicationRunner {

    public record ForeignKey(String name, String table, String column, String refTable) {}

    public static final List<ForeignKey> FOREIGN_KEYS = List.of(
            new ForeignKey("fk_sub_activity_activity", "sub_activity_master", "activity_id", "activity_master"),
            new ForeignKey("fk_sawt_sub_activity", "sub_activity_work_types", "sub_activity_id", "sub_activity_master"),
            new ForeignKey("fk_sawt_work_type", "sub_activity_work_types", "work_type_id", "work_type_master"),
            new ForeignKey("fk_placement_activity_type", "activity_type_placements", "activity_type_id", "activity_type_master"),
            new ForeignKey("fk_placement_sub_activity", "activity_type_placements", "sub_activity_id", "sub_activity_master"),
            new ForeignKey("fk_placement_work_type", "activity_type_placements", "work_type_id", "work_type_master"),
            new ForeignKey("fk_rc_group", "rule_combinations", "rule_group_id", "rule_groups"),
            new ForeignKey("fk_rc_version", "rule_combinations", "rule_version_id", "rule_versions"),
            new ForeignKey("fk_rc_retired_version", "rule_combinations", "retired_in_version_id", "rule_versions"),
            new ForeignKey("fk_rc_activity", "rule_combinations", "activity_id", "activity_master"),
            new ForeignKey("fk_rc_sub_activity", "rule_combinations", "sub_activity_id", "sub_activity_master"),
            new ForeignKey("fk_rc_work_type", "rule_combinations", "work_type_id", "work_type_master"),
            new ForeignKey("fk_rc_activity_type", "rule_combinations", "activity_type_id", "activity_type_master"),
            new ForeignKey("fk_ex_created_version", "excluded_activity_combinations", "created_in_version_id", "rule_versions"),
            new ForeignKey("fk_ex_retired_version", "excluded_activity_combinations", "retired_in_version_id", "rule_versions"),
            new ForeignKey("fk_ex_activity", "excluded_activity_combinations", "activity_id", "activity_master"),
            new ForeignKey("fk_ex_sub_activity", "excluded_activity_combinations", "sub_activity_id", "sub_activity_master"),
            new ForeignKey("fk_ex_work_type", "excluded_activity_combinations", "work_type_id", "work_type_master"),
            new ForeignKey("fk_ex_activity_type", "excluded_activity_combinations", "activity_type_id", "activity_type_master"),
            new ForeignKey("fk_policy_version", "package_year_policies", "policy_version_id", "package_policy_versions"),
            new ForeignKey("fk_pa_activity", "progress_activities", "activity_id", "activity_master"),
            new ForeignKey("fk_pa_sub_activity", "progress_activities", "sub_activity_id", "sub_activity_master"),
            new ForeignKey("fk_pa_work_type", "progress_activities", "work_type_id", "work_type_master"),
            new ForeignKey("fk_pa_activity_type", "progress_activities", "activity_type_id", "activity_type_master"),
            new ForeignKey("fk_pa_rule_combination", "progress_activities", "matched_rule_combination_id", "rule_combinations"),
            new ForeignKey("fk_pav_progress", "progress_activity_versions", "progress_activity_id", "progress_activities"),
            new ForeignKey("fk_pkg_job", "packages", "generation_job_id", "package_generation_jobs"),
            new ForeignKey("fk_pkg_rule_version", "packages", "rule_version_id", "rule_versions"),
            new ForeignKey("fk_pkg_policy_version", "packages", "policy_version_id", "package_policy_versions"),
            new ForeignKey("fk_pkga_package", "package_activities", "package_id", "packages"),
            new ForeignKey("fk_pkga_progress", "package_activities", "progress_activity_id", "progress_activities"),
            new ForeignKey("fk_pkga_rule_combination", "package_activities", "rule_combination_id", "rule_combinations"),
            new ForeignKey("fk_job_rule_version", "package_generation_jobs", "rule_version_id", "rule_versions"),
            new ForeignKey("fk_job_policy_version", "package_generation_jobs", "policy_version_id", "package_policy_versions"),
            new ForeignKey("fk_audit_job", "package_generation_audit", "job_id", "package_generation_jobs"),
            new ForeignKey("fk_audit_package", "package_generation_audit", "package_id", "packages"));

    private final DataSource dataSource;

    @Override
    public void run(ApplicationArguments args) {
        int added = 0;
        try (Connection c = dataSource.getConnection()) {
            DatabaseMetaData md = c.getMetaData();
            for (ForeignKey fk : FOREIGN_KEYS) {
                if (exists(md, c, fk)) continue;
                try (Statement st = c.createStatement()) {
                    st.execute(sql(fk));
                    added++;
                } catch (SQLException e) {
                    log.warn("APO foreign key {} not created: {}", fk.name(), e.getMessage());
                }
            }
        } catch (SQLException e) {
            log.warn("APO foreign keys not verified: {}", e.getMessage());
        }
        if (added > 0) log.info("Created {} APO foreign keys", added);
    }

    public static String sql(ForeignKey fk) {
        return "alter table " + fk.table() + " add constraint " + fk.name() + " foreign key (" + fk.column() + ") references "
                + fk.refTable() + " (id)";
    }

    private static boolean exists(DatabaseMetaData md, Connection c, ForeignKey fk) throws SQLException {
        for (String table : new String[] { fk.table(), fk.table().toUpperCase(Locale.ROOT) }) {
            try (ResultSet rs = md.getImportedKeys(c.getCatalog(), null, table)) {
                while (rs.next()) {
                    if (fk.name().equalsIgnoreCase(rs.getString("FK_NAME"))) return true;
                }
            }
        }
        return false;
    }
}
