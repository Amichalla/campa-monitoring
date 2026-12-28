package in.gov.campa.monitoring.serviceImpl.apo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import in.gov.campa.monitoring.constant.ApoEnums.JobStatus;
import in.gov.campa.monitoring.constant.ApoEnums.WorkCategory;
import in.gov.campa.monitoring.dto.apo.ApoDtos.CombinationInput;
import in.gov.campa.monitoring.dto.apo.ApoDtos.ExclusionRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.GenerateRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.JobView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.RuleChangeResult;
import in.gov.campa.monitoring.dto.apo.ApoDtos.RuleGroupRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.SyncRunView;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.service.apo.PackageGenerationService;
import in.gov.campa.monitoring.service.apo.ProgressSyncService;
import in.gov.campa.monitoring.service.apo.RuleService;
import in.gov.campa.monitoring.serviceImpl.apo.sync.PariveshProgressClient;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * End-to-end APO engine integration tests using MySQL 8
 * with a fake PARIVESH client.
 *
 * Covers bootstrap seeding, rule filtering, deduplicated upserts,
 * archived versions, package generation, idempotency,
 * concurrency, rule-driven synchronization, and exclusions.
 *
 * Test methods execute in order and share database state.
 */

@SpringBootTest(properties = {
		"spring.datasource.url=${TEST_DB_ENGINE_URL:jdbc:mysql://localhost:3306/campa_tpme_test_engine?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC}",
		"app.apo.worker.enabled=false",
	    "app.campa.nightly-sync.enabled=false",
	    "app.bootstrap.demo-users=false",
	    "app.apo.sync.batch-size=2"
	})
	@ActiveProfiles("test")
	@EnabledIfEnvironmentVariable(named = "TEST_DB_ENGINE_URL", matches = ".+")
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	class ApoEngineIntegrationTest {

    static final int STATE = 34;
    static final int OTHER_STATE = 19;

    /** Fake PARIVESH: serves the works configured for each state and counts calls. */
    static final Map<Integer, List<ObjectNode>> WORKS = new ConcurrentHashMap<>();
    static final AtomicInteger CALLS = new AtomicInteger();
    static final ObjectMapper JSON = new ObjectMapper();

    @TestConfiguration
    static class FakeParivesh {
        @Bean
        @Primary
        PariveshProgressClient fakePariveshProgressClient() {
            return (stateId, handler) -> {
                CALLS.incrementAndGet();
                ObjectNode root = JSON.createObjectNode();
                ObjectNode heads = root.putObject("data").putObject("consApoWorkList").putObject("Main");
                ArrayNode arr = heads.putArray("Head");
                WORKS.getOrDefault(stateId, List.of()).forEach(arr::add);
                handler.handle(new ByteArrayInputStream(JSON.writeValueAsBytes(root)));
                return new PariveshProgressClient.FetchResult(true, 1, List.of());
            };
        }
    }

    record Combo(int activityId, int subId, int workTypeId, long typeId, String typeName) {}

    @Autowired JdbcTemplate jdbc;
    @Autowired ProgressSyncService sync;
    @Autowired PackageGenerationService generation;
    @Autowired RuleService rules;

    static Combo plantation, civil, uncovered, excluded;

    // ------------------------------------------------------------------ helpers

    Combo activeRule(String category) {
        return jdbc.queryForObject("""
                select rc.activity_id, rc.sub_activity_id, rc.work_type_id, rc.activity_type_id, t.name
                from rule_combinations rc join activity_type_master t on t.id = rc.activity_type_id
                where rc.is_active = true and rc.work_category = ? order by rc.id limit 1""",
                (rs, i) -> new Combo(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getLong(4), rs.getString(5)), category);
    }

    /** A structurally valid classification no active rule covers (and no exclusion matches). */
    Combo uncoveredCombination() {
        return jdbc.queryForObject("""
                select s.activity_id, p.sub_activity_id, sw.work_type_id, p.activity_type_id, t.name
                from activity_type_placements p
                join sub_activity_work_types sw on sw.sub_activity_id = p.sub_activity_id and sw.work_type_id <> 0
                     and (p.work_type_id = 0 or p.work_type_id = sw.work_type_id)
                join sub_activity_master s on s.id = p.sub_activity_id
                join activity_type_master t on t.id = p.activity_type_id
                where not exists (select 1 from excluded_activity_combinations e where e.retired_in_version_id is null
                        and (e.activity_id is null or e.activity_id = s.activity_id)
                        and (e.sub_activity_id is null or e.sub_activity_id = p.sub_activity_id)
                        and (e.work_type_id is null or e.work_type_id = sw.work_type_id)
                        and (e.activity_type_id is null or e.activity_type_id = p.activity_type_id))
                  and not exists (select 1 from rule_combinations rc where rc.is_active = true
                        and rc.sub_activity_id = p.sub_activity_id and rc.work_type_id = sw.work_type_id
                        and rc.activity_type_id = p.activity_type_id)
                  and (select count(*) from activity_type_master t2 where t2.normalized_name = t.normalized_name) = 1
                order by p.sub_activity_id, sw.work_type_id, p.activity_type_id limit 1""",
                (rs, i) -> new Combo(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getLong(4), rs.getString(5)));
    }

    /** A classification under a protected exclusion pattern. */
    Combo excludedCombination() {
        return jdbc.queryForObject("""
                select s.activity_id, p.sub_activity_id, sw.work_type_id, p.activity_type_id, t.name
                from excluded_activity_combinations e
                join sub_activity_master s on s.id = e.sub_activity_id
                join activity_type_placements p on p.sub_activity_id = s.id
                join sub_activity_work_types sw on sw.sub_activity_id = s.id and sw.work_type_id <> 0
                     and (p.work_type_id = 0 or p.work_type_id = sw.work_type_id)
                join activity_type_master t on t.id = p.activity_type_id
                where e.retired_in_version_id is null and e.is_protected = true order by p.id limit 1""",
                (rs, i) -> new Combo(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getLong(4), rs.getString(5)));
    }

    static ObjectNode work(long workId, Combo c, String fy, Object[]... lines) {
        ObjectNode w = JSON.createObjectNode();
        w.put("work_id", workId).put("work_generated_id", "W" + workId).put("state_id", STATE).put("div_id", 1)
                .put("division_name", "Test Division").put("major_id", c.activityId()).put("main_name", "Main")
                .put("majorhead_id", c.subId()).put("majorhead_name", "Head").put("work_type", c.workTypeId())
                .put("work_type_name", "WT").put("financial_year", fy);
        ArrayNode list = JSON.createArrayNode();
        for (Object[] l : lines) {
            ObjectNode a = list.addObject();
            a.put("id", (Long) l[0]).put("activity_name", (String) l[1]).put("quantity", (String) l[2]);
            if (l.length > 3) a.put("description", (String) l[3]);
        }
        w.put("activity_list", list.toString());
        return w;
    }

    static Object[] line(long id, String name, String qty) {
        return new Object[] { id, name, qty };
    }

    void seedSource(String qty1001) {
        List<ObjectNode> works = new ArrayList<>();
        works.add(work(1, plantation, "2025-2026", line(1001, plantation.typeName(), qty1001)));
        works.add(work(2, civil, "2025-2026", line(1002, civil.typeName(), "5")));
        works.add(work(3, civil, "2020-2021", line(1003, civil.typeName(), "7")));
        works.add(work(4, uncovered, "2025-2026", line(1004, uncovered.typeName(), "1")));
        works.add(work(5, excluded, "2025-2026", line(1005, excluded.typeName(), "1")));
        works.add(work(6, plantation, "2025-2026", new Object[] { 1006L, plantation.typeName(), "1", "Not covered in APO" }));
        Object[][] noise = new Object[50][];
        for (int i = 0; i < 50; i++) noise[i] = line(5000 + i, "Unmapped activity " + i, "1");
        works.add(work(7, civil, "2025-2026", noise));
        WORKS.put(STATE, works);
    }

    SyncRunView syncNow(int state) {
        sync.request(state, "TEST", null);
        assertThat(sync.process(state, "test-worker")).isTrue();
        return sync.runs(state).get(0);
    }

    JobView generateNow(String fy) {
        JobView j = generation.request(new GenerateRequest(STATE, fy), null, null);
        generation.process(j.id(), "test-worker");
        return generation.job(j.id());
    }

    long count(String sql, Object... args) {
        Long n = jdbc.queryForObject(sql, Long.class, args);
        return n == null ? 0 : n;
    }

    Map<String, Long> packageCounts(JobView j) {
        Map<String, Long> m = new ConcurrentHashMap<>();
        j.packages().forEach(p -> m.put(p.packageType().name(), p.activityCount()));
        return m;
    }

    // ------------------------------------------------------------------ tests

    @Test
    @Order(1)
    void bootstrapSeedsMastersRulesProtectedExclusionsAndPolicies() {

        assertThat(count("SELECT COUNT(*) FROM rule_versions"))
                .isPositive();

        assertThat(count("""
                SELECT COUNT(*)
                FROM rule_combinations
                WHERE is_active = true
                """))
                .isPositive();

        assertThat(count("""
                SELECT COUNT(*)
                FROM excluded_activity_combinations
                WHERE is_protected = true
                  AND retired_in_version_id IS NULL
                """))
                .isPositive();

        assertThat(count("SELECT COUNT(*) FROM package_year_policies"))
                .isEqualTo(6);

        // No active rule should match a protected exclusion.
        assertThat(count("""
                SELECT COUNT(*)
                FROM rule_combinations rc
                JOIN excluded_activity_combinations e
                  ON e.retired_in_version_id IS NULL
                 AND (e.activity_id IS NULL
                      OR e.activity_id = rc.activity_id)
                 AND (e.sub_activity_id IS NULL
                      OR e.sub_activity_id = rc.sub_activity_id)
                 AND (e.work_type_id IS NULL
                      OR e.work_type_id = rc.work_type_id)
                 AND (e.activity_type_id IS NULL
                      OR e.activity_type_id = rc.activity_type_id)
                WHERE rc.is_active = true
                """))
                .isZero();

        assertThat(count("SELECT COUNT(*) FROM progress_activities"))
                .isZero();

        // Verify APO foreign keys, excluding unrelated Hibernate constraints.
        List<String> expectedForeignKeys =
                ApoSchemaInstaller.FOREIGN_KEYS.stream()
                        .map(fk -> fk.name()
                                .toLowerCase(java.util.Locale.ROOT))
                        .toList();

        List<String> actualForeignKeys = jdbc.queryForList("""
                SELECT LOWER(constraint_name)
                FROM information_schema.referential_constraints
                WHERE constraint_schema = DATABASE()
                """, String.class);

        assertThat(expectedForeignKeys)
                .hasSize(36)
                .doesNotHaveDuplicates();

        assertThat(actualForeignKeys)
                .as("All APO foreign keys must exist")
                .containsAll(expectedForeignKeys);

        // Initialize test combinations.
        plantation = activeRule("PLANTATION");
        civil = activeRule("CIVIL_OTHER");
        uncovered = uncoveredCombination();
        excluded = excludedCombination();

        assertThat(plantation).isNotNull();
        assertThat(civil).isNotNull();
        assertThat(uncovered).isNotNull();
        assertThat(excluded).isNotNull();
    }

    @Test
    @Order(2)
    void syncStoresOnlyMatchingRecords() {
        seedSource("10");
        SyncRunView run = syncNow(STATE);
        assertThat(run.status()).isEqualTo("COMPLETED");
        assertThat(run.recordsRead()).isEqualTo(56);
        assertThat(run.matched()).isEqualTo(3);
        assertThat(run.inserted()).isEqualTo(3);
        assertThat(run.excludedByMarker()).isEqualTo(1);
        assertThat(run.excludedByRule()).isEqualTo(1);
        assertThat(run.notMatched()).isEqualTo(51);
        assertThat(run.batches()).isEqualTo(2); // batch size 2 -> bounded batches
        assertThat(jdbc.queryForList("select external_progress_id from progress_activities order by external_progress_id", Long.class))
                .containsExactly(1001L, 1002L, 1003L);
    }

    @Test
    @Order(3)
    void resyncDeduplicatesAndVersionsChangedRecords() {
        SyncRunView again = syncNow(STATE);
        assertThat(again.inserted()).isZero();
        assertThat(again.updated()).isZero();
        assertThat(again.unchanged()).isEqualTo(3);

        seedSource("12.5");
        SyncRunView changed = syncNow(STATE);
        assertThat(changed.updated()).isEqualTo(1);
        assertThat(changed.unchanged()).isEqualTo(2);
        assertThat(count("select count(*) from progress_activities")).isEqualTo(3);
        assertThat(count("select row_version from progress_activities where external_progress_id = 1001")).isEqualTo(2);
        assertThat(count("select count(*) from progress_activity_versions")).isEqualTo(1);
    }

    @Test
    @Order(4)
    void generatesPackage1And2FromLocalDataWithoutCallingParivesh() {
        int callsBefore = CALLS.get();
        JobView job = generateNow("2026-2027");
        assertThat(job.status()).isEqualTo(JobStatus.COMPLETED);
        assertThat(job.package1Count()).isEqualTo(2); // 1001 plantation age 1, 1002 civil age 1
        assertThat(job.package2Count()).isEqualTo(1); // 1003 civil age 6
        assertThat(CALLS.get()).isEqualTo(callsBefore);

        // reuse of the same master records in a later year: plantation age 5 -> P2, civil age 5 -> none, civil age 10 -> P2
        JobView later = generateNow("2030-2031");
        assertThat(later.package1Count()).isZero();
        assertThat(later.package2Count()).isEqualTo(2);
        assertThat(count("select count(*) from progress_activities")).isEqualTo(3);
        assertThat(CALLS.get()).isEqualTo(callsBefore);
    }

    @Test
    @Order(5)
    void repeatedRequestsAreIdempotent() {
        JobView first = generation.jobs(STATE).stream().filter(j -> "2026-2027".equals(j.referenceFinancialYear())).findFirst().orElseThrow();
        JobView again = generation.request(new GenerateRequest(STATE, "2026-2027"), null, null);
        assertThat(again.deduplicated()).isTrue();
        assertThat(again.id()).isEqualTo(first.id());
        generation.process(again.id(), "test-worker");
        assertThat(count("select count(*) from package_activities pa join packages p on p.id = pa.package_id where p.generation_job_id = ?", first.id()))
                .isEqualTo(3);

        JobView keyed = generation.request(new GenerateRequest(STATE, "2027-2028"), "client-key-1", null);
        assertThat(generation.request(new GenerateRequest(STATE, "2027-2028"), "client-key-1", null).id()).isEqualTo(keyed.id());
        assertThatThrownBy(() -> generation.request(new GenerateRequest(STATE, "2028-2029"), "client-key-1", null))
                .isInstanceOf(ApiException.class);
    }

    @Test
    @Order(6)
    void concurrentRequestsAndWorkersDoNotDuplicate() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Callable<Long>> reqs = new ArrayList<>();
            for (int i = 0; i < 4; i++) reqs.add(() -> {
                go.await();
                return generation.request(new GenerateRequest(STATE, "2028-2029"), null, null).id();
            });
            List<Future<Long>> ids = new ArrayList<>();
            for (Callable<Long> c : reqs) ids.add(pool.submit(c));
            go.countDown();
            long jobId = ids.get(0).get();
            for (Future<Long> f : ids) assertThat(f.get()).isEqualTo(jobId);

            CountDownLatch go2 = new CountDownLatch(1);
            List<Future<Boolean>> runs = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                String worker = "w" + i;
                runs.add(pool.submit(() -> {
                    go2.await();
                    return generation.process(jobId, worker);
                }));
            }
            go2.countDown();
            int owners = 0;
            for (Future<Boolean> f : runs) if (f.get()) owners++;
            assertThat(owners).isEqualTo(1);
            assertThat(generation.job(jobId).status()).isEqualTo(JobStatus.COMPLETED);

            // the same state is never synchronised twice concurrently
            sync.request(STATE, "TEST", null);
            CountDownLatch go3 = new CountDownLatch(1);
            List<Future<Boolean>> syncs = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                String worker = "s" + i;
                syncs.add(pool.submit(() -> {
                    go3.await();
                    return sync.process(STATE, worker);
                }));
            }
            go3.countDown();
            int syncOwners = 0;
            for (Future<Boolean> f : syncs) if (f.get()) syncOwners++;
            assertThat(syncOwners).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("select count(*) from progress_activities")).isEqualTo(3);
        assertThat(count("select count(*) from package_activities"))
                .isEqualTo(count("select count(*) from (select distinct package_id, progress_activity_id from package_activities) x"));
    }

    @Test
    @Order(7)
    void newRuleTriggersResyncThatInsertsPreviouslySkippedRecord() {
        RuleChangeResult r = rules.create(new RuleGroupRequest("Test - newly covered activity", null, "integration test",
                List.of(new CombinationInput(uncovered.activityId(), uncovered.subId(), uncovered.workTypeId(), uncovered.typeId(),
                        WorkCategory.CIVIL_OTHER))), null);
        assertThat(r.requiresResync()).isTrue();
        assertThat(r.statesMarkedForResync()).isGreaterThanOrEqualTo(1);
        assertThat(sync.status(STATE).resyncRequired()).isTrue();

        // generation under the new rule version waits for the re-sync instead of using incomplete local data
        JobView waiting = generation.request(new GenerateRequest(STATE, "2026-2027"), null, null);
        assertThat(waiting.deduplicated()).isFalse();
        generation.process(waiting.id(), "test-worker");
        assertThat(generation.job(waiting.id()).status()).isEqualTo(JobStatus.PENDING);

        SyncRunView run = syncNow(STATE);
        assertThat(run.inserted()).isEqualTo(1);
        assertThat(count("select count(*) from progress_activities where external_progress_id = 1004")).isEqualTo(1);
        assertThat(count("select count(*) from progress_activities")).isEqualTo(4);
        assertThat(sync.status(STATE).resyncRequired()).isFalse();

        jdbc.update("update package_generation_jobs set next_attempt_at = ? where id = ?", ApoTime.ts(ApoTime.now().minusSeconds(5)), waiting.id());
        generation.process(waiting.id(), "test-worker");
        JobView done = generation.job(waiting.id());
        assertThat(done.status()).isEqualTo(JobStatus.COMPLETED);
        assertThat(done.package1Count()).isEqualTo(3);
    }

    @Test
    @Order(8)
    void exclusionAlwaysOverridesInclusion() {
        assertThatThrownBy(() -> rules.create(new RuleGroupRequest("Test - excluded", null, "must fail",
                List.of(new CombinationInput(excluded.activityId(), excluded.subId(), excluded.workTypeId(), excluded.typeId(),
                        WorkCategory.CIVIL_OTHER))), null))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY));
        assertThat(count("select count(*) from progress_activities where external_progress_id in (1005, 1006)")).isZero();

        // a new exclusion over an active inclusion removes the record from later packages
        rules.addExclusion(new ExclusionRequest(uncovered.activityId(), uncovered.subId(), uncovered.workTypeId(), uncovered.typeId(),
                "Not covered in APO (test)", "TEST-APPROVAL-1"), null);
        JobView j = generateNow("2027-2028");
        assertThat(j.status()).isEqualTo(JobStatus.COMPLETED);
        assertThat(count("""
                select count(*) from package_activities pa join packages p on p.id = pa.package_id
                join progress_activities a on a.id = pa.progress_activity_id
                where p.generation_job_id = ? and a.external_progress_id = 1004""", j.id())).isZero();
        assertThat(j.package1Count()).isEqualTo(2); // 1001 plantation age 2, 1002 civil age 2; 1004 now excluded
    }

    @Test
    @Order(9)
    void unknownStateIsRejectedAndUnsyncedStateWaitsForSync() {
        assertThatThrownBy(() -> generation.request(new GenerateRequest(999, "2026-2027"), null, null)).isInstanceOf(RuntimeException.class);
        JobView j = generation.request(new GenerateRequest(OTHER_STATE, "2026-2027"), null, null);
        generation.process(j.id(), "test-worker");
        assertThat(generation.job(j.id()).phase()).isEqualTo("WAITING_FOR_SYNC");
        assertThat(sync.status(OTHER_STATE).status()).isEqualTo(JobStatus.PENDING);

        // once the awaited sync completes, an identical request reuses the job instead of regenerating
        assertThat(sync.process(OTHER_STATE, "test-worker")).isTrue();
        jdbc.update("update package_generation_jobs set next_attempt_at = ? where id = ?", ApoTime.ts(ApoTime.now().minusSeconds(5)), j.id());
        generation.process(j.id(), "test-worker");
        JobView done = generation.job(j.id());
        assertThat(done.status()).isEqualTo(JobStatus.COMPLETED);
        assertThat(done.dataWatermarkRunId()).isNotNull();
        JobView again = generation.request(new GenerateRequest(OTHER_STATE, "2026-2027"), null, null);
        assertThat(again.id()).isEqualTo(j.id());
        assertThat(again.deduplicated()).isTrue();
    }
}
