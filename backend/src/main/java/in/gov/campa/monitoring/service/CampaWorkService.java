package in.gov.campa.monitoring.service;

import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Consumer;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.data.jpa.domain.Specification;

import in.gov.campa.monitoring.dto.WorkDto;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.CampaWork;

/**
 * PARIVESH CAMPA APO works: sync from getProgresStateDetail, search, and random inspection assignment.
 */
public interface CampaWorkService {

    record SyncStatus(boolean running, Integer stateId, String stateName, String finYear, int processed, int created, int updated, String source, String message, Instant startedAt, Instant finishedAt) {
    }

    record Filter(Integer stateId, Long divId, String finYear, String mainName, String majorheadName, String workType, String logframeCode, String q, Boolean onlyAvailable, String inspected, List<Long> divIds) {
    }

    record Totals(long works, double fundNational, double utilisedFund, long inspected) {
    }

    record PageResult(List<WorkDto> items, long total, int page, int size, Totals totals) {
    }

    record RandomRequest(Filter filter, int count, List<Long> assigneeIds, boolean stratify, LocalDate dueDate, Long seed, boolean includeInspected) {
    }

    record Assigned(Long inspectionId, String code, Long workId, String workCode, String majorhead, String division, Long inspectorId, String inspectorName, double weight) {
    }

    record RandomResult(long seed, int candidates, int poolSize, List<Assigned> assignments, List<Map<String, Object>> perPerson) {
    }

    SyncStatus status();

    /**
     * Starts a background sync of one state from PARIVESH; falls back to the bundled sample on failure.
     */
    SyncStatus startSync(Integer stateId, Long divId, String finYear);

    /**
     * Same as {@link #startSync} but runs on the caller's thread (nightly job).
     */
    SyncStatus syncBlocking(Integer stateId, String finYear);

    /**
     * Re-downloads one division (all years) outside the State sync, so its rows pick up fields added to the
     * normaliser later (e.g. the KML document mapping ids). Rows are replaced in place - nothing is double counted.
     */
    int refreshDivision(Integer stateId, Long divId);

    /**
     * Drops bundled sample works that a full live sync did not return (and nothing references).
     */
    int purgeSample();

    int[] loadSample() throws Exception;

    /**
     * Streams data.consApoWorkList.{main head}.{major head}[] without loading the whole (30+ MB) response.
     */
    void parse(InputStream in, String source, Consumer<List<CampaWork>> sink) throws java.io.IOException;

    /**
     * Folds segment {@code a} into {@code b} (same work_id): amounts and areas add up, activity lists are joined.
     */
    CampaWork combine(CampaWork a, CampaWork b);

    CampaWork toWork(String main, String head, JsonNode n, String source);

    Specification<CampaWork> spec(Filter f);

    PageResult search(Filter f, int page, int size, boolean approvedOnly);

    WorkDto get(Long id, boolean approvedOnly);

    Map<String, Object> facets(Integer stateId);

    /**
     * Filter options that cascade: each list holds only the values present in works matching every <i>other</i>
     * selected filter, with the number of works for each value.
     */
    Map<String, Object> facets(Filter f);

    /**
     * stateId, stateName, works - cached, the group-by scans every work.
     */
    List<Object[]> stateCounts();

    /**
     * stateId, stateName, works, total costing, utilised, fund approved by National CAMPA - cached.
     */
    List<Object[]> stateFinance();

    /**
     * stateId, treated area (ha) - cached.
     */
    List<Object[]> areaByState();

    /**
     * People an actor may assign to: a facilitator's team leads and ground workers (team leads can take activities too),
     * or a team lead's ground workers.
     */
    List<AppUser> pool(AppUser actor);

    /**
     * Random sampling of APO works (optionally stratified by major head) and random allocation to ground workers.
     * Each work goes to a randomly chosen member among those with the lowest open workload, so the draw stays
     * random but balanced. The seed is returned and stored on each inspection for audit / reproducibility.
     */
    RandomResult randomAssign(AppUser actor, RandomRequest r);
}
