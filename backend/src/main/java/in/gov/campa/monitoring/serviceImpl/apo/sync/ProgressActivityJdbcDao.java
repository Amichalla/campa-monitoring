package in.gov.campa.monitoring.serviceImpl.apo.sync;

import in.gov.campa.monitoring.serviceImpl.apo.ApoTime;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import in.gov.campa.monitoring.serviceImpl.apo.engine.FilterPipeline.BatchResult;
import in.gov.campa.monitoring.serviceImpl.apo.engine.ProgressRecord;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Set-based writes of matching progress records. Per batch (one transaction, caller-managed):
 * <ol>
 * <li>one indexed SELECT of (id, hash) for the batch's external ids — no per-record lookups;</li>
 * <li>changed rows are archived to progress_activity_versions with one INSERT..SELECT (package reproducibility);</li>
 * <li>new + changed rows: one JDBC batch of {@code INSERT .. ON DUPLICATE KEY UPDATE} on the unique external id, with
 * hash-guarded row_version bump (also safe if a concurrent writer inserted the row meanwhile);</li>
 * <li>unchanged rows: one UPDATE touching only the "last seen" marker.</li>
 * </ol>
 */
@Repository
@RequiredArgsConstructor
public class ProgressActivityJdbcDao {
    private final NamedParameterJdbcTemplate jdbc;

    private static final String UPSERT = """
            insert into progress_activities (external_progress_id, work_id, work_code, state_id, div_id, division_name,
              activity_id, sub_activity_id, work_type_id, activity_type_id, activity_name, original_financial_year,
              original_fy_start, work_category, matched_rule_combination_id, quantity, costing, fund_national_campa,
              utilised_fund, approved_physical_ha, activity_carried_out_ha, content_hash, row_version, source_status,
              last_seen_run_id, last_synced_at, created_at, updated_at)
            values (:ext, :work, :code, :state, :div, :divName, :a, :s, :w, :t, :name, :fy, :fyStart, :cat, :rule,
              :qty, :cost, :fund, :used, :appHa, :doneHa, :hash, 1, 'ACTIVE', :run, :now, :now, :now)
            on duplicate key update
              row_version = case when content_hash <> values(content_hash) then row_version + 1 else row_version end,
              updated_at = case when content_hash <> values(content_hash) then values(updated_at) else updated_at end,
              work_id = values(work_id), work_code = values(work_code), state_id = values(state_id), div_id = values(div_id),
              division_name = values(division_name), activity_id = values(activity_id), sub_activity_id = values(sub_activity_id),
              work_type_id = values(work_type_id), activity_type_id = values(activity_type_id), activity_name = values(activity_name),
              original_financial_year = values(original_financial_year), original_fy_start = values(original_fy_start),
              work_category = values(work_category), matched_rule_combination_id = values(matched_rule_combination_id),
              quantity = values(quantity), costing = values(costing), fund_national_campa = values(fund_national_campa),
              utilised_fund = values(utilised_fund), approved_physical_ha = values(approved_physical_ha),
              activity_carried_out_ha = values(activity_carried_out_ha), source_status = 'ACTIVE',
              last_seen_run_id = values(last_seen_run_id), last_synced_at = values(last_synced_at),
              content_hash = values(content_hash)
            """;

    private static final String ARCHIVE = """
            insert into progress_activity_versions (progress_activity_id, row_version, activity_id, sub_activity_id, work_type_id,
              activity_type_id, original_financial_year, work_category, quantity, costing, fund_national_campa, utilised_fund,
              approved_physical_ha, activity_carried_out_ha, content_hash, replaced_by_run_id, archived_at)
            select p.id, p.row_version, p.activity_id, p.sub_activity_id, p.work_type_id, p.activity_type_id,
              p.original_financial_year, p.work_category, p.quantity, p.costing, p.fund_national_campa, p.utilised_fund,
              p.approved_physical_ha, p.activity_carried_out_ha, p.content_hash, :run, :now
            from progress_activities p
            where p.id in (:ids)
              and not exists (select 1 from progress_activity_versions v where v.progress_activity_id = p.id and v.row_version = p.row_version)
            """;

    @Transactional(propagation = Propagation.MANDATORY)
    public BatchResult write(List<ProgressRecord> batch, long runId, Instant now) {
        if (batch.isEmpty()) return new BatchResult(0, 0, 0);
        Map<Long, long[]> existingIds = new HashMap<>();
        Map<Long, String> existingHash = new HashMap<>();
        List<Long> ext = batch.stream().map(ProgressRecord::externalProgressId).toList();
        jdbc.query("select id, external_progress_id, content_hash from progress_activities where external_progress_id in (:e)",
                new MapSqlParameterSource("e", ext), rs -> {
                    existingIds.put(rs.getLong(2), new long[] { rs.getLong(1) });
                    existingHash.put(rs.getLong(2), rs.getString(3));
                });
        Timestamp ts = ApoTime.ts(now);
        List<MapSqlParameterSource> upserts = new ArrayList<>();
        List<Long> changedIds = new ArrayList<>();
        List<Long> unchangedIds = new ArrayList<>();
        int inserted = 0;
        for (ProgressRecord r : batch) {
            long[] id = existingIds.get(r.externalProgressId());
            if (id == null) {
                inserted++;
                upserts.add(params(r, runId, ts));
            } else if (!r.contentHash().equals(existingHash.get(r.externalProgressId()))) {
                changedIds.add(id[0]);
                upserts.add(params(r, runId, ts));
            } else {
                unchangedIds.add(id[0]);
            }
        }
        if (!changedIds.isEmpty()) {
            jdbc.update(ARCHIVE, new MapSqlParameterSource("ids", changedIds).addValue("run", runId).addValue("now", ts));
        }
        if (!upserts.isEmpty()) jdbc.batchUpdate(UPSERT, upserts.toArray(MapSqlParameterSource[]::new));
        if (!unchangedIds.isEmpty()) {
            jdbc.update("update progress_activities set last_seen_run_id = :run, last_synced_at = :now, source_status = 'ACTIVE'"
                    + " where id in (:ids)", new MapSqlParameterSource("ids", unchangedIds).addValue("run", runId).addValue("now", ts));
        }
        return new BatchResult(inserted, changedIds.size(), unchangedIds.size());
    }

    /**
     * After a complete run, rows of the state not seen in it no longer match the active rules or vanished from PARIVESH:
     * they are marked STALE (kept for package history, ignored by new generations). One indexed statement.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int markUnseenStale(int stateId, long runId, Instant now) {
        return jdbc.update("update progress_activities set source_status = 'STALE', updated_at = :now where state_id = :s"
                + " and source_status = 'ACTIVE' and (last_seen_run_id is null or last_seen_run_id <> :run)",
                new MapSqlParameterSource("s", stateId).addValue("run", runId).addValue("now", ApoTime.ts(now)));
    }

    private static MapSqlParameterSource params(ProgressRecord r, long runId, Timestamp now) {
        return new MapSqlParameterSource()
                .addValue("ext", r.externalProgressId()).addValue("work", r.workId()).addValue("code", r.workCode())
                .addValue("state", r.stateId()).addValue("div", r.divId()).addValue("divName", r.divisionName())
                .addValue("a", r.activityId()).addValue("s", r.subActivityId()).addValue("w", r.workTypeId())
                .addValue("t", r.activityTypeId()).addValue("name", r.activityName()).addValue("fy", r.originalFinancialYear())
                .addValue("fyStart", r.originalFyStart()).addValue("cat", r.workCategory().name())
                .addValue("rule", r.ruleCombinationId()).addValue("qty", r.quantity()).addValue("cost", r.costing())
                .addValue("fund", r.fundNationalCampa()).addValue("used", r.utilisedFund())
                .addValue("appHa", r.approvedPhysicalHa()).addValue("doneHa", r.activityCarriedOutHa())
                .addValue("hash", r.contentHash()).addValue("run", runId).addValue("now", now);
    }
}
