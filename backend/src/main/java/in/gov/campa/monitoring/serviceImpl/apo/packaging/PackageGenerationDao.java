package in.gov.campa.monitoring.serviceImpl.apo.packaging;

import in.gov.campa.monitoring.serviceImpl.apo.ApoTime;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import in.gov.campa.monitoring.dto.apo.ApoDtos.PackageActivityRow;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Database-side package generation. Eligibility (rule validity at the pinned rule version, protected exclusions,
 * financial-year age and the pinned year policy) is evaluated by one INSERT..SELECT per id chunk; no progress row is
 * loaded into the application. Duplicate mappings are impossible: one valid rule per combination at any version,
 * non-overlapping policy ranges, NOT EXISTS, and the unique (package_id, progress_activity_id) key.
 */
@Repository
@RequiredArgsConstructor
public class PackageGenerationDao {
    private final NamedParameterJdbcTemplate jdbc;

    static final String INSERT_ELIGIBLE = """
            insert into package_activities (package_id, progress_activity_id, activity_age_at_generation, work_category,
              rule_combination_id, progress_row_version, created_at)
            select pk.id, p.id, :refStart - p.original_fy_start, rc.work_category, rc.id, p.row_version, :now
            from progress_activities p
            join rule_combinations rc
              on rc.activity_id = p.activity_id and rc.sub_activity_id = p.sub_activity_id
             and rc.work_type_id = p.work_type_id and rc.activity_type_id = p.activity_type_id
             and rc.rule_version_id <= :v and (rc.retired_in_version_id is null or rc.retired_in_version_id > :v)
            join package_year_policies yp
              on yp.policy_version_id = :pv and yp.work_category = rc.work_category
             and :refStart - p.original_fy_start >= yp.age_from
             and (yp.age_to is null or :refStart - p.original_fy_start <= yp.age_to)
            join packages pk on pk.generation_job_id = :job and pk.package_type = yp.package_type
            where p.state_id = :s and p.id > :from and p.id <= :to
              and p.source_status = 'ACTIVE'
              and p.original_fy_start < :refStart
              and not exists (select 1 from excluded_activity_combinations e
                  where e.created_in_version_id <= :v and (e.retired_in_version_id is null or e.retired_in_version_id > :v)
                    and (e.activity_id is null or e.activity_id = p.activity_id)
                    and (e.sub_activity_id is null or e.sub_activity_id = p.sub_activity_id)
                    and (e.work_type_id is null or e.work_type_id = p.work_type_id)
                    and (e.activity_type_id is null or e.activity_type_id = p.activity_type_id))
              and not exists (select 1 from package_activities x where x.package_id = pk.id and x.progress_activity_id = p.id)
            """;

    public long maxProgressId(int stateId) {
        Long max = jdbc.queryForObject("select max(id) from progress_activities where state_id = :s",
                new MapSqlParameterSource("s", stateId), Long.class);
        return max == null ? 0 : max;
    }

    /** Upper id bound of the next chunk of at most {@code chunk} rows of the state (keyset pagination). */
    public long chunkUpperBound(int stateId, long afterId, long maxId, int chunk) {
        List<Long> ids = jdbc.queryForList("select id from progress_activities where state_id = :s and id > :a and id <= :m"
                + " order by id limit 1 offset :o", new MapSqlParameterSource("s", stateId).addValue("a", afterId).addValue("m", maxId)
                .addValue("o", Math.max(chunk - 1, 0)), Long.class);
        return ids.isEmpty() ? maxId : ids.get(0);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public int insertEligible(long jobId, int stateId, int refStart, long ruleVersionId, long policyVersionId, long fromExclusive,
            long toInclusive) {
        return jdbc.update(INSERT_ELIGIBLE, new MapSqlParameterSource("job", jobId).addValue("s", stateId).addValue("refStart", refStart)
                .addValue("v", ruleVersionId).addValue("pv", policyVersionId).addValue("from", fromExclusive)
                .addValue("to", toInclusive).addValue("now", ApoTime.nowTs()));
    }

    /** Latest coverage-adding rule version at or before v: data synchronised with an older version may miss records. */
    public long requiredSyncVersion(long ruleVersionId) {
        Long v = jdbc.queryForObject("select max(id) from rule_versions where requires_resync = true and id <= :v",
                new MapSqlParameterSource("v", ruleVersionId), Long.class);
        return v == null ? 0 : v;
    }

    /**
     * Pseudo-random but reproducible order key of a progress record within a package draw (multiplicative hash of the
     * record id and the package seed; portable integer arithmetic, fits a signed 64-bit value).
     */
    private static final String DRAW_KEY = "mod((p.id + :seed) * 2654435761, 4294967291)";

    static final String SAMPLE_OUT = """
            update package_activities set in_sample = false
            where package_id = :p and id in (
              select id from (
                select r.id,
                  row_number() over (partition by r.activity_type_id order by r.div_rank, r.draw_key, r.id) as rk,
                  count(*) over (partition by r.activity_type_id) as cnt
                from (
                  select pa.id, p.activity_type_id, %1$s as draw_key,
                    row_number() over (partition by p.activity_type_id, p.div_id order by %1$s, p.id) as div_rank
                  from package_activities pa join progress_activities p on p.id = pa.progress_activity_id
                  where pa.package_id = :p) r
              ) s
              where s.rk > ceil(s.cnt * :pct / 100.0))
            """.formatted(DRAW_KEY);

    /**
     * Keeps {@code percent}% (rounded up, at least one) of the eligible records of every activity type in the package.
     * Within an activity type the draw goes round-robin over divisions in a seeded random order, so the sample spreads
     * over as many divisions as possible. Re-running gives the same result (crash-safe retry).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int sample(long packageId, int percent) {
        jdbc.update("update package_activities set in_sample = true where package_id = :p and in_sample = false",
                new MapSqlParameterSource("p", packageId));
        if (percent >= 100) return 0;
        return jdbc.update(SAMPLE_OUT, new MapSqlParameterSource("p", packageId).addValue("seed", packageId)
                .addValue("pct", Math.max(percent, 1)));
    }

    public long eligibleCount(long packageId) {
        Long n = jdbc.queryForObject("select count(*) from package_activities where package_id = :p",
                new MapSqlParameterSource("p", packageId), Long.class);
        return n == null ? 0 : n;
    }

    public record PackageCounts(long total, long plantation, long civilOther) {}

    public PackageCounts counts(long packageId) {
        return jdbc.queryForObject("select count(*), coalesce(sum(case when work_category = 'PLANTATION' then 1 else 0 end), 0),"
                + " coalesce(sum(case when work_category = 'CIVIL_OTHER' then 1 else 0 end), 0) from package_activities"
                + " where package_id = :p and in_sample = true",
                new MapSqlParameterSource("p", packageId), (rs, i) -> new PackageCounts(rs.getLong(1), rs.getLong(2), rs.getLong(3)));
    }

    public long sampleCount(long packageId) {
        Long n = jdbc.queryForObject("select count(*) from package_activities where package_id = :p and in_sample = true",
                new MapSqlParameterSource("p", packageId), Long.class);
        return n == null ? 0 : n;
    }

    /** A sampled PARIVESH activity line (its id is the activity_list[].id of the work). */
    public record SampledLine(long externalProgressId, String activityName) {}

    /** One PARIVESH work of the package sample with its sampled activity lines (input of the site selection). */
    public record SampledWork(long workId, String workCode, Long divId, String divisionName, List<SampledLine> lines) {}

    public List<SampledWork> sampledWorks(long packageId) {
        java.util.Map<Long, SampledWork> out = new java.util.LinkedHashMap<>();
        jdbc.query("""
                select p.work_id, p.work_code, p.div_id, p.division_name, p.external_progress_id, p.activity_name
                from package_activities pa join progress_activities p on p.id = pa.progress_activity_id
                where pa.package_id = :p and pa.in_sample = true
                order by p.work_id, p.external_progress_id
                """, new MapSqlParameterSource("p", packageId), rs -> {
            long workId = rs.getLong(1);
            SampledWork w = out.get(workId);
            if (w == null) {
                long div = rs.getLong(3);
                w = new SampledWork(workId, rs.getString(2), rs.wasNull() ? null : div, rs.getString(4), new java.util.ArrayList<>());
                out.put(workId, w);
            }
            w.lines().add(new SampledLine(rs.getLong(5), rs.getString(6)));
        });
        return List.copyOf(out.values());
    }

    public List<PackageActivityRow> activities(long packageId, int page, int size) {
        return jdbc.query("""
                select pa.progress_activity_id, p.external_progress_id, p.work_id, p.work_code, p.division_name,
                  p.activity_id, am.name, p.sub_activity_id, sm.name, p.work_type_id, wm.name, p.activity_type_id, p.activity_name,
                  p.original_financial_year, pa.activity_age_at_generation, pa.work_category, pa.progress_row_version,
                  p.quantity, p.costing, p.utilised_fund
                from package_activities pa
                join progress_activities p on p.id = pa.progress_activity_id
                left join activity_master am on am.id = p.activity_id
                left join sub_activity_master sm on sm.id = p.sub_activity_id
                left join work_type_master wm on wm.id = p.work_type_id
                where pa.package_id = :p and pa.in_sample = true
                order by pa.id
                limit :n offset :o
                """, new MapSqlParameterSource("p", packageId).addValue("n", size).addValue("o", (long) page * size),
                (rs, i) -> new PackageActivityRow(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getString(4), rs.getString(5),
                        rs.getInt(6), rs.getString(7), rs.getInt(8), rs.getString(9), rs.getInt(10), rs.getString(11), rs.getLong(12),
                        rs.getString(13), rs.getString(14), rs.getInt(15), rs.getString(16), rs.getInt(17), rs.getBigDecimal(18),
                        rs.getBigDecimal(19), rs.getBigDecimal(20)));
    }

    // ------------------------------------------------------------------ job queue (same lease protocol as synchronisation)

    public List<Long> claimable(int limit) {
        return jdbc.queryForList("select id from package_generation_jobs where (status = 'PENDING' and (next_attempt_at is null"
                + " or next_attempt_at <= :t)) or (status = 'RUNNING' and lease_until < :t) order by id limit :n",
                new MapSqlParameterSource("t", now()).addValue("n", limit), Long.class);
    }

    public boolean claim(long jobId, String owner, Instant leaseUntil) {
        Timestamp t = now();
        return jdbc.update("update package_generation_jobs set status = 'RUNNING', lease_owner = :o, lease_until = :l,"
                + " attempts = attempts + 1, started_at = coalesce(started_at, :t), updated_at = :t where id = :id and ((status = 'PENDING'"
                + " and (next_attempt_at is null or next_attempt_at <= :t)) or (status = 'RUNNING' and lease_until < :t))",
                new MapSqlParameterSource("id", jobId).addValue("o", owner).addValue("l", ApoTime.ts(leaseUntil)).addValue("t", t)) == 1;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean checkpoint(long jobId, String owner, long checkpoint, Instant leaseUntil) {
        return jdbc.update("update package_generation_jobs set checkpoint_progress_id = :c, lease_until = :l, updated_at = :t"
                + " where id = :id and lease_owner = :o and status = 'RUNNING'", new MapSqlParameterSource("id", jobId).addValue("o", owner)
                .addValue("c", checkpoint).addValue("l", ApoTime.ts(leaseUntil)).addValue("t", now())) == 1;
    }

    /** Puts the job back in the queue without consuming an attempt (e.g. waiting for the state's synchronisation). */
    public void defer(long jobId, String owner, String phase, Instant next) {
        jdbc.update("update package_generation_jobs set status = 'PENDING', attempts = attempts - 1, phase = :p, next_attempt_at = :n,"
                + " lease_owner = null, lease_until = null, updated_at = :t where id = :id and lease_owner = :o",
                new MapSqlParameterSource("id", jobId).addValue("o", owner).addValue("p", phase).addValue("n", ApoTime.ts(next))
                        .addValue("t", now()));
    }

    /** @return true when the job is now FAILED (attempts exhausted), false when it will be retried. */
    public boolean fail(long jobId, String owner, String error, int maxAttempts, int retryBaseSeconds) {
        MapSqlParameterSource p = new MapSqlParameterSource("id", jobId).addValue("o", owner);
        List<Integer> attempts = jdbc.queryForList("select attempts from package_generation_jobs where id = :id and lease_owner = :o", p,
                Integer.class);
        if (attempts.isEmpty()) return false;
        int a = Math.max(1, attempts.get(0));
        long delay = (long) retryBaseSeconds << Math.min(a - 1, 10);
        jdbc.update("update package_generation_jobs set status = case when attempts >= :max then 'FAILED' else 'PENDING' end,"
                + " finished_at = case when attempts >= :max then :t else null end, next_attempt_at = :n, lease_owner = null,"
                + " lease_until = null, error = :e, updated_at = :t where id = :id and lease_owner = :o",
                p.addValue("max", maxAttempts).addValue("n", ApoTime.ts(ApoTime.now().plusSeconds(delay)))
                        .addValue("e", error == null ? null : error.length() > 2000 ? error.substring(0, 2000) : error).addValue("t", now()));
        return a >= maxAttempts;
    }

    private static Timestamp now() {
        return ApoTime.nowTs();
    }
}
