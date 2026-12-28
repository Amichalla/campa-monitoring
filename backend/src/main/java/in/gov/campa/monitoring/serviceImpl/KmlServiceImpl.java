package in.gov.campa.monitoring.serviceImpl;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import jakarta.persistence.EntityManager;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryCollection;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.io.WKTReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.CampaWork;
import in.gov.campa.monitoring.jpa.KmlDoc;
import in.gov.campa.monitoring.repository.CampaWorkRepository;
import in.gov.campa.monitoring.repository.KmlDocRepository;
import in.gov.campa.monitoring.service.CampaWorkService;
import in.gov.campa.monitoring.service.KmlService;

/**
 * KML boundaries of APO work activities: downloads the files from PARIVESH DMS (same call the PARIVESH portal makes),
 * parses them, and finds every other activity / work whose boundary is the same or overlaps (area of overlap and %).
 * A division's KMLs are indexed in the background the first time one of its boundaries is opened.
 */
@Service
public class KmlServiceImpl implements KmlService {
    private static final Logger log = LoggerFactory.getLogger(KmlServiceImpl.class);
    /** Overlaps smaller than this (m²) are digitising noise along a shared edge, not a real overlap. */
    public static final double MIN_OVERLAP_M2 = 50;
    private static final int MAX_BYTES = 10 * 1024 * 1024;
    private static final Duration RETRY_FAILED = Duration.ofHours(6);
    private static final Duration REINDEX_AFTER = Duration.ofHours(12);

    private final KmlDocRepository docs;
    private final CampaWorkRepository works;
    private final CampaWorkService workService;
    private final ObjectMapper mapper;
    private final EntityManager em;
    private final RestClient http;
    private final String downloadUrl;

    private final ExecutorService downloads = Executors.newFixedThreadPool(6, daemon("kml-download"));
    private final ExecutorService coordinator = Executors.newFixedThreadPool(2, daemon("kml-index"));
    private final Map<Long, Progress> progress = new ConcurrentHashMap<>();
    private final Map<String, Geometry> geomCache = Collections.synchronizedMap(new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Geometry> e) {
            return size() > 5000;
        }
    });

    public KmlServiceImpl(KmlDocRepository docs, CampaWorkRepository works, CampaWorkService workService, ObjectMapper mapper,
            EntityManager em, @Value("${app.campa.kml-url:https://parivesh.nic.in/dms/okm/downloadDocument}") String downloadUrl) {
        this.docs = docs;
        this.works = works;
        this.workService = workService;
        this.mapper = mapper;
        this.em = em;
        this.downloadUrl = downloadUrl;
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(Duration.ofSeconds(15));
        f.setReadTimeout(Duration.ofSeconds(20));
        this.http = RestClient.builder().requestFactory(f).build();
    }

    @PreDestroy
    public void stop() {
        downloads.shutdownNow();
        coordinator.shutdownNow();
    }

    private static java.util.concurrent.ThreadFactory daemon(String name) {
        AtomicInteger n = new AtomicInteger();
        return r -> {
            Thread t = new Thread(r, name + "-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
    }

    // ------------------------------------------------------------------ DTOs


    // ------------------------------------------------------------------ public API

    @Override
    public WorkKml forWork(Long workId, boolean withMoney) {
        CampaWork w = works.findById(workId).orElseThrow(() -> ApiException.notFound("Work"));
        List<DocRef> refs = refsOf(w);
        if (refs.stream().anyMatch(r -> r.mappingId() == null)) {
            workService.refreshDivision(w.getStateId(), w.getDivId());
            w = works.findById(workId).orElse(w);
            refs = refsOf(w);
        }
        CampaWork fw = w;
        List<CompletableFuture<KmlDoc>> jobs = new ArrayList<>();
        Set<String> uniq = new HashSet<>();
        for (DocRef r : refs)
            if (uniq.add(r.uuid())) jobs.add(CompletableFuture.supplyAsync(() -> ensure(r, fw), downloads));
        List<KmlDetail> out = new ArrayList<>();
        // answer within a few seconds: files still downloading are stored in the background and shown on the next view
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(4000);
        for (CompletableFuture<KmlDoc> j : jobs) {
            KmlDoc d;
            try {
                d = j.get(Math.max(0, deadline - System.nanoTime()), java.util.concurrent.TimeUnit.NANOSECONDS);
            } catch (java.util.concurrent.TimeoutException slow) {
                continue;
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            } catch (java.util.concurrent.ExecutionException failed) {
                continue;
            }
            if (d != null) out.add(detail(d, withMoney, true));
        }
        indexDivision(w.getStateId(), w.getDivId());
        return new WorkKml(w.getWorkId(), w.getWorkCode(), w.getDivisionName(), w.getFinYear(), out, progressOf(w.getDivId()));
    }

    @Override
    public KmlDetail get(String uuid, Long workIdHint, boolean withMoney) {
        KmlDoc d = docs.findById(uuid).orElse(null);
        if (d == null || retryable(d)) {
            CampaWork w = locate(uuid, workIdHint);
            DocRef r = refOf(w, uuid);
            if (r.mappingId() == null) {
                workService.refreshDivision(w.getStateId(), w.getDivId());
                w = works.findById(w.getWorkId()).orElse(w);
                r = refOf(w, uuid);
            }
            d = ensure(r, w);
        }
        if (d.getDivId() != null) indexDivision(d.getStateId(), d.getDivId());
        return detail(d, withMoney, true);
    }

    @Override
    public Overlaps overlaps(String uuid, boolean withMoney) {
        KmlDoc d = docs.findById(uuid).orElseThrow(() -> ApiException.notFound("KML"));
        return overlapsOf(d, withMoney);
    }

    @Override
    public KmlDoc raw(String uuid) {
        KmlDoc d = docs.findById(uuid).orElseThrow(() -> ApiException.notFound("KML"));
        if (d.getContent() == null) throw ApiException.badRequest("The KML file could not be downloaded from PARIVESH");
        return d;
    }

    @Override
    public IndexProgress progressOf(Long divId) {
        Progress p = divId == null ? null : progress.get(divId);
        return p == null ? null : p.view();
    }

    @Override
    public int indexState(Integer stateId) {
        List<Long> divs = em.createQuery("select distinct w.divId from CampaWork w where w.stateId = :s and w.kmlCount > 0",
                Long.class).setParameter("s", stateId).getResultList();
        for (Long d : divs) indexDivision(stateId, d);
        return divs.size();
    }

    @Override
    public Map<String, Object> stats() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("indexed", docs.countByStatus("OK"));
        m.put("empty", docs.countByStatus("EMPTY"));
        m.put("failed", docs.countByStatus("ERROR"));
        m.put("divisionsRunning", progress.values().stream().filter(p -> p.running).count());
        m.put("divisionsDone", progress.values().stream().filter(p -> !p.running).count());
        return m;
    }

    // ------------------------------------------------------------------ indexing

    private static final class Progress {
        final Long divId;
        final String divisionName;
        volatile int total;
        final AtomicInteger done = new AtomicInteger();
        final AtomicInteger failed = new AtomicInteger();
        volatile boolean running = true;
        volatile Instant finishedAt;

        public Progress(Long divId, String divisionName) {
            this.divId = divId;
            this.divisionName = divisionName;
        }

        public IndexProgress view() {
            return new IndexProgress(divId, divisionName, total, done.get(), failed.get(), running, finishedAt);
        }
    }

    @Override
    public IndexProgress indexDivision(Integer stateId, Long divId) {
        if (divId == null) return null;
        synchronized (progress) {
            Progress p = progress.get(divId);
            if (p != null && (p.running || (p.finishedAt != null && p.finishedAt.isAfter(Instant.now().minus(REINDEX_AFTER)))))
                return p.view();
            Progress np = new Progress(divId, null);
            progress.put(divId, np);
            coordinator.submit(() -> runIndex(stateId, divId, np));
            return np.view();
        }
    }

    private void runIndex(Integer stateId, Long divId, Progress p) {
        try {
            List<CampaWork> list = divisionWorks(divId);
            List<DocRef> refs = new ArrayList<>();
            for (CampaWork w : list) refs.addAll(refsOf(w));
            if (refs.stream().anyMatch(r -> r.mappingId() == null)) {
                workService.refreshDivision(stateId, divId);
                list = divisionWorks(divId);
                refs.clear();
                for (CampaWork w : list) refs.addAll(refsOf(w));
            }
            Map<Long, CampaWork> byId = new HashMap<>();
            for (CampaWork w : list) byId.put(w.getWorkId(), w);
            Map<String, DocRef> uniq = new LinkedHashMap<>();
            for (DocRef r : refs) uniq.putIfAbsent(r.uuid(), r);
            Set<String> known = new HashSet<>();
            List<String> ids = new ArrayList<>(uniq.keySet());
            Instant retryAfter = Instant.now().minus(RETRY_FAILED);
            for (int i = 0; i < ids.size(); i += 500)
                known.addAll(docs.known(ids.subList(i, Math.min(ids.size(), i + 500)), retryAfter));
            List<DocRef> todo = uniq.values().stream().filter(r -> !known.contains(r.uuid())).toList();
            p.total = uniq.size();
            p.done.set(uniq.size() - todo.size());
            List<CompletableFuture<Void>> jobs = new ArrayList<>();
            for (DocRef r : todo)
                jobs.add(CompletableFuture.runAsync(() -> {
                    KmlDoc d = ensure(r, byId.get(r.workId()));
                    if (d == null || "ERROR".equals(d.getStatus())) p.failed.incrementAndGet();
                    p.done.incrementAndGet();
                }, downloads));
            CompletableFuture.allOf(jobs.toArray(CompletableFuture[]::new)).join();
            log.info("KML index division {}: {} files ({} downloaded, {} failed)", divId, p.total, todo.size(), p.failed.get());
        } catch (Exception e) {
            log.warn("KML index division {} failed: {}", divId, e.getMessage());
        } finally {
            p.running = false;
            p.finishedAt = Instant.now();
        }
    }

    private List<CampaWork> divisionWorks(Long divId) {
        return em.createQuery("select w from CampaWork w where w.divId = :d and w.kmlCount > 0", CampaWork.class)
                .setParameter("d", divId).getResultList();
    }

    // ------------------------------------------------------------------ download + parse

    private boolean retryable(KmlDoc d) {
        return "ERROR".equals(d.getStatus()) && (d.getFetchedAt() == null || d.getFetchedAt().isBefore(Instant.now().minus(RETRY_FAILED)));
    }

    @Override
    public KmlDoc ensure(DocRef r, CampaWork w) {
        KmlDoc d = docs.findById(r.uuid()).orElse(null);
        if (d != null && !retryable(d)) return d;
        if (d == null) d = new KmlDoc();
        d.setUuid(r.uuid());
        d.setName(cut(r.name(), 400));
        d.setVersion(r.version());
        d.setMappingId(r.mappingId());
        d.setRefType(r.refType());
        d.setActivityId(r.activityId());
        d.setWorkId(r.workId());
        if (w != null) {
            d.setStateId(w.getStateId());
            d.setDivId(w.getDivId());
        }
        d.setFetchedAt(Instant.now());
        try {
            if (r.mappingId() == null) throw new IllegalStateException("PARIVESH did not return the document mapping id");
            byte[] bytes = download(r);
            apply(d, bytes);
        } catch (Exception e) {
            d.setStatus("ERROR");
            d.setError(cut(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), 500));
        }
        try {
            return docs.save(d);
        } catch (Exception e) {
            // another thread stored the same uuid first
            return docs.findById(r.uuid()).orElse(d);
        }
    }

    private byte[] download(DocRef r) {
        String url = UriComponentsBuilder.fromUriString(downloadUrl).queryParam("uuid", r.uuid())
                .queryParam("version", r.version() == null ? "1.0" : r.version()).queryParam("docTypemappingId", r.mappingId())
                .queryParam("refId", r.refId() == null ? String.valueOf(r.workId()) : r.refId())
                .queryParam("refType", r.refType() == null ? "CAMPA" : r.refType()).build().encode().toUriString();
        for (int attempt = 1;; attempt++) {
            try {
                byte[] b = http.get().uri(java.net.URI.create(url)).retrieve().body(byte[].class);
                if (b == null || b.length == 0) throw new IllegalStateException("PARIVESH returned an empty file");
                if (b.length > MAX_BYTES) throw new IllegalStateException("KML larger than 10 MB");
                String head = new String(b, 0, Math.min(200, b.length), StandardCharsets.UTF_8).trim();
                if (head.startsWith("{")) {
                    String msg = new String(b, StandardCharsets.UTF_8);
                    throw new IllegalStateException("PARIVESH: " + cut(msg, 200));
                }
                return b;
            } catch (org.springframework.web.client.HttpStatusCodeException e) {
                String body = e.getResponseBodyAsString();
                throw new IllegalStateException("PARIVESH HTTP " + e.getStatusCode().value() + (body.isBlank() ? "" : ": " + cut(body, 200)));
            } catch (RuntimeException e) {
                if (attempt >= 2 || e instanceof IllegalStateException) throw e;
                sleep(1500);
            }
        }
    }

    @Override
    public void apply(KmlDoc d, byte[] bytes) throws Exception {
        KmlParser.Parsed p = KmlParser.parse(bytes);
        byte[] text = KmlParser.unzipIfKmz(bytes);
        d.setContent(new String(text, StandardCharsets.UTF_8));
        d.setDocTitle(cut(p.title(), 400));
        d.setFeaturesJson(mapper.writeValueAsString(p.features()));
        d.setPlacemarks(p.features().size());
        d.setVertices(p.vertices());
        d.setAreaHa(p.areaHa());
        d.setPerimeterM(p.perimeterM());
        d.setWkt(p.wkt());
        d.setGeomHash(p.hash());
        if (p.hasGeometry()) {
            d.setCentroidLat(p.centroid()[0]);
            d.setCentroidLng(p.centroid()[1]);
            d.setMinLat(p.bbox()[0]);
            d.setMinLng(p.bbox()[1]);
            d.setMaxLat(p.bbox()[2]);
            d.setMaxLng(p.bbox()[3]);
        }
        d.setStatus(p.polygons() != null && !p.polygons().isEmpty() ? "OK" : "EMPTY");
        d.setError(p.hasGeometry() ? null : "No coordinates in the KML");
        geomCache.remove(d.getUuid());
    }

    // ------------------------------------------------------------------ overlaps

    @Override
    public Overlaps overlapsOf(KmlDoc d, boolean withMoney) {
        IndexProgress div = progressOf(d.getDivId());
        boolean complete = div != null && !div.running();
        Geometry g = geometry(d);
        if (g == null || d.getMinLat() == null) return new Overlaps(List.of(), 0, div, complete);
        List<KmlDoc> cands = docs.candidates(d.getUuid(), d.getMinLat(), d.getMaxLat(), d.getMinLng(), d.getMaxLng());
        double myArea = KmlParser.areaM2(g);
        List<Overlap> out = new ArrayList<>();
        for (KmlDoc o : cands) {
            Geometry og = geometry(o);
            if (og == null || !g.getEnvelopeInternal().intersects(og.getEnvelopeInternal()) || !g.intersects(og)) continue;
            Geometry inter;
            try {
                inter = g.intersection(og);
            } catch (Exception e) {
                inter = g.buffer(0).intersection(og.buffer(0));
            }
            double a = KmlParser.areaM2(inter);
            boolean same = d.getGeomHash() != null && d.getGeomHash().equals(o.getGeomHash());
            if (!same && a < MIN_OVERLAP_M2) continue;
            double oArea = KmlParser.areaM2(og);
            double pThis = myArea <= 0 ? 0 : Math.min(100, a * 100 / myArea);
            double pOther = oArea <= 0 ? 0 : Math.min(100, a * 100 / oArea);
            String kind = same ? "SAME_BOUNDARY" : pThis >= 99 && pOther >= 99 ? "SAME_BOUNDARY"
                    : pOther >= 99 ? "CONTAINS" : pThis >= 99 ? "WITHIN" : "PARTIAL";
            out.add(new Overlap(o.getUuid(), o.getName(), kind, KmlParser.round(a / 10_000, 4), KmlParser.round(pThis, 2),
                    KmlParser.round(pOther, 2), o.getAreaHa(), ringsOf(o), same ? List.of() : rings(inter), worksOf(o, withMoney)));
        }
        out.sort(Comparator.comparingDouble(Overlap::overlapHa).reversed());
        return new Overlaps(out.size() > 200 ? out.subList(0, 200) : out, cands.size(), div, complete);
    }

    private Geometry geometry(KmlDoc d) {
        if (d.getWkt() == null) return null;
        Geometry g = geomCache.get(d.getUuid());
        if (g != null) return g;
        try {
            g = new WKTReader().read(d.getWkt());
            if (!g.isValid()) g = g.buffer(0);
            geomCache.put(d.getUuid(), g);
            return g;
        } catch (Exception e) {
            return null;
        }
    }

    /** Polygon rings as [lat, lng] lists (for drawing the overlap area on the map). */
    public static List<List<List<double[]>>> rings(Geometry g) {
        List<List<List<double[]>>> out = new ArrayList<>();
        if (g == null) return out;
        for (int i = 0; i < g.getNumGeometries(); i++) {
            Geometry part = g.getGeometryN(i);
            if (part instanceof GeometryCollection && part != g) {
                out.addAll(rings(part));
            } else if (part instanceof Polygon p) {
                List<List<double[]>> poly = new ArrayList<>();
                poly.add(ring(p.getExteriorRing().getCoordinates()));
                for (int h = 0; h < p.getNumInteriorRing(); h++) poly.add(ring(p.getInteriorRingN(h).getCoordinates()));
                out.add(poly);
            }
        }
        return out;
    }

    private static List<double[]> ring(org.locationtech.jts.geom.Coordinate[] cs) {
        List<double[]> r = new ArrayList<>(cs.length);
        for (var c : cs) r.add(new double[] { c.y, c.x });
        return r;
    }

    private JsonNode ringsOf(KmlDoc o) {
        try {
            return mapper.valueToTree(rings(geometry(o)));
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ works

    @Override
    public List<WorkRef> worksOf(KmlDoc d, boolean withMoney) {
        List<CampaWork> list = new ArrayList<>();
        if (d.getDivId() != null) {
            list.addAll(em.createQuery("select w from CampaWork w where w.divId = :d and w.activitiesJson like :u", CampaWork.class)
                    .setParameter("d", d.getDivId()).setParameter("u", "%" + d.getUuid() + "%").getResultList());
        }
        if (list.isEmpty() && d.getWorkId() != null) works.findById(d.getWorkId()).ifPresent(list::add);
        List<WorkRef> out = new ArrayList<>();
        for (CampaWork w : list) {
            JsonNode act = activityWith(w, d.getUuid());
            out.add(new WorkRef(w.getWorkId(), w.getWorkCode(), w.getFinYear(), w.getStateName(), w.getDivisionName(),
                    w.getMainName(), w.getMajorheadName(), w.getWorkTypeName(), act == null ? null : act.path("id").asLong(),
                    act == null ? null : act.path("name").asText(null), act == null ? null : act.path("description").asText(null),
                    act == null ? w.getApprovedPhysical() : num(act, "approvedPhysical"),
                    withMoney ? (act == null ? w.getCarriedOut() : num(act, "carriedOut")) : null, w.getUnitHeading(),
                    withMoney ? (act == null ? w.getFundNational() : num(act, "fundNational")) : null,
                    withMoney ? (act == null ? w.getUtilisedFund() : num(act, "utilisedFund")) : null));
        }
        out.sort(Comparator.comparing(WorkRef::finYear, Comparator.nullsLast(Comparator.naturalOrder())));
        return out;
    }

    @Override
    public JsonNode activityWith(CampaWork w, String uuid) {
        try {
            for (JsonNode a : mapper.readTree(w.getActivitiesJson()))
                for (JsonNode k : a.path("kml"))
                    if (uuid.equals(k.path("uuid").asText())) return a;
        } catch (Exception ignored) {
            // malformed activities json
        }
        return null;
    }

    private static Double num(JsonNode n, String k) {
        return n.hasNonNull(k) && n.get(k).isNumber() ? n.get(k).asDouble() : null;
    }

    @Override
    public List<DocRef> refsOf(CampaWork w) {
        List<DocRef> out = new ArrayList<>();
        try {
            for (JsonNode a : mapper.readTree(w.getActivitiesJson()))
                for (JsonNode k : a.path("kml")) {
                    String u = k.path("uuid").asText(null);
                    if (u == null || u.isBlank()) continue;
                    out.add(new DocRef(u, k.path("version").asText(null),
                            k.hasNonNull("mappingId") ? k.get("mappingId").asLong() : null, k.path("refId").asText(null),
                            k.path("refType").asText(null), k.path("name").asText(null), w.getWorkId(), a.path("id").asLong(),
                            a.path("name").asText(null)));
                }
        } catch (Exception ignored) {
            // malformed activities json
        }
        return out;
    }

    private DocRef refOf(CampaWork w, String uuid) {
        return refsOf(w).stream().filter(r -> r.uuid().equals(uuid)).findFirst()
                .orElseThrow(() -> ApiException.notFound("KML on work " + w.getWorkCode()));
    }

    private CampaWork locate(String uuid, Long workIdHint) {
        if (workIdHint != null) {
            CampaWork w = works.findById(workIdHint).orElse(null);
            if (w != null && w.getActivitiesJson() != null && w.getActivitiesJson().contains(uuid)) return w;
        }
        List<CampaWork> l = em.createQuery("select w from CampaWork w where w.kmlCount > 0 and w.activitiesJson like :u", CampaWork.class)
                .setParameter("u", "%" + uuid + "%").setMaxResults(1).getResultList();
        if (l.isEmpty()) throw ApiException.notFound("APO work with this KML");
        return l.get(0);
    }

    @Override
    public KmlDetail detail(KmlDoc d, boolean withMoney, boolean withOverlaps) {
        JsonNode features = null;
        try {
            if (d.getFeaturesJson() != null) features = mapper.readTree(d.getFeaturesJson());
        } catch (Exception ignored) {
            // keep null
        }
        double[] bbox = d.getMinLat() == null ? null : new double[] { d.getMinLat(), d.getMinLng(), d.getMaxLat(), d.getMaxLng() };
        return new KmlDetail(d.getUuid(), d.getName(), d.getVersion(), d.getDocTitle(), d.getStatus(), d.getError(),
                d.getPlacemarks(), d.getVertices(), d.getAreaHa(), d.getPerimeterM(), d.getCentroidLat(), d.getCentroidLng(),
                bbox, features, worksOf(d, withMoney), withOverlaps ? overlapsOf(d, withMoney) : null, d.getFetchedAt());
    }

    private static String cut(String s, int max) {
        return s == null ? null : s.length() <= max ? s : s.substring(0, max);
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
