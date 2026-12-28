package in.gov.campa.monitoring.serviceImpl.apo.sync;

import in.gov.campa.monitoring.serviceImpl.apo.ApoTime;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * progress_sync_status is both the per-state lock and the sync queue. Every transition is one conditional UPDATE, so
 * concurrent requests / workers / nodes cannot run two synchronisations of the same state, while different states
 * proceed independently (row-level, never a global lock).
 */
@Repository
@RequiredArgsConstructor
public class SyncStatusDao {
    private final NamedParameterJdbcTemplate jdbc;

    public void ensureRow(int stateId) {
        jdbc.update("insert into progress_sync_status (state_id, attempts, resync_required, updated_at) values (:s, 0, false, :t)"
                + " on duplicate key update state_id = state_id", new MapSqlParameterSource("s", stateId).addValue("t", now()));
    }

    /** Queues the state unless it is already PENDING/RUNNING. @return true when this call queued it. */
    public boolean request(int stateId, String trigger, Long userId) {
        ensureRow(stateId);
        Timestamp t = now();
        return jdbc.update("update progress_sync_status set status = 'PENDING', attempts = 0, next_attempt_at = :t, trigger_type = :tr,"
                + " requested_by = :u, requested_at = :t, last_error = null, updated_at = :t"
                + " where state_id = :s and (status is null or status in ('COMPLETED', 'FAILED'))",
                new MapSqlParameterSource("s", stateId).addValue("t", t).addValue("tr", trigger).addValue("u", userId)) == 1;
    }

    /** States whose sync is due, or RUNNING with an expired lease (crashed worker). */
    public List<Integer> claimable(int limit) {
        return jdbc.queryForList("select state_id from progress_sync_status where (status = 'PENDING' and (next_attempt_at is null"
                + " or next_attempt_at <= :t)) or (status = 'RUNNING' and lease_until < :t) order by next_attempt_at limit :n",
                new MapSqlParameterSource("t", now()).addValue("n", limit), Integer.class);
    }

    /** Atomic claim; exactly one concurrent caller succeeds. */
    public boolean claim(int stateId, String owner, Instant leaseUntil) {
        Timestamp t = now();
        return jdbc.update("update progress_sync_status set status = 'RUNNING', lease_owner = :o, lease_until = :l,"
                + " attempts = attempts + 1, updated_at = :t where state_id = :s and ((status = 'PENDING' and (next_attempt_at is null"
                + " or next_attempt_at <= :t)) or (status = 'RUNNING' and lease_until < :t))",
                new MapSqlParameterSource("s", stateId).addValue("o", owner).addValue("l", ApoTime.ts(leaseUntil)).addValue("t", t)) == 1;
    }

    public boolean heartbeat(int stateId, String owner, Instant leaseUntil) {
        return jdbc.update("update progress_sync_status set lease_until = :l, updated_at = :t where state_id = :s and lease_owner = :o"
                + " and status = 'RUNNING'", new MapSqlParameterSource("s", stateId).addValue("o", owner)
                .addValue("l", ApoTime.ts(leaseUntil)).addValue("t", now())) == 1;
    }

    public void setLastRun(int stateId, long runId) {
        jdbc.update("update progress_sync_status set last_run_id = :r where state_id = :s",
                new MapSqlParameterSource("s", stateId).addValue("r", runId));
    }

    /**
     * Marks success at the pinned rule version. resync_required stays set when a coverage-adding rule version was created
     * after the version this run used (so that the newer rules are applied by another run).
     * @return true when another run is still required
     */
    public boolean complete(int stateId, String owner, long runId, long ruleVersionId) {
        Timestamp t = now();
        MapSqlParameterSource p = new MapSqlParameterSource("s", stateId).addValue("o", owner).addValue("r", runId)
                .addValue("v", ruleVersionId).addValue("t", t);
        jdbc.update("update progress_sync_status set status = 'COMPLETED', lease_owner = null, lease_until = null, attempts = 0,"
                + " next_attempt_at = null, last_success_at = :t, last_success_rule_version_id = :v, last_success_run_id = :r,"
                + " last_run_id = :r, last_error = null, updated_at = :t, resync_required = case when exists (select 1 from rule_versions rv"
                + " where rv.requires_resync = true and rv.id > :v) then true else false end where state_id = :s and lease_owner = :o", p);
        Boolean again = jdbc.queryForObject("select resync_required from progress_sync_status where state_id = :s", p, Boolean.class);
        return Boolean.TRUE.equals(again);
    }

    /** Releases the lease after a failure: retried with exponential back-off, FAILED after maxAttempts. */
    public void fail(int stateId, String owner, Long runId, String error, int maxAttempts, int retryBaseSeconds) {
        MapSqlParameterSource p = new MapSqlParameterSource("s", stateId).addValue("o", owner);
        List<Integer> attempts = jdbc.queryForList("select attempts from progress_sync_status where state_id = :s and lease_owner = :o",
                p, Integer.class);
        if (attempts.isEmpty()) return;
        int a = Math.max(1, attempts.get(0));
        long delay = (long) retryBaseSeconds << Math.min(a - 1, 10);
        jdbc.update("update progress_sync_status set status = case when attempts >= :max then 'FAILED' else 'PENDING' end,"
                + " next_attempt_at = :next, lease_owner = null, lease_until = null, last_error = :e, last_run_id = :r, updated_at = :t"
                + " where state_id = :s and lease_owner = :o",
                p.addValue("max", maxAttempts).addValue("next", ApoTime.ts(ApoTime.now().plusSeconds(delay)))
                        .addValue("e", error == null ? null : error.length() > 2000 ? error.substring(0, 2000) : error)
                        .addValue("r", runId).addValue("t", now()));
    }

    private static Timestamp now() {
        return ApoTime.nowTs();
    }
}
