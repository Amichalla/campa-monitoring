package in.gov.campa.monitoring.serviceImpl.apo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import in.gov.campa.monitoring.constant.ApoEnums.JobStatus;
import in.gov.campa.monitoring.constant.ApoEnums.PackageType;
import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.dto.ScheduleDto;
import in.gov.campa.monitoring.dto.ScheduleRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.GenerateRequest;
import in.gov.campa.monitoring.dto.apo.ApoDtos.JobView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.PackageView;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.jpa.PackageSite;
import in.gov.campa.monitoring.jpa.PackageSiteActivity;
import in.gov.campa.monitoring.repository.InspectionRepository;
import in.gov.campa.monitoring.repository.PackageSiteRepository;
import in.gov.campa.monitoring.repository.UserRepository;
import in.gov.campa.monitoring.service.InspectionService;
import in.gov.campa.monitoring.service.PackageService;
import in.gov.campa.monitoring.service.ScheduleService;
import in.gov.campa.monitoring.service.SelectionService;
import in.gov.campa.monitoring.service.SiteActivityService;
import in.gov.campa.monitoring.service.apo.PackageGenerationService;
import in.gov.campa.monitoring.service.apo.ProgressSyncService;
import in.gov.campa.monitoring.serviceImpl.apo.packaging.PackageGenerationDao;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 50% per-activity-type sampling at package generation, and a selection schedule that takes its monitoring locations
 * (and only the sampled activity lines) from a generated APO package.
 */
@SpringBootTest(properties = {
		"spring.datasource.url=${TEST_DB_SAMPLING_URL:jdbc:mysql://localhost:3306/campa_tpme_test_sampling?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC}",
		"app.apo.worker.enabled=false",
	    "app.campa.nightly-sync.enabled=false",
	    "app.bootstrap.demo-users=false",
	    "app.apo.sampling.percent=50"
	})
	@ActiveProfiles("test")
	@EnabledIfEnvironmentVariable(named = "TEST_DB_SAMPLING_URL", matches = ".+")
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	class ApoSamplingScheduleIntegrationTest {

    static final int STATE = 34;
    static final Map<Integer, List<ObjectNode>> WORKS = new ConcurrentHashMap<>();
    static final ObjectMapper JSON = new ObjectMapper();

    @TestConfiguration
    static class FakeParivesh {
        @Bean
        @Primary
        PariveshProgressClient fakeSamplingPariveshClient() {
            return (stateId, handler) -> {
                ObjectNode root = JSON.createObjectNode();
                ArrayNode arr = root.putObject("data").putObject("consApoWorkList").putObject("Main").putArray("Head");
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
    @Autowired PackageGenerationDao dao;
    @Autowired TransactionTemplate tx;
    @Autowired UserRepository users;
    @Autowired ScheduleService schedules;
    @Autowired SelectionService selection;
    @Autowired PackageSiteRepository sites;
    @Autowired SiteActivityService siteActivities;
    @Autowired PackageService packages;
    @Autowired InspectionService inspectionService;
    @Autowired InspectionRepository inspections;

    static PackageView package1;
    static Long monitoringPackageId;
    static AppUser national, facilitator;

    Combo activeRule(String category) {
        return jdbc.queryForObject("""
                select rc.activity_id, rc.sub_activity_id, rc.work_type_id, rc.activity_type_id, t.name
                from rule_combinations rc join activity_type_master t on t.id = rc.activity_type_id
                where rc.is_active = true and rc.work_category = ? order by rc.id limit 1""",
                (rs, i) -> new Combo(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getLong(4), rs.getString(5)), category);
    }

    static ObjectNode work(long workId, int div, Combo c, long... lineIds) {
        ObjectNode w = JSON.createObjectNode();
        w.put("work_id", workId).put("work_generated_id", "W" + workId).put("state_id", STATE).put("div_id", div)
                .put("division_name", "Division " + div).put("major_id", c.activityId()).put("main_name", "Main")
                .put("majorhead_id", c.subId()).put("majorhead_name", "Head").put("work_type", c.workTypeId())
                .put("work_type_name", "WT").put("financial_year", "2025-2026");
        ArrayNode list = JSON.createArrayNode();
        for (long id : lineIds) list.addObject().put("id", id).put("activity_name", c.typeName()).put("quantity", "1");
        w.put("activity_list", list.toString());
        return w;
    }

    long count(String sql, Object... args) {
        Long n = jdbc.queryForObject(sql, Long.class, args);
        return n == null ? 0 : n;
    }

    AppUser user(String name, Role role) {
        AppUser u = new AppUser();
        u.setUsername(name);
        u.setFullName(name);
        u.setOrganisation(name + " org");
        u.setRole(role);
        return users.save(u);
    }

    @Test
    @Order(1)
    void packageKeepsHalfOfEveryActivityTypeSpreadOverDivisions() {
        Combo plantation = activeRule("PLANTATION");
        Combo civil = activeRule("CIVIL_OTHER");
        assertThat(plantation.typeId()).isNotEqualTo(civil.typeId());
        List<ObjectNode> works = new ArrayList<>();
        // 8 civil lines over 3 divisions (work 20 has two lines), 3 plantation lines
        works.add(work(11, 1, civil, 2011));
        works.add(work(12, 1, civil, 2012));
        works.add(work(13, 2, civil, 2013));
        works.add(work(14, 2, civil, 2014));
        works.add(work(15, 3, civil, 2015));
        works.add(work(16, 3, civil, 2016));
        works.add(work(20, 3, civil, 2020, 2021));
        works.add(work(31, 1, plantation, 3031));
        works.add(work(32, 2, plantation, 3032));
        works.add(work(33, 3, plantation, 3033));
        WORKS.put(STATE, works);

        sync.request(STATE, "TEST", null);
        assertThat(sync.process(STATE, "test-worker")).isTrue();
        assertThat(count("select count(*) from progress_activities")).isEqualTo(11);

        JobView j = generation.request(new GenerateRequest(STATE, "2026-2027"), null, null);
        generation.process(j.id(), "test-worker");
        JobView done = generation.job(j.id());
        assertThat(done.status()).isEqualTo(JobStatus.COMPLETED);
        package1 = done.packages().stream().filter(p -> p.packageType() == PackageType.PACKAGE_1).findFirst().orElseThrow();
        assertThat(package1.eligibleCount()).isEqualTo(11);
        assertThat(package1.samplePercent()).isEqualTo(50);
        assertThat(package1.activityCount()).isEqualTo(4 + 2); // ceil(8/2) civil + ceil(3/2) plantation
        assertThat(done.package1Count()).isEqualTo(6);

        String perType = """
                select count(*) from package_activities pa join progress_activities p on p.id = pa.progress_activity_id
                where pa.package_id = ? and pa.in_sample = true and p.activity_type_id = ?""";
        assertThat(count(perType, package1.id(), civil.typeId())).isEqualTo(4);
        assertThat(count(perType, package1.id(), plantation.typeId())).isEqualTo(2);
        // round-robin over divisions: civil sample of 4 covers all 3 divisions
        assertThat(count("""
                select count(distinct p.div_id) from package_activities pa join progress_activities p on p.id = pa.progress_activity_id
                where pa.package_id = ? and pa.in_sample = true and p.activity_type_id = ?""", package1.id(), civil.typeId()))
                .isEqualTo(3);
        assertThat(generation.activities(package1.id(), 0, 100).totalElements()).isEqualTo(6);

        // deterministic: re-running the draw yields the identical sample
        List<Long> before = jdbc.queryForList("select id from package_activities where package_id = ? and in_sample = true order by id",
                Long.class, package1.id());
        tx.executeWithoutResult(t -> dao.sample(package1.id(), 50));
        assertThat(jdbc.queryForList("select id from package_activities where package_id = ? and in_sample = true order by id", Long.class,
                package1.id())).isEqualTo(before);
    }

    @Test
    @Order(2)
    void scheduleFromApoPackageMonitorsExactlyTheSampledActivities() {
        national = user("nat.test", Role.NATIONAL_ADMIN);
        facilitator = user("fac.test", Role.FACILITATOR);

        assertThatThrownBy(() -> schedules.create(national,
                new ScheduleRequest(STATE, "Test State", null, null, LocalDate.now(), facilitator.getId(), null, null, null, null)))
                .isInstanceOf(ApiException.class).hasMessageContaining("APO package");
        assertThatThrownBy(() -> schedules.create(national,
                new ScheduleRequest(STATE + 1, "Other", null, null, LocalDate.now(), facilitator.getId(), null, null, null, package1.id())))
                .isInstanceOf(ApiException.class);

        ScheduleDto s = schedules.create(national,
                new ScheduleRequest(STATE, "Test State", null, null, LocalDate.now(), facilitator.getId(), null, null, null, package1.id()));
        assertThat(s.packageNo()).isEqualTo(1);
        assertThat(s.cycle()).isEqualTo("2026-2027");
        assertThat(s.apoPackageId()).isEqualTo(package1.id());
        assertThat(s.apoPackageName()).contains("6 activities");

        ScheduleDto run = selection.runNow(national, s.id());
        assertThat(run.status()).isEqualTo("EXECUTED");
        List<PackageSite> picked = sites.findByPackageIdOrderByDivisionNameAscLogframeCodeAscIdAsc(run.packageId());

        List<Long> sampledWorks = jdbc.queryForList("""
                select distinct p.work_id from package_activities pa join progress_activities p on p.id = pa.progress_activity_id
                where pa.package_id = ? and pa.in_sample = true order by p.work_id""", Long.class, package1.id());
        assertThat(picked).extracting(PackageSite::getWorkId).containsExactlyInAnyOrderElementsOf(sampledWorks);

        // activity rows of the sites are exactly the sampled PARIVESH activity lines
        Map<Long, List<PackageSiteActivity>> rows = siteActivities.ensure(picked);
        List<Long> refs = rows.values().stream().flatMap(List::stream).map(PackageSiteActivity::getWorkActivityRef).sorted().toList();
        List<Long> sampledLines = jdbc.queryForList("""
                select p.external_progress_id from package_activities pa join progress_activities p on p.id = pa.progress_activity_id
                where pa.package_id = ? and pa.in_sample = true order by p.external_progress_id""", Long.class, package1.id());
        assertThat(refs).isEqualTo(sampledLines);
        monitoringPackageId = run.packageId();
    }

    @Test
    @Order(3)
    void initiationDistributesWorksDivisionWiseAndTeamLeadApprovalPublishesToNational() {
        assertThatThrownBy(() -> packages.initiate(facilitator, monitoringPackageId, true))
                .isInstanceOf(ApiException.class).hasMessageContaining("field enumerator");

        AppUser lead = worker("tl.test", Role.TEAM_LEAD, null, null);
        AppUser gwA = worker("gw.a", Role.GROUND_WORKER, "Division 1", lead);
        AppUser gwB = worker("gw.b", Role.GROUND_WORKER, "Division 1", lead);
        AppUser gwC = worker("gw.c", Role.GROUND_WORKER, null, lead);

        packages.initiate(facilitator, monitoringPackageId, true);

        List<PackageSite> ps = sites.findByPackageIdOrderByDivisionNameAscLogframeCodeAscIdAsc(monitoringPackageId);
        assertThat(ps).allMatch(s -> s.getAssignedToId() != null);
        // division workers take their own division; other divisions fall back to the State pool
        assertThat(ps).filteredOn(s -> "Division 1".equals(s.getDivisionName()))
                .allMatch(s -> s.getAssignedToId().equals(gwA.getId()) || s.getAssignedToId().equals(gwB.getId()));
        assertThat(ps).filteredOn(s -> !"Division 1".equals(s.getDivisionName())).isNotEmpty();

        Map<Long, List<PackageSiteActivity>> rows = siteActivities.load(ps.stream().map(PackageSite::getId).toList());
        List<PackageSiteActivity> all = rows.values().stream().flatMap(List::stream).toList();
        assertThat(all).isNotEmpty().allMatch(r -> r.getInspectionId() != null);
        List<Inspection> forms = inspections.findAllById(all.stream().map(PackageSiteActivity::getInspectionId).toList());
        assertThat(forms).hasSize(all.size()).allMatch(i -> i.getStatus() == Inspection.Status.ASSIGNED && i.getInspector() != null);

        // a ground worker sees only the works distributed to them
        long mineA = ps.stream().filter(s -> s.getAssignedToId().equals(gwA.getId())).count();
        assertThat(packages.detail(gwA, monitoringPackageId).sites()).hasSize((int) mineA);
        assertThat(packages.detail(lead, monitoringPackageId).sites()).hasSize(ps.size());

        // ground worker submits, team lead approves -> visible to National
        Inspection first = forms.get(0);
        assertThat(inspectionService.list(national, null)).noneMatch(i -> i.getId().equals(first.getId()));
        tx.executeWithoutResult(t -> {
            Inspection i = inspections.findById(first.getId()).orElseThrow();
            i.setStatus(Inspection.Status.SUBMITTED);
        });
        inspectionService.review(lead, first.getId(), "APPROVE", "ok");
        assertThat(inspectionService.list(national, null)).anyMatch(i -> i.getId().equals(first.getId()));

        // nothing left to distribute
        assertThatThrownBy(() -> packages.distribute(facilitator, monitoringPackageId))
                .isInstanceOf(ApiException.class).hasMessageContaining("already assigned");
        assertThat(gwC.getId()).isNotNull();
    }

    AppUser worker(String name, Role role, String division, AppUser lead) {
        AppUser u = new AppUser();
        u.setUsername(name);
        u.setFullName(name);
        u.setRole(role);
        u.setStateName("Test State");
        u.setDivisionName(division);
        u.setFacilitator(facilitator);
        u.setTeamLead(lead);
        return users.save(u);
    }
}
