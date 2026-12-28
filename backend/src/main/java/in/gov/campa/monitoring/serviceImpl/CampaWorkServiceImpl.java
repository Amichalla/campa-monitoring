package in.gov.campa.monitoring.serviceImpl;

import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import in.gov.campa.monitoring.config.AppProperties;
import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.dto.InspectionDto;
import in.gov.campa.monitoring.dto.WorkDto;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.CampaWork;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.repository.CampaWorkRepository;
import in.gov.campa.monitoring.repository.InspectionRepository;
import in.gov.campa.monitoring.repository.UserRepository;
import in.gov.campa.monitoring.service.CampaWorkService;
import in.gov.campa.monitoring.service.InspectionService;
import in.gov.campa.monitoring.service.WorkActivityFormService;

/** PARIVESH CAMPA APO works: sync from getProgresStateDetail, search, and random inspection assignment. */
@Service
@Order(50)
public class CampaWorkServiceImpl implements ApplicationRunner, CampaWorkService {
    private static final Logger log = LoggerFactory.getLogger(CampaWorkServiceImpl.class);

    /** state_id used by the PARIVESH CAMPA API (probed from the live service). */
    public static final Map<Integer, String> STATES = new LinkedHashMap<>();
    static {
        String[] n = { "Andaman and Nicobar Islands", "Andhra Pradesh", "Arunachal Pradesh", "Assam", "Bihar", "Chandigarh",
                "Chhattisgarh", "Delhi", "Goa", "Gujarat", "Haryana", "Himachal Pradesh", "Jammu and Kashmir", "Jharkhand",
                "Karnataka", "Kerala", "Ladakh", null, "Madhya Pradesh", "Maharashtra", "Manipur", "Meghalaya", "Mizoram",
                null, "Odisha", null, "Punjab", "Rajasthan", "Sikkim", "Tamil Nadu", "Telangana",
                "Dadra and Nagar Haveli and Daman and Diu", "Tripura", "Uttarakhand", "Uttar Pradesh", "West Bengal" };
        for (int i = 0; i < n.length; i++) if (n[i] != null) STATES.put(i + 1, n[i]);
    }

    private static final List<Inspection.Status> OPEN = List.of(Inspection.Status.ASSIGNED, Inspection.Status.DRAFT,
            Inspection.Status.RETURNED);

    private final CampaWorkRepository works;
    private final InspectionRepository inspections;
    private final InspectionService inspectionService;
    private final UserRepository users;
    private final WorkInspectionSupport support;
    private final AppProperties props;
    private final ObjectMapper mapper;
    private final TransactionTemplate tx;
    private final EntityManager em;
    private final RestClient http;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "campa-work-sync");
        t.setDaemon(true);
        return t;
    });
    private volatile SyncStatus status = new SyncStatus(false, null, null, null, 0, 0, 0, null, null, null, null);

    private final WorkActivityFormService activityForms;
    private final WorkQueryCache cache;
    private final in.gov.campa.monitoring.config.PariveshProgressGuard guard;

    public CampaWorkServiceImpl(CampaWorkRepository works, InspectionRepository inspections,
            InspectionService inspectionService, UserRepository users, WorkInspectionSupport support,
            AppProperties props, ObjectMapper mapper, TransactionTemplate tx, EntityManager em,
            WorkActivityFormService activityForms, WorkQueryCache cache,
            in.gov.campa.monitoring.config.PariveshProgressGuard guard) {
        this.cache = cache;
        this.guard = guard;
        this.activityForms = activityForms;
        this.works = works;
        this.inspections = inspections;
        this.inspectionService = inspectionService;
        this.users = users;
        this.support = support;
        this.props = props;
        this.mapper = mapper;
        this.tx = tx;
        this.em = em;
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(Duration.ofSeconds(20));
        f.setReadTimeout(Duration.ofMinutes(5));
        this.http = RestClient.builder().requestFactory(f).build();
    }

    @Override
    public void run(ApplicationArguments args) {
        if (works.count() == 0 || works.countBySource("SAMPLE") > 0) {
            try {
                int[] n = loadSample();
                log.info("Loaded {} sample APO works (PARIVESH CAMPA, Uttarakhand): {} new, {} refreshed", n[0], n[1], n[2]);
            } catch (Exception e) {
                log.warn("Sample APO works not loaded: {}", e.getMessage());
            }
        }
    }

    // ------------------------------------------------------------------ sync

    @Override
    public SyncStatus status() {
        return status;
    }

    @Override
    public synchronized SyncStatus startSync(Integer stateId, Long divId, String finYear) {
        guard.require();
        if (status.running()) throw ApiException.badRequest("A sync is already running for " + status.stateName());
        if (stateId == null || !STATES.containsKey(stateId)) throw ApiException.badRequest("Select a valid state");
        String fy = finYear == null ? "" : finYear.trim();
        status = new SyncStatus(true, stateId, STATES.get(stateId), fy, 0, 0, 0, "LIVE",
                "Downloading APO works from PARIVESH…", Instant.now(), null);
        executor.submit(() -> runSync(stateId, divId, fy));
        return status;
    }

    @Override
    public SyncStatus syncBlocking(Integer stateId, String finYear) {
        guard.require();
        String fy = finYear == null ? "" : finYear.trim();
        synchronized (this) {
            if (status.running()) throw ApiException.badRequest("A sync is already running for " + status.stateName());
            status = new SyncStatus(true, stateId, STATES.get(stateId), fy, 0, 0, 0, "LIVE",
                    "Downloading APO works from PARIVESH…", Instant.now(), null);
        }
        runSync(stateId, null, fy);
        return status;
    }

    /** Financial years PARIVESH CAMPA has APO data for: 2018-2019 up to the current FY (April-March), oldest first. */
    public static List<String> finYearsSince2018() {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        int current = today.getMonthValue() >= 4 ? today.getYear() : today.getYear() - 1;
        List<String> out = new ArrayList<>();
        for (int y = 2018; y <= current; y++) out.add(y + "-" + (y + 1));
        return out;
    }

    private String url(Integer stateId, Long divId, String fy) {
        return UriComponentsBuilder.fromUriString(props.campa().progressUrl())
                .queryParam("state_id", stateId).queryParam("div_id", divId == null ? 0 : divId).queryParam("fin_year", fy)
                .queryParam("work_type", 0).queryParam("unit", 0).queryParam("sub_activity", 0).queryParam("activity", 0)
                .toUriString();
    }

    private void runSync(Integer stateId, Long divId, String fy) {
        int[] counts = { 0, 0, 0 };
        // PARIVESH repeats a work_id once per work-type segment; ids already saved in this run are merged, not replaced
        Set<Long> seen = new HashSet<>();
        List<String> failedYears = new ArrayList<>();
        try {
            try {
                fetchWithRetry(url(stateId, divId, fy), stateId, fy, counts, seen);
            } catch (Exception e) {
                // "all years" in one call fails (HTTP 500) for some large states: fall back to one call per year
                if (!fy.isEmpty() || counts[0] > 0) throw e;
                log.info("PARIVESH works {} all years failed ({}), fetching year by year", STATES.get(stateId), e.getMessage());
                int ok = 0;
                for (String y : finYearsSince2018()) {
                    try {
                        fetchWithRetry(url(stateId, divId, y), stateId, y, counts, seen);
                        ok++;
                    } catch (Exception ye) {
                        log.info("PARIVESH works {} {} failed ({}), fetching division by division", STATES.get(stateId), y, ye.getMessage());
                        List<String> missed = bySplit(stateId, y, counts, seen);
                        if (missed.isEmpty()) ok++;
                        else failedYears.add(y + (missed.size() == 1 && missed.get(0).equals("*") ? "" : " (" + String.join(", ", missed) + ")"));
                    }
                }
                if (ok == 0 && counts[0] == 0) throw e;
            }
            String msg = counts[0] == 0 ? "PARIVESH returned no works for this selection"
                    : "Synced " + counts[0] + " APO works from PARIVESH (" + counts[1] + " new, " + counts[2] + " updated)";
            if (!failedYears.isEmpty()) msg += "; PARIVESH failed for " + String.join(", ", failedYears);
            status = new SyncStatus(false, stateId, STATES.get(stateId), fy, counts[0], counts[1], counts[2],
                    failedYears.isEmpty() ? "LIVE" : "PARTIAL", msg, status.startedAt(), Instant.now());
        } catch (Exception e) {
            log.warn("PARIVESH CAMPA works API failed: {}", e.getMessage());
            String msg = "PARIVESH API unavailable (" + e.getMessage() + ").";
            try {
                if (works.count() == 0) {
                    int[] n = loadSample();
                    msg += " Loaded " + n[0] + " bundled sample works instead.";
                } else {
                    msg += " Existing works were kept.";
                }
            } catch (Exception ex) {
                msg += " Sample load failed: " + ex.getMessage();
            }
            status = new SyncStatus(false, stateId, STATES.get(stateId), fy, counts[0], counts[1], counts[2], "SAMPLE", msg,
                    status.startedAt(), Instant.now());
        }
    }

    /**
     * PARIVESH answers HTTP 500 for some state + year combinations (server-side). Those are fetched per division
     * (divisions known from the hierarchy or earlier syncs), and a failing division per work type.
     * @return divisions that still could not be read ("*" = no division list to split by)
     */
    private List<String> bySplit(Integer stateId, String fy, int[] counts, Set<Long> seen) {
        Set<Long> divs = new java.util.TreeSet<>(em.createQuery(
                "select distinct w.divId from CampaWork w where w.stateId = :s and w.divId is not null", Long.class)
                .setParameter("s", stateId).getResultList());
        divs.addAll(em.createQuery("select d.divId from MasterDivision d where d.stateId = :s and d.divId is not null", Long.class)
                .setParameter("s", stateId).getResultList());
        if (divs.isEmpty()) return List.of("*");
        List<Integer> types = em.createQuery(
                "select distinct w.workType from CampaWork w where w.stateId = :s and w.workType is not null", Integer.class)
                .setParameter("s", stateId).getResultList();
        List<String> missed = new ArrayList<>();
        for (Long d : divs) {
            try {
                fetchWithRetry(url(stateId, d, fy), stateId, fy, counts, seen);
            } catch (Exception de) {
                int bad = 0;
                for (Integer t : types) {
                    try {
                        fetchWithRetry(url(stateId, d, fy).replace("work_type=0", "work_type=" + t), stateId, fy, counts, seen);
                    } catch (Exception te) {
                        bad++;
                    }
                }
                if (types.isEmpty() || bad > 0) {
                    missed.add("division " + d);
                    log.info("PARIVESH works {} {} division {} failed ({} of {} work types)", STATES.get(stateId), fy, d, bad, types.size());
                }
            }
        }
        return missed;
    }

    private void fetchWithRetry(String url, Integer stateId, String fy, int[] counts, Set<Long> seen) throws Exception {
        int before = counts[0];
        for (int attempt = 1;; attempt++) {
            try {
                fetch(url, stateId, fy, counts, seen);
                return;
            } catch (Exception e) {
                // transient network errors (DNS, reset, timeout) before any row was saved: retry with back-off;
                // PARIVESH's HTTP 500 for a selection is deterministic, so it is not retried
                if (attempt >= 3 || counts[0] > before || String.valueOf(e.getMessage()).startsWith("HTTP 500")) throw e;
                log.info("PARIVESH works {} {} attempt {} failed ({}), retrying", STATES.get(stateId), fy, attempt, e.getMessage());
                Thread.sleep(5000L * attempt);
            }
        }
    }

    private void fetch(String url, Integer stateId, String fy, int[] counts, Set<Long> seen) {
        http.get().uri(url).exchange((req, res) -> {
            if (!res.getStatusCode().is2xxSuccessful()) throw new IllegalStateException("HTTP " + res.getStatusCode().value());
            parse(res.getBody(), "LIVE", batch -> {
                int[] r = upsert(batch, seen);
                counts[0] += batch.size();
                counts[1] += r[0];
                counts[2] += r[1];
                status = new SyncStatus(true, stateId, STATES.get(stateId), fy, counts[0], counts[1], counts[2], "LIVE",
                        "Saving works… " + counts[0], status.startedAt(), null);
            });
            return null;
        });
    }

    @Override
    public int refreshDivision(Integer stateId, Long divId) {
        // KML views use the work rows already stored; PARIVESH is not re-read outside package generation
        if (!guard.allowed()) return 0;
        int[] counts = { 0, 0, 0 };
        try {
            fetchDivision(url(stateId, divId, ""), new HashSet<>(), counts);
        } catch (Exception e) {
            log.info("PARIVESH division {} all-years call failed ({}), fetching year by year", divId, e.getMessage());
            // fresh id set: rows saved by the failed call are replaced (not merged) when their year is fetched again
            Set<Long> seen = new HashSet<>();
            for (String fy : finYearsSince2018()) {
                try {
                    fetchDivision(url(stateId, divId, fy), seen, counts);
                } catch (Exception x) {
                    log.info("PARIVESH division {} {} failed: {}", divId, fy, x.getMessage());
                }
            }
        }
        return counts[0];
    }

    private void fetchDivision(String url, Set<Long> seen, int[] counts) {
        http.get().uri(url).exchange((req, res) -> {
            if (!res.getStatusCode().is2xxSuccessful()) throw new IllegalStateException("HTTP " + res.getStatusCode().value());
            parse(res.getBody(), "LIVE", batch -> {
                upsert(batch, seen);
                counts[0] += batch.size();
            });
            return null;
        });
    }

    @Transactional
    @Override
    public int purgeSample() {
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        cache.invalidate();
                    }
                });
        return em.createQuery("delete from CampaWork w where w.source = 'SAMPLE'"
                + " and not exists (select i.id from Inspection i where i.work.workId = w.workId)"
                + " and not exists (select s.id from PackageSite s where s.workId = w.workId)").executeUpdate();
    }

    @Override
    public int[] loadSample() throws Exception {
        int[] counts = { 0, 0, 0 };
        Set<Long> seen = new HashSet<>();
        try (InputStream in = new ClassPathResource("seed/campa-works-sample.json").getInputStream()) {
            parse(in, "SAMPLE", batch -> {
                int[] r = upsert(batch, seen);
                counts[0] += batch.size();
                counts[1] += r[0];
                counts[2] += r[1];
            });
        }
        return counts;
    }

    @Override
    public void parse(InputStream in, String source, Consumer<List<CampaWork>> sink) throws java.io.IOException {
        List<CampaWork> batch = new ArrayList<>();
        try (JsonParser p = mapper.getFactory().createParser(in)) {
            while (p.nextToken() != null) {
                if (p.currentToken() != JsonToken.FIELD_NAME || !"consApoWorkList".equals(p.currentName())) continue;
                if (p.nextToken() != JsonToken.START_OBJECT) break;
                while (p.nextToken() == JsonToken.FIELD_NAME) {
                    String main = p.currentName().trim();
                    if (p.nextToken() != JsonToken.START_OBJECT) {
                        p.skipChildren();
                        continue;
                    }
                    while (p.nextToken() == JsonToken.FIELD_NAME) {
                        String head = p.currentName().trim();
                        if (p.nextToken() != JsonToken.START_ARRAY) {
                            p.skipChildren();
                            continue;
                        }
                        while (p.nextToken() == JsonToken.START_OBJECT) {
                            JsonNode n = mapper.readTree(p);
                            CampaWork w = toWork(main, head, n, source);
                            if (w != null) batch.add(w);
                            if (batch.size() >= 400) {
                                sink.accept(batch);
                                batch = new ArrayList<>();
                            }
                        }
                    }
                }
                break;
            }
        }
        if (!batch.isEmpty()) sink.accept(batch);
    }

    /**
     * Saves one parsed batch. {@code seen} holds work ids already written earlier in the same sync run: PARIVESH lists
     * a work once per work-type segment (disjoint activities, own amounts), so a repeat is merged into the saved row
     * instead of overwriting it. Ids from earlier runs are simply replaced, so re-syncing never double counts.
     */
    private int[] upsert(List<CampaWork> batch, Set<Long> seen) {
        Map<Long, CampaWork> unique = new LinkedHashMap<>();
        for (CampaWork w : batch) unique.merge(w.getWorkId(), w, this::combine);
        int[] r = { 0, 0 };
        tx.executeWithoutResult(s -> {
            Set<Long> existing = new HashSet<>();
            Set<Long> live = new HashSet<>();
            works.findAllById(unique.keySet()).forEach(w -> {
                existing.add(w.getWorkId());
                if ("LIVE".equals(w.getSource())) live.add(w.getWorkId());
                if (seen.contains(w.getWorkId())) unique.put(w.getWorkId(), combine(w, unique.get(w.getWorkId())));
            });
            // bundled sample data never overwrites works already synced live from PARIVESH
            unique.values().removeIf(w -> "SAMPLE".equals(w.getSource()) && live.contains(w.getWorkId()));
            for (CampaWork w : unique.values()) {
                if (existing.contains(w.getWorkId())) {
                    w.setFresh(false);
                    if (!seen.contains(w.getWorkId())) r[1]++;
                } else {
                    r[0]++;
                }
            }
            works.saveAll(unique.values());
            em.flush();
            em.clear();
        });
        cache.invalidate();
        seen.addAll(unique.keySet());
        return r;
    }

    @Override
    public CampaWork combine(CampaWork a, CampaWork b) {
        b.setQuantity(add(a.getQuantity(), b.getQuantity()));
        b.setApprovedPhysical(add(a.getApprovedPhysical(), b.getApprovedPhysical()));
        b.setCarriedOut(add(a.getCarriedOut(), b.getCarriedOut()));
        b.setFundNational(add(a.getFundNational(), b.getFundNational()));
        b.setTotalCosting(add(a.getTotalCosting(), b.getTotalCosting()));
        b.setUtilisedFund(add(a.getUtilisedFund(), b.getUtilisedFund()));
        ArrayNode acts = mapper.createArrayNode();
        Set<Long> ids = new HashSet<>();
        for (String json : new String[] { a.getActivitiesJson(), b.getActivitiesJson() }) {
            try {
                for (JsonNode x : mapper.readTree(json == null ? "[]" : json)) {
                    if (ids.add(x.path("id").asLong())) acts.add(x);
                }
            } catch (Exception e) {
                // unreadable list: keep what was collected
            }
        }
        int kml = 0;
        for (JsonNode x : acts) kml += x.path("kml").size();
        b.setActivitiesJson(acts.toString());
        b.setActivityCount(acts.size());
        b.setKmlCount(kml);
        if (a.getWorkTypeName() != null && !a.getWorkTypeName().equals(b.getWorkTypeName())) {
            Set<String> names = new java.util.LinkedHashSet<>(Arrays.asList(a.getWorkTypeName().split(", ")));
            if (b.getWorkTypeName() != null) names.add(b.getWorkTypeName());
            b.setWorkTypeName(cut(String.join(", ", names), 200));
        }
        if (b.getLatitude() == null) b.setLatitude(a.getLatitude());
        if (b.getLongitude() == null) b.setLongitude(a.getLongitude());
        b.setDataAvailable(a.isDataAvailable() || b.isDataAvailable());
        b.setLogframeCode(support.logframeCode(b.getMajorheadName(), b.getMainName(), b.getWorkTypeName(), acts));
        return b;
    }

    private static Double add(Double a, Double b) {
        if (a == null) return b;
        if (b == null) return a;
        return a + b;
    }

    @Override
    public CampaWork toWork(String main, String head, JsonNode n, String source) {
        Long id = lng(n.path("work_id"));
        if (id == null) return null;
        CampaWork w = new CampaWork();
        w.setWorkId(id);
        w.setWorkCode(txt(n, "work_generated_id", "W-" + id));
        w.setStateId(intv(n.path("state_id")));
        w.setStateName(txt(n, "state_name", null));
        w.setDivId(lng(n.path("div_id")));
        w.setDivisionName(txt(n, "division_name", null));
        w.setMainName(cut(main.isEmpty() ? txt(n, "main_name", "") : main, 400));
        w.setMajorheadName(cut(head.isEmpty() ? txt(n, "majorhead_name", "") : head, 400));
        w.setMajorId(intv(n.path("major_id")));
        w.setMajorheadId(intv(n.path("majorhead_id")));
        w.setFinYear(txt(n, "financial_year", null));
        w.setWorkType(intv(n.path("work_type")));
        w.setWorkTypeName(cut(txt(n, "work_type_name", null), 200));
        w.setUnitId(intv(n.path("unit_id")));
        w.setUnitHeading(txt(n, "unit_heading", null));
        w.setQuantity(WorkInspectionSupport.dbl(n.path("quantity")));
        w.setApprovedPhysical(WorkInspectionSupport.dbl(n.path("approved_physical_ha")));
        w.setCarriedOut(WorkInspectionSupport.dbl(n.path("activity_carried_out_ha")));
        w.setFundNational(WorkInspectionSupport.dbl(n.path("fund_national_campa")));
        w.setTotalCosting(WorkInspectionSupport.dbl(n.path("total_cousting")));
        w.setUtilisedFund(WorkInspectionSupport.dbl(n.path("utilised_fund")));
        w.setLatitude(WorkInspectionSupport.dbl(n.path("latitude")));
        w.setLongitude(WorkInspectionSupport.dbl(n.path("longitude")));
        w.setMaintenanceYear(intv(n.path("maintenance_year")));
        w.setDataAvailable(n.path("is_data_available").asBoolean(false));
        ArrayNode acts = activities(n.path("activity_list"));
        int kml = 0;
        for (JsonNode a : acts) kml += a.path("kml").size();
        w.setActivitiesJson(acts.toString());
        w.setActivityCount(acts.size());
        w.setKmlCount(kml);
        w.setLogframeCode(support.logframeCode(w.getMajorheadName(), w.getMainName(), w.getWorkTypeName(), acts));
        w.setSource(source);
        w.setSyncedAt(Instant.now());
        return w;
    }

    /** activity_list arrives as a JSON string; normalise it to a compact array. */
    private ArrayNode activities(JsonNode raw) {
        ArrayNode out = mapper.createArrayNode();
        JsonNode list = raw;
        try {
            if (raw.isTextual()) list = mapper.readTree(raw.asText());
        } catch (Exception e) {
            return out;
        }
        if (list == null || !list.isArray()) return out;
        for (JsonNode a : list) {
            ObjectNode o = out.addObject();
            o.put("id", a.path("id").asLong());
            o.put("name", a.path("activity_name").asText("").trim());
            o.put("description", a.path("description").isNull() ? "" : a.path("description").asText("").trim());
            putNum(o, "quantity", a.path("quantity"));
            putNum(o, "approvedPhysical", a.path("approved_physical_ha"));
            putNum(o, "carriedOut", a.path("activity_carried_out_ha"));
            putNum(o, "costing", a.path("costing"));
            putNum(o, "fundNational", a.path("fund_national_campa"));
            putNum(o, "utilisedFund", a.path("utilised_fund"));
            ArrayNode k = o.putArray("kml");
            for (JsonNode d : a.path("additional_kml_doc")) {
                ObjectNode x = k.addObject();
                x.put("uuid", d.path("uuid").asText(null));
                x.put("name", d.path("document_name").asText(null));
                x.put("version", d.path("version").asText(null));
                // needed to download the file from PARIVESH DMS (okm/downloadDocument)
                if (d.path("document_mapping_id").canConvertToLong()) x.put("mappingId", d.path("document_mapping_id").asLong());
                x.put("refId", d.path("ref_id").asText(null));
                x.put("refType", d.path("type").asText(null));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ search

    @Override
    public Specification<CampaWork> spec(Filter f) {
        return (root, query, cb) -> predicate(root, query, cb, f);
    }

    private Predicate predicate(Root<CampaWork> root, CriteriaQuery<?> query, CriteriaBuilder cb, Filter f) {
        List<Predicate> p = new ArrayList<>();
        if (f.stateId() != null) p.add(cb.equal(root.get("stateId"), f.stateId()));
        if (f.divId() != null) p.add(cb.equal(root.get("divId"), f.divId()));
        if (f.divIds() != null) p.add(f.divIds().isEmpty() ? cb.disjunction() : root.get("divId").in(f.divIds()));
        if (notBlank(f.finYear())) p.add(cb.equal(root.get("finYear"), f.finYear()));
        if (notBlank(f.mainName())) p.add(cb.equal(root.get("mainName"), f.mainName()));
        if (notBlank(f.majorheadName())) p.add(cb.equal(root.get("majorheadName"), f.majorheadName()));
        if (notBlank(f.workType())) p.add(cb.equal(root.get("workTypeName"), f.workType()));
        if (notBlank(f.logframeCode())) p.add(cb.equal(root.get("logframeCode"), f.logframeCode()));
        if (Boolean.TRUE.equals(f.onlyAvailable())) p.add(cb.isTrue(root.get("dataAvailable")));
        if (notBlank(f.q())) {
            String like = "%" + f.q().trim().toLowerCase() + "%";
            p.add(cb.or(cb.like(cb.lower(root.get("workCode")), like), cb.like(cb.lower(root.get("divisionName")), like),
                    cb.like(cb.lower(root.get("majorheadName")), like)));
        }
        if (notBlank(f.inspected())) {
            Subquery<Long> sq = query.subquery(Long.class);
            Root<Inspection> i = sq.from(Inspection.class);
            sq.select(i.get("id")).where(cb.equal(i.get("work").get("workId"), root.get("workId")));
            p.add("YES".equalsIgnoreCase(f.inspected()) ? cb.exists(sq) : cb.not(cb.exists(sq)));
        }
        return cb.and(p.toArray(Predicate[]::new));
    }

    @Transactional(readOnly = true)
    @Override
    public PageResult search(Filter f, int page, int size, boolean approvedOnly) {
        size = Math.max(5, Math.min(200, size));
        page = Math.max(0, page);
        // totals carry the filtered row count, so the page query needs no separate count(*) scan
        Totals totals = cache.get("totals|" + inspectionSignature() + "|" + f, () -> totals(f));
        List<CampaWork> content = List.of();
        if (totals.works() > (long) page * size) {
            // sort and page on the ids only (index-only), then load just this page's rows with their activity JSON
            CriteriaBuilder cb = em.getCriteriaBuilder();
            CriteriaQuery<Long> q = cb.createQuery(Long.class);
            Root<CampaWork> root = q.from(CampaWork.class);
            q.select(root.get("workId")).where(predicate(root, q, cb, f)).orderBy(cb.asc(root.get("divisionName")),
                    cb.asc(root.get("majorheadName")), cb.asc(root.get("workCode")));
            List<Long> ids = em.createQuery(q).setFirstResult(page * size).setMaxResults(size).getResultList();
            Map<Long, CampaWork> byId = new HashMap<>();
            works.findAllById(ids).forEach(w -> byId.put(w.getWorkId(), w));
            content = ids.stream().map(byId::get).filter(java.util.Objects::nonNull).toList();
        }
        Map<Long, WorkDto.InspectionRef> refs = refs(content.stream().map(CampaWork::getWorkId).toList(), approvedOnly);
        List<WorkDto> items = content.stream().map(w -> WorkDto.of(w, refs.get(w.getWorkId()), support.activities(w))).toList();
        return new PageResult(items, totals.works(), page, size, totals);
    }

    /** Changes when inspections are added or removed: the "inspected" filter and counts depend on them. */
    private String inspectionSignature() {
        Object[] r = em.createQuery("select count(i), max(i.id) from Inspection i", Object[].class).getSingleResult();
        return r[0] + ":" + r[1];
    }

    @Transactional(readOnly = true)
    @Override
    public WorkDto get(Long id, boolean approvedOnly) {
        CampaWork w = works.findById(id).orElseThrow(() -> ApiException.notFound("APO work"));
        return WorkDto.of(w, refs(List.of(id), approvedOnly).get(id), support.activities(w));
    }

    private Map<Long, WorkDto.InspectionRef> refs(List<Long> ids, boolean approvedOnly) {
        Map<Long, WorkDto.InspectionRef> m = new HashMap<>();
        if (ids.isEmpty()) return m;
        for (Object[] r : inspections.byWorks(ids)) {
            if (approvedOnly && !"APPROVED".equals(String.valueOf(r[2]))) continue;
            Long wid = (Long) r[0];
            int count = m.containsKey(wid) ? m.get(wid).count() + 1 : 1;
            m.put(wid, new WorkDto.InspectionRef((Long) r[1], String.valueOf(r[2]), (Double) r[3], (String) r[4], count));
        }
        return m;
    }

    private Totals totals(Filter f) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Tuple> q = cb.createTupleQuery();
        Root<CampaWork> root = q.from(CampaWork.class);
        q.multiselect(cb.count(root), cb.sum(root.<Double>get("fundNational")), cb.sum(root.<Double>get("utilisedFund")))
                .where(predicate(root, q, cb, f));
        Tuple t = em.createQuery(q).getSingleResult();
        Filter fi = new Filter(f.stateId(), f.divId(), f.finYear(), f.mainName(), f.majorheadName(), f.workType(),
                f.logframeCode(), f.q(), f.onlyAvailable(), "YES", f.divIds());
        long inspected = notBlank(f.inspected()) ? ("YES".equalsIgnoreCase(f.inspected()) ? t.get(0, Long.class) : 0)
                : works.count(spec(fi));
        return new Totals(t.get(0, Long.class), t.get(1) == null ? 0 : ((Number) t.get(1)).doubleValue(),
                t.get(2) == null ? 0 : ((Number) t.get(2)).doubleValue(), inspected);
    }

    @Override
    public Map<String, Object> facets(Integer stateId) {
        return facets(new Filter(stateId, null, null, null, null, null, null, null, null, null, null));
    }

    @Transactional(readOnly = true)
    @Override
    public Map<String, Object> facets(Filter f) {
        return cache.get("facets|" + (notBlank(f.inspected()) ? inspectionSignature() : "") + "|" + f, () -> loadFacets(f));
    }

    private Map<String, Object> loadFacets(Filter f) {
        Integer stateId = f.stateId();
        Map<String, Long> counts = new HashMap<>();
        for (Object[] r : stateCounts()) counts.put(String.valueOf(r[0]), (Long) r[2]);
        List<Map<String, Object>> states = new ArrayList<>();
        STATES.forEach((id, name) -> states.add(Map.of("id", id, "name", name, "works", counts.getOrDefault(String.valueOf(id), 0L))));
        List<Map<String, Object>> divisions = new ArrayList<>();
        if (stateId != null) {
            Map<Object, Long> perDiv = new HashMap<>();
            Filter noDiv = new Filter(stateId, null, f.finYear(), f.mainName(), f.majorheadName(), f.workType(), f.logframeCode(),
                    null, f.onlyAvailable(), f.inspected(), null);
            grouped("divId", noDiv).forEach(r -> perDiv.put(r[0], (Long) r[1]));
            for (Object[] r : works.divisions(stateId))
                divisions.add(Map.of("id", r[0] == null ? 0 : r[0], "name", r[1] == null ? "-" : r[1],
                        "works", perDiv.getOrDefault(r[0], 0L)));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("states", states);
        m.put("divisions", divisions);
        m.put("finYears", values("finYear", without(f, "finYear")));
        m.put("mainNames", values("mainName", without(f, "mainName")));
        m.put("majorheads", values("majorheadName", without(f, "majorheadName")));
        m.put("workTypes", values("workTypeName", without(f, "workType")));
        m.put("weights", WorkInspectionSupport.WEIGHTS);
        return java.util.Collections.unmodifiableMap(m);
    }

    @Override
    public List<Object[]> stateCounts() {
        return cache.get("stateCounts", works::stateCounts);
    }

    @Override
    public List<Object[]> stateFinance() {
        return cache.get("stateFinance", works::stateFinance);
    }

    @Override
    public List<Object[]> areaByState() {
        return cache.get("areaByState", works::areaByState);
    }

    private static Filter without(Filter f, String field) {
        return new Filter(f.stateId(), f.divId(), "finYear".equals(field) ? null : f.finYear(),
                "mainName".equals(field) ? null : f.mainName(), "majorheadName".equals(field) ? null : f.majorheadName(),
                "workType".equals(field) ? null : f.workType(), f.logframeCode(), null, f.onlyAvailable(), f.inspected(), f.divIds());
    }

    private List<Map<String, Object>> values(String field, Filter f) {
        return grouped(field, f).stream().filter(r -> r[0] != null && !String.valueOf(r[0]).isBlank())
                .map(r -> Map.<String, Object>of("value", r[0], "count", r[1])).toList();
    }

    private List<Object[]> grouped(String field, Filter f) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Object[]> q = cb.createQuery(Object[].class);
        Root<CampaWork> root = q.from(CampaWork.class);
        q.multiselect(root.get(field), cb.count(root)).where(predicate(root, q, cb, f)).groupBy(root.get(field))
                .orderBy(cb.asc(root.get(field)));
        return em.createQuery(q).getResultList();
    }

    // ------------------------------------------------------------------ random assignment

    @Override
    public List<AppUser> pool(AppUser actor) {
        List<AppUser> all = switch (actor.getRole()) {
            case FACILITATOR -> users.findByFacilitatorIdOrderByRoleAscFullNameAsc(actor.getId());
            case TEAM_LEAD -> users.findByTeamLeadIdOrderByFullNameAsc(actor.getId());
            default -> List.of();
        };
        return all.stream().filter(AppUser::isActive)
                .filter(u -> u.getRole() == Role.GROUND_WORKER || u.getRole() == Role.TEAM_LEAD).toList();
    }

    @Transactional
    @Override
    public RandomResult randomAssign(AppUser actor, RandomRequest r) {
        if (actor.getRole() != Role.FACILITATOR)
            throw ApiException.forbidden("Random assignment is done by the facilitator");
        if (r.count() < 1 || r.count() > 200) throw ApiException.badRequest("Number of works must be between 1 and 200");
        List<AppUser> pool = r.assigneeIds() == null || r.assigneeIds().isEmpty() ? pool(actor)
                : r.assigneeIds().stream().map(id -> inspectionService.resolveInspector(actor, id)).toList();
        if (pool.isEmpty()) throw ApiException.badRequest("No team leads or field enumerators available in your team");

        Filter base = r.filter() == null ? new Filter(null, null, null, null, null, null, null, null, true, null, null) : r.filter();
        Filter f = new Filter(base.stateId(), base.divId(), base.finYear(), base.mainName(), base.majorheadName(),
                base.workType(), base.logframeCode(), base.q(), true, r.includeInspected() ? null : "NO", base.divIds());
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Tuple> q = cb.createTupleQuery();
        Root<CampaWork> root = q.from(CampaWork.class);
        q.multiselect(root.get("workId"), root.get("majorheadName")).where(predicate(root, q, cb, f))
                .orderBy(cb.asc(root.get("workId")));
        List<Tuple> cands = em.createQuery(q).getResultList();
        if (cands.isEmpty()) throw ApiException.badRequest("No un-inspected APO works match the selection");

        long seed = r.seed() != null ? r.seed() : 100000 + new java.security.SecureRandom().nextInt(900000);
        Random rnd = new Random(seed);
        List<Long> picked = new ArrayList<>();
        if (r.stratify()) {
            Map<String, List<Long>> strata = new LinkedHashMap<>();
            for (Tuple t : cands) strata.computeIfAbsent(t.get(1, String.class), k -> new ArrayList<>()).add(t.get(0, Long.class));
            List<List<Long>> groups = new ArrayList<>(strata.values());
            groups.forEach(g -> Collections.shuffle(g, rnd));
            Collections.shuffle(groups, rnd);
            for (int round = 0; picked.size() < r.count(); round++) {
                boolean any = false;
                for (List<Long> g : groups) {
                    if (round < g.size() && picked.size() < r.count()) {
                        picked.add(g.get(round));
                        any = true;
                    }
                }
                if (!any) break;
            }
        } else {
            List<Long> ids = new ArrayList<>(cands.stream().map(t -> t.get(0, Long.class)).toList());
            Collections.shuffle(ids, rnd);
            picked.addAll(ids.subList(0, Math.min(r.count(), ids.size())));
        }

        Map<Long, Integer> load = new HashMap<>();
        pool.forEach(u -> load.put(u.getId(), 0));
        for (Object[] x : inspections.openLoad(load.keySet(), OPEN)) load.put((Long) x[0], ((Long) x[1]).intValue());
        Map<Long, double[]> drawn = new LinkedHashMap<>();
        List<Assigned> out = new ArrayList<>();
        for (Long wid : picked) {
            CampaWork w = works.findById(wid).orElseThrow();
            int min = pool.stream().mapToInt(u -> load.get(u.getId())).min().orElse(0);
            List<AppUser> least = pool.stream().filter(u -> load.get(u.getId()) == min).toList();
            AppUser who = least.get(rnd.nextInt(least.size()));
            List<Inspection> made = activityForms.assignAll(actor, w, who, r.dueDate(), "RANDOM", seed);
            if (made.isEmpty()) continue;
            Inspection i = made.get(0);
            load.merge(who.getId(), 1, Integer::sum);
            double wt = WorkInspectionSupport.weight(w);
            drawn.computeIfAbsent(who.getId(), k -> new double[2]);
            drawn.get(who.getId())[0]++;
            drawn.get(who.getId())[1] += wt;
            out.add(new Assigned(i.getId(), InspectionDto.codeOf(i), wid, w.getWorkCode(), w.getMajorheadName(),
                    w.getDivisionName(), who.getId(), who.getFullName(), wt));
        }
        double totalW = drawn.values().stream().mapToDouble(d -> d[1]).sum();
        List<Map<String, Object>> per = new ArrayList<>();
        for (AppUser u : pool) {
            double[] d = drawn.getOrDefault(u.getId(), new double[2]);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("userId", u.getId());
            m.put("name", u.getFullName());
            m.put("role", u.getRole().getLabel());
            m.put("works", (int) d[0]);
            m.put("weight", Math.round(d[1] * 100) / 100.0);
            m.put("weightagePct", totalW == 0 ? 0 : Math.round(d[1] * 1000 / totalW) / 10.0);
            m.put("openLoad", load.get(u.getId()));
            per.add(m);
        }
        per.sort(Comparator.comparing(m -> -((Number) m.get("weight")).doubleValue()));
        return new RandomResult(seed, cands.size(), pool.size(), out, per);
    }

    // ------------------------------------------------------------------ helpers

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static String txt(JsonNode n, String k, String def) {
        JsonNode v = n.path(k);
        return v.isMissingNode() || v.isNull() || v.asText().isBlank() ? def : v.asText().trim();
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    private static Long lng(JsonNode n) {
        Double d = WorkInspectionSupport.dbl(n);
        return d == null ? null : d.longValue();
    }

    private static Integer intv(JsonNode n) {
        Double d = WorkInspectionSupport.dbl(n);
        return d == null ? null : d.intValue();
    }

    private static void putNum(ObjectNode o, String k, JsonNode v) {
        Double d = WorkInspectionSupport.dbl(v);
        if (d == null) o.putNull(k);
        else o.put(k, d);
    }
}
