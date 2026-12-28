package in.gov.campa.monitoring.serviceImpl;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.io.WKTReader;
import org.locationtech.jts.operation.polygonize.Polygonizer;
import org.locationtech.jts.operation.union.UnaryUnionOp;
import org.locationtech.jts.simplify.DouglasPeuckerSimplifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.KmlDoc;
import in.gov.campa.monitoring.jpa.KmlLand;
import in.gov.campa.monitoring.repository.KmlDocRepository;
import in.gov.campa.monitoring.repository.KmlLandRepository;
import in.gov.campa.monitoring.service.KmlLandService;

/**
 * What else lies on a KML site: railway lines, roads, rivers / canals, power lines, schools, hospitals, religious
 * places, buildings, settlements, farmland, water bodies... from OpenStreetMap (Overpass API). For every feature the
 * length / area inside the boundary and the % of the KML area it takes are computed (lines use a typical corridor
 * width, or the OSM width tag). Results are cached per KML in kml_land; the first call runs in the background.
 */
@Service
public class KmlLandServiceImpl implements KmlLandService {
    private static final Logger log = LoggerFactory.getLogger(KmlLandServiceImpl.class);
    private static final double R = 6_371_008.8;
    /** Features within this distance of the boundary are listed as "nearby". */
    public static final double NEARBY_M = 250;
    private static final double PAD_DEG = 0.003;
    private static final int MAX_FEATURES = 400;
    private static final Duration ERROR_TTL = Duration.ofMinutes(5);

    private final KmlDocRepository docs;
    private final KmlLandRepository store;
    private final ObjectMapper mapper;
    private final List<String> endpoints;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).sslContext(sslContext())
            .followRedirects(HttpClient.Redirect.NORMAL).build();
    private final ExecutorService pool = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "kml-land");
        t.setDaemon(true);
        return t;
    });
    private final Set<String> running = ConcurrentHashMap.newKeySet();
    private final Map<String, Failure> failures = new ConcurrentHashMap<>();

    private record Failure(String message, Instant at) {}

    public KmlLandServiceImpl(KmlDocRepository docs, KmlLandRepository store, ObjectMapper mapper,
            @Value("${app.osm.overpass-urls:https://overpass-api.de/api/interpreter,https://overpass.kumi.systems/api/interpreter,https://maps.mail.ru/osm/tools/overpass/api/interpreter}") String urls) {
        this.docs = docs;
        this.store = store;
        this.mapper = mapper;
        this.endpoints = Arrays.stream(urls.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    @PreDestroy
    public void stop() {
        pool.shutdownNow();
    }

    /**
     * JDK trust store plus, on Windows, the OS root store - so the call also works behind a corporate TLS-inspecting
     * proxy whose root CA is installed in Windows (e.g. Zscaler) but not in the JDK cacerts.
     */
    public static javax.net.ssl.SSLContext sslContext() {
        try {
            List<javax.net.ssl.X509TrustManager> tms = new ArrayList<>();
            tms.add(trustManager(null));
            if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
                try {
                    java.security.KeyStore ks = java.security.KeyStore.getInstance("Windows-ROOT");
                    ks.load(null, null);
                    tms.add(trustManager(ks));
                } catch (Exception e) {
                    log.debug("Windows-ROOT trust store not available: {}", e.getMessage());
                }
            }
            javax.net.ssl.X509TrustManager combined = new javax.net.ssl.X509TrustManager() {
                @Override
                public void checkClientTrusted(java.security.cert.X509Certificate[] chain, String auth)
                        throws java.security.cert.CertificateException {
                    tms.get(0).checkClientTrusted(chain, auth);
                }

                @Override
                public void checkServerTrusted(java.security.cert.X509Certificate[] chain, String auth)
                        throws java.security.cert.CertificateException {
                    java.security.cert.CertificateException last = null;
                    for (javax.net.ssl.X509TrustManager tm : tms) {
                        try {
                            tm.checkServerTrusted(chain, auth);
                            return;
                        } catch (java.security.cert.CertificateException e) {
                            last = e;
                        }
                    }
                    throw last;
                }

                @Override
                public java.security.cert.X509Certificate[] getAcceptedIssuers() {
                    return tms.stream().flatMap(t -> Arrays.stream(t.getAcceptedIssuers()))
                            .toArray(java.security.cert.X509Certificate[]::new);
                }
            };
            javax.net.ssl.SSLContext ctx = javax.net.ssl.SSLContext.getInstance("TLS");
            ctx.init(null, new javax.net.ssl.TrustManager[] { combined }, null);
            return ctx;
        } catch (Exception e) {
            try {
                return javax.net.ssl.SSLContext.getDefault();
            } catch (Exception e2) {
                throw new IllegalStateException(e2);
            }
        }
    }

    private static javax.net.ssl.X509TrustManager trustManager(java.security.KeyStore ks) throws Exception {
        javax.net.ssl.TrustManagerFactory f = javax.net.ssl.TrustManagerFactory.getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm());
        f.init(ks);
        for (javax.net.ssl.TrustManager tm : f.getTrustManagers())
            if (tm instanceof javax.net.ssl.X509TrustManager x) return x;
        throw new IllegalStateException("No X509TrustManager");
    }

    // ------------------------------------------------------------------ DTOs

    // ------------------------------------------------------------------ API

    @Override
    public Land get(String uuid, boolean refresh) {
        KmlDoc d = docs.findById(uuid).orElseThrow(() -> ApiException.notFound("KML"));
        if (d.getWkt() == null || d.getMinLat() == null) throw ApiException.badRequest("This KML has no boundary to analyse");
        KmlLand cached = store.findById(uuid).orElse(null);
        Failure f = failures.get(uuid);
        boolean recentFailure = f != null && f.at().isAfter(Instant.now().minus(ERROR_TTL));
        if ((cached == null && !recentFailure) || refresh) start(d);
        boolean busy = running.contains(uuid);
        if (cached != null) {
            try {
                Land l = mapper.readValue(cached.getJson(), Land.class);
                return l.withStatus(busy ? "REFRESHING" : "READY", busy || f == null ? null : f.message());
            } catch (Exception e) {
                log.warn("Bad land cache for {}: {}", uuid, e.getMessage());
            }
        }
        if (busy) return empty(uuid, "RUNNING", null, d.getAreaHa());
        return empty(uuid, "ERROR", f == null ? "Not analysed yet" : f.message(), d.getAreaHa());
    }

    private void start(KmlDoc d) {
        String uuid = d.getUuid();
        if (!running.add(uuid)) return;
        pool.submit(() -> {
            try {
                long t0 = System.currentTimeMillis();
                double[] bbox = { d.getMinLat() - PAD_DEG, d.getMinLng() - PAD_DEG, d.getMaxLat() + PAD_DEG, d.getMaxLng() + PAD_DEG };
                Fetched osm = fetch(bbox);
                Land l = analyse(uuid, d.getWkt(), d.getAreaHa(), osm.json(), osm.source());
                KmlLand e = new KmlLand();
                e.setUuid(uuid);
                e.setJson(mapper.writeValueAsString(l));
                e.setSource(osm.source());
                e.setFetchedAt(l.fetchedAt());
                store.save(e);
                failures.remove(uuid);
                log.info("KML land use {}: {} features ({} inside) in {} ms", uuid, l.features().size(), l.insideCount(),
                        System.currentTimeMillis() - t0);
            } catch (Exception ex) {
                String msg = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
                failures.put(uuid, new Failure(msg, Instant.now()));
                log.warn("KML land use {} failed: {}", uuid, msg);
            } finally {
                running.remove(uuid);
            }
        });
    }

    private static Land empty(String uuid, String status, String error, Double areaHa) {
        return new Land(uuid, status, error, null, null, areaHa, 0, 0, 0, 0, List.of(), List.of(), List.of());
    }

    // ------------------------------------------------------------------ Overpass

    public static String query(double[] b) {
        String bb = String.format(Locale.ROOT, "(%.6f,%.6f,%.6f,%.6f)", b[0], b[1], b[2], b[3]);
        return "[out:json][timeout:90][maxsize:268435456];(" //
                + "way[railway~\"^(rail|light_rail|narrow_gauge|subway|tram|monorail|preserved|abandoned|disused|construction)$\"]" + bb + ";"
                + "nwr[railway~\"^(station|halt|platform)$\"]" + bb + ";"
                + "way[highway]" + bb + ";"
                + "way[waterway~\"^(river|riverbank|canal|stream|drain|ditch)$\"]" + bb + ";"
                + "way[power~\"^(line|minor_line)$\"]" + bb + ";"
                + "nwr[amenity]" + bb + ";"
                + "nwr[building]" + bb + ";"
                + "nwr[landuse]" + bb + ";"
                + "nwr[natural~\"^(water|wetland|wood|scrub|grassland|heath|bare_rock|sand)$\"]" + bb + ";"
                + "nwr[leisure~\"^(park|playground|pitch|stadium|sports_centre|nature_reserve)$\"]" + bb + ";"
                + "nwr[place~\"^(village|hamlet|town|city|suburb|neighbourhood|isolated_dwelling)$\"]" + bb + ";"
                + "nwr[historic]" + bb + ";"
                + ");out geom;";
    }

    private Fetched fetch(double[] bbox) throws Exception {
        String body = "data=" + URLEncoder.encode(query(bbox), StandardCharsets.UTF_8);
        String last = "OpenStreetMap service not reachable";
        for (int attempt = 0; attempt < Math.max(4, endpoints.size() * 2); attempt++) {
            String url = endpoints.get(attempt % endpoints.size());
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(120))
                        .header("User-Agent", "CAMPA-TPME/1.0 (National CAMPA monitoring portal; KML land-use check)")
                        .header("Accept", "application/json").header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build();
                HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() == 200 && res.body().trim().startsWith("{")) {
                    JsonNode j = mapper.readTree(res.body());
                    String remark = j.path("remark").asText("");
                    if (remark.contains("runtime error") || remark.contains("Query timed out"))
                        throw new IllegalStateException("Overpass: " + remark);
                    return new Fetched(j, "OpenStreetMap via " + URI.create(url).getHost());
                }
                last = "OpenStreetMap HTTP " + res.statusCode() + " (" + URI.create(url).getHost() + ")";
            } catch (java.io.IOException | IllegalStateException e) {
                last = "OpenStreetMap: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            }
            Thread.sleep(2000L + attempt * 1500L);
        }
        throw new IllegalStateException(last + " - try again in a few minutes");
    }

    // ------------------------------------------------------------------ analysis


    public static Cat classify(JsonNode t) {
        String rw = t.path("railway").asText(""), hw = t.path("highway").asText(""), ww = t.path("waterway").asText("");
        String pw = t.path("power").asText(""), am = t.path("amenity").asText(""), lu = t.path("landuse").asText("");
        String nat = t.path("natural").asText(""), le = t.path("leisure").asText(""), pl = t.path("place").asText("");
        String bd = t.path("building").asText(""), hi = t.path("historic").asText("");
        switch (rw) {
            case "rail", "light_rail", "narrow_gauge", "subway", "tram", "monorail", "preserved", "construction":
                return new Cat("Railway line", "Infrastructure", true, "#7c2d12", 15, true);
            case "abandoned", "disused":
                return new Cat("Railway (disused)", "Infrastructure", true, "#a16207", 10, true);
            case "station", "halt", "platform":
                return new Cat("Railway station", "Infrastructure", true, "#7c2d12", 0, false);
            default:
        }
        if (!hw.isEmpty()) {
            return switch (hw) {
                case "motorway", "trunk", "motorway_link", "trunk_link" -> new Cat("National highway / expressway", "Infrastructure", true, "#dc2626", 20, true);
                case "primary", "primary_link" -> new Cat("State highway / main road", "Infrastructure", true, "#ea580c", 14, true);
                case "secondary", "secondary_link", "tertiary", "tertiary_link" -> new Cat("District road", "Infrastructure", true, "#f59e0b", 9, true);
                case "unclassified", "residential", "living_street", "service", "road" -> new Cat("Village / local road", "Infrastructure", true, "#facc15", 6, true);
                case "track", "path", "footway", "bridleway", "cycleway", "steps" -> new Cat("Track / footpath", "Infrastructure", false, "#a3a3a3", 3, true);
                default -> null;
            };
        }
        switch (ww) {
            case "river": return new Cat("River", "Water", true, "#2563eb", 25, true);
            case "riverbank": return new Cat("River", "Water", true, "#2563eb", 0, false);
            case "canal": return new Cat("Canal", "Water", true, "#0ea5e9", 10, true);
            case "stream", "drain", "ditch": return new Cat("Stream / drain", "Water", false, "#38bdf8", 4, true);
            default:
        }
        if (pw.equals("line")) return new Cat("Power line (HT)", "Infrastructure", true, "#7e22ce", 20, true);
        if (pw.equals("minor_line")) return new Cat("Power line (LT)", "Infrastructure", true, "#a855f7", 6, true);
        switch (am) {
            case "school", "college", "university", "kindergarten":
                return new Cat("School / college", "Public facility", true, "#be123c", 0, false);
            case "hospital", "clinic", "doctors", "health_post", "dentist", "pharmacy":
                return new Cat("Hospital / health centre", "Public facility", true, "#e11d48", 0, false);
            case "place_of_worship":
                return new Cat("Religious place", "Public facility", true, "#c2410c", 0, false);
            case "grave_yard":
                return new Cat("Cemetery / cremation ground", "Public facility", true, "#57534e", 0, false);
            case "townhall", "police", "post_office", "community_centre", "marketplace", "bank", "library", "fire_station",
                    "courthouse", "public_building", "shelter":
                return new Cat("Public building", "Public facility", true, "#9f1239", 0, false);
            default:
        }
        if (nat.equals("water") || lu.equals("reservoir") || lu.equals("basin") || t.has("water"))
            return new Cat("Water body / pond", "Water", true, "#1d4ed8", 0, false);
        if (nat.equals("wetland")) return new Cat("Wetland", "Water", true, "#0891b2", 0, false);
        if (!hi.isEmpty() && !hi.equals("yes")) return new Cat("Heritage / monument", "Public facility", true, "#92400e", 0, false);
        if (!bd.isEmpty() && !bd.equals("no")) return new Cat("Building", "Settlement", true, "#b91c1c", 0, false);
        switch (lu) {
            case "cemetery": return new Cat("Cemetery / cremation ground", "Public facility", true, "#57534e", 0, false);
            case "residential", "village_green", "garages": return new Cat("Settlement / residential", "Settlement", true, "#ef4444", 0, false);
            case "farmland", "farmyard", "orchard", "meadow", "plantation", "vineyard", "greenhouse_horticulture", "animal_keeping":
                return new Cat("Agriculture / orchard", "Land use", true, "#ca8a04", 0, false);
            case "industrial", "commercial", "retail", "railway", "military", "brownfield", "construction":
                return new Cat("Industrial / commercial", "Land use", true, "#6b21a8", 0, false);
            case "quarry", "landfill":
                return new Cat("Quarry / mining / dump", "Land use", true, "#78350f", 0, false);
            case "forest": return new Cat("Forest (OSM)", "Natural", false, "#15803d", 0, false);
            case "grass", "recreation_ground": return new Cat("Scrub / grassland", "Natural", false, "#84cc16", 0, false);
            default:
        }
        switch (nat) {
            case "wood": return new Cat("Forest (OSM)", "Natural", false, "#15803d", 0, false);
            case "scrub", "grassland", "heath": return new Cat("Scrub / grassland", "Natural", false, "#84cc16", 0, false);
            case "bare_rock", "sand": return new Cat("Barren / rocky", "Natural", false, "#a8a29e", 0, false);
            default:
        }
        switch (le) {
            case "park", "playground", "pitch", "stadium", "sports_centre": return new Cat("Park / playground", "Public facility", true, "#16a34a", 0, false);
            case "nature_reserve": return new Cat("Protected area / reserve", "Natural", false, "#166534", 0, false);
            default:
        }
        if (!pl.isEmpty()) return new Cat("Village / habitation", "Settlement", true, "#dc2626", 0, false);
        return null;
    }

    /** Pure computation (unit-tested): OSM elements vs the KML polygon in a local metric projection. */
    public static Land analyse(String uuid, String wkt, Double kmlAreaHa, JsonNode osm, String source) throws Exception {
        Geometry kmlLL = new WKTReader().read(wkt);
        if (!kmlLL.isValid()) kmlLL = kmlLL.buffer(0);
        Coordinate c = kmlLL.getEnvelopeInternal().centre();
        Proj pr = new Proj(c.y, c.x);
        Geometry kmlG = pr.fwd(kmlLL);
        double kmlArea = kmlG.getArea();
        Envelope window = new Envelope(kmlG.getEnvelopeInternal());
        window.expandBy(NEARBY_M + 100);
        Geometry windowG = GF.toGeometry(window);

        record Hit(Cat cat, Feature f, Geometry insideArea) {}
        List<Hit> hits = new ArrayList<>();
        for (JsonNode e : osm.path("elements")) {
            JsonNode tags = e.path("tags");
            Cat cat = classify(tags);
            if (cat == null) continue;
            Geometry g;
            try {
                g = toGeometry(e, cat, pr);
            } catch (Exception ex) {
                continue;
            }
            if (g == null || g.isEmpty()) continue;
            double dist;
            try {
                dist = kmlG.distance(g);
            } catch (Exception ex) {
                continue;
            }
            if (dist > NEARBY_M) continue;
            boolean inside = dist <= 0.01;
            Double lengthM = null, areaHa = null, pct = null, width = null;
            Geometry insideArea = null;
            if (inside) {
                try {
                    if (g instanceof Point) {
                        // a point inside the boundary: no area
                    } else if (g.getDimension() == 1) {
                        double w = cat.width();
                        Double tagW = num(tags.path("width").asText(null));
                        if (tagW != null && tagW >= 1 && tagW <= 300) w = tagW;
                        width = w;
                        lengthM = round(intersect(kmlG, g).getLength(), 1);
                        if (w > 0) insideArea = intersect(kmlG, g.buffer(w / 2, 4));
                    } else {
                        insideArea = intersect(kmlG, g);
                    }
                    if (insideArea != null && !insideArea.isEmpty()) {
                        areaHa = round(insideArea.getArea() / 10_000, 4);
                        pct = kmlArea <= 0 ? 0 : round(Math.min(100, insideArea.getArea() * 100 / kmlArea), 2);
                    }
                } catch (Exception ex) {
                    // keep it listed as inside without measures
                }
            }
            String type = g instanceof Point ? "point" : g.getDimension() == 1 ? "line" : "polygon";
            Geometry shown;
            try {
                shown = DouglasPeuckerSimplifier.simplify(g.getEnvelopeInternal().intersects(window) && !window.contains(g.getEnvelopeInternal())
                        ? g.intersection(windowG) : g, 1.5);
            } catch (Exception ex) {
                shown = g;
            }
            String id = e.path("type").asText() + "/" + e.path("id").asText();
            hits.add(new Hit(cat, new Feature(id, cat.name(), name(tags), detail(tags), cat.concern(), cat.color(), inside,
                    lengthM, areaHa, pct, inside ? null : round(dist, 0), width, type,
                    type.equals("line") ? pr.lines(shown) : null, type.equals("polygon") ? pr.polygons(shown) : null,
                    type.equals("point") ? pr.point((Point) g) : null), insideArea));
        }

        Map<String, List<Hit>> byCat = new LinkedHashMap<>();
        for (Hit h : hits) byCat.computeIfAbsent(h.cat().name(), k -> new ArrayList<>()).add(h);
        List<Category> cats = new ArrayList<>();
        List<Geometry> concernAreas = new ArrayList<>();
        for (var en : byCat.entrySet()) {
            Cat cat = en.getValue().get(0).cat();
            int in = 0, near = 0;
            double len = 0;
            List<Geometry> areas = new ArrayList<>();
            for (Hit h : en.getValue()) {
                if (h.f().inside()) in++;
                else near++;
                if (h.f().lengthM() != null) len += h.f().lengthM();
                if (h.insideArea() != null && !h.insideArea().isEmpty()) areas.add(h.insideArea());
            }
            double a = 0;
            if (!areas.isEmpty()) {
                try {
                    Geometry u = UnaryUnionOp.union(areas);
                    a = u.getArea();
                    if (cat.concern()) concernAreas.add(u);
                } catch (Exception ex) {
                    a = areas.stream().mapToDouble(Geometry::getArea).sum();
                    if (cat.concern()) concernAreas.addAll(areas);
                }
            }
            cats.add(new Category(cat.name(), cat.group(), cat.concern(), cat.color(), in, near, round(len, 1),
                    round(a / 10_000, 4), kmlArea <= 0 ? 0 : round(Math.min(100, a * 100 / kmlArea), 2)));
        }
        cats.sort(Comparator.comparing(Category::concern).reversed().thenComparing(Category::pct, Comparator.reverseOrder())
                .thenComparing(Category::inside, Comparator.reverseOrder()));
        double foot = 0;
        if (!concernAreas.isEmpty()) {
            try {
                foot = UnaryUnionOp.union(concernAreas).getArea();
            } catch (Exception ex) {
                foot = concernAreas.stream().mapToDouble(Geometry::getArea).sum();
            }
        }
        List<Feature> feats = new ArrayList<>(hits.stream().map(Hit::f).toList());
        feats.sort(Comparator.comparing(Feature::inside).reversed().thenComparing(Feature::concern, Comparator.reverseOrder())
                .thenComparing(f -> f.pct() == null ? 0 : f.pct(), Comparator.reverseOrder())
                .thenComparing(f -> f.distanceM() == null ? 0 : f.distanceM()));
        int inCount = (int) hits.stream().filter(h -> h.f().inside()).count();
        List<String> notes = new ArrayList<>();
        notes.add("Source: " + source + " (© OpenStreetMap contributors). Mapping may be incomplete in rural areas - verify on the ground.");
        notes.add("Area of roads / railways / rivers / power lines inside the boundary = length inside × corridor width "
                + "(railway 15 m, NH 20 m, SH 14 m, district road 9 m, village road 6 m, river 25 m, HT line 20 m) unless OSM gives a width.");
        notes.add("Features within " + (int) NEARBY_M + " m outside the boundary are listed as nearby.");
        if (feats.size() > MAX_FEATURES) {
            notes.add("Showing the first " + MAX_FEATURES + " of " + feats.size() + " features.");
            feats = feats.subList(0, MAX_FEATURES);
        }
        return new Land(uuid, "READY", null, Instant.now(), source, kmlAreaHa != null ? kmlAreaHa : round(kmlArea / 10_000, 4),
                round(foot / 10_000, 4), kmlArea <= 0 ? 0 : round(Math.min(100, foot * 100 / kmlArea), 2), inCount,
                hits.size() - inCount, cats, feats, notes);
    }

    private static Geometry intersect(Geometry a, Geometry b) {
        try {
            return a.intersection(b);
        } catch (Exception e) {
            return a.buffer(0).intersection(b.buffer(0));
        }
    }

    private static final GeometryFactory GF = new GeometryFactory();

    private record Fetched(JsonNode json, String source) {}

    /** Category of an OSM feature, typical corridor width (lines) and whether it conflicts with a plantation site. */
    record Cat(String name, String group, boolean concern, String color, double width, boolean line) {}

    /** Local equirectangular projection in metres around the KML centre. */
    private static final class Proj {
        final double lat0, lng0, k;

        Proj(double lat0, double lng0) {
            this.lat0 = lat0;
            this.lng0 = lng0;
            this.k = Math.cos(Math.toRadians(lat0));
        }

        Coordinate fwd(double lng, double lat) {
            return new Coordinate(Math.toRadians(lng - lng0) * R * k, Math.toRadians(lat - lat0) * R);
        }

        Geometry fwd(Geometry ll) {
            Geometry p = ll.copy();
            p.apply((org.locationtech.jts.geom.CoordinateFilter) co -> {
                Coordinate n = fwd(co.x, co.y);
                co.x = n.x;
                co.y = n.y;
            });
            p.geometryChanged();
            return p;
        }

        double[] inv(Coordinate c) {
            double lat = lat0 + Math.toDegrees(c.y / R);
            double lng = lng0 + Math.toDegrees(c.x / (R * k));
            return new double[] { KmlParser.round(lat, 6), KmlParser.round(lng, 6) };
        }

        double[] point(Point p) {
            return inv(p.getCoordinate());
        }

        List<List<double[]>> lines(Geometry g) {
            List<List<double[]>> out = new ArrayList<>();
            for (int i = 0; i < g.getNumGeometries(); i++) {
                Geometry part = g.getGeometryN(i);
                if (part instanceof LineString ls && !ls.isEmpty()) {
                    List<double[]> l = new ArrayList<>();
                    for (Coordinate co : ls.getCoordinates()) l.add(inv(co));
                    out.add(l);
                }
            }
            return out;
        }

        List<List<List<double[]>>> polygons(Geometry g) {
            List<List<List<double[]>>> out = new ArrayList<>();
            for (int i = 0; i < g.getNumGeometries(); i++) {
                Geometry part = g.getGeometryN(i);
                if (part instanceof Polygon p && !p.isEmpty()) {
                    List<List<double[]>> poly = new ArrayList<>();
                    List<double[]> ring = new ArrayList<>();
                    for (Coordinate co : p.getExteriorRing().getCoordinates()) ring.add(inv(co));
                    poly.add(ring);
                    for (int h = 0; h < p.getNumInteriorRing(); h++) {
                        List<double[]> hole = new ArrayList<>();
                        for (Coordinate co : p.getInteriorRingN(h).getCoordinates()) hole.add(inv(co));
                        poly.add(hole);
                    }
                    out.add(poly);
                }
            }
            return out;
        }
    }

    /** OSM element (out geom) to a projected JTS geometry. */
    public static Geometry toGeometry(JsonNode e, Cat cat, Proj pr) {
        String type = e.path("type").asText();
        if (type.equals("node")) return GF.createPoint(pr.fwd(e.path("lon").asDouble(), e.path("lat").asDouble()));
        if (type.equals("way")) {
            Coordinate[] cs = coords(e.path("geometry"), pr);
            if (cs.length < 2) return null;
            boolean closed = cs.length >= 4 && cs[0].equals2D(cs[cs.length - 1]);
            if (closed && !cat.line()) return GF.createPolygon(cs).buffer(0);
            return GF.createLineString(cs);
        }
        if (type.equals("relation")) {
            Polygonizer outer = new Polygonizer(), inner = new Polygonizer();
            List<LineString> lines = new ArrayList<>();
            for (JsonNode m : e.path("members")) {
                if (!"way".equals(m.path("type").asText())) {
                    continue;
                }
                Coordinate[] cs = coords(m.path("geometry"), pr);
                if (cs.length < 2) continue;
                LineString ls = GF.createLineString(cs);
                if ("inner".equals(m.path("role").asText())) inner.add(ls);
                else {
                    outer.add(ls);
                    lines.add(ls);
                }
            }
            if (cat.line()) return lines.isEmpty() ? null : GF.buildGeometry(lines).union();
            @SuppressWarnings("unchecked")
            List<Polygon> outs = new ArrayList<>(outer.getPolygons());
            if (outs.isEmpty()) return null;
            Geometry g = UnaryUnionOp.union(outs);
            @SuppressWarnings("unchecked")
            List<Polygon> ins = new ArrayList<>(inner.getPolygons());
            if (!ins.isEmpty()) g = g.difference(UnaryUnionOp.union(ins));
            return g;
        }
        return null;
    }

    private static Coordinate[] coords(JsonNode arr, Proj pr) {
        List<Coordinate> out = new ArrayList<>();
        for (JsonNode p : arr) {
            if (!p.has("lat")) continue;
            Coordinate cc = pr.fwd(p.path("lon").asDouble(), p.path("lat").asDouble());
            if (out.isEmpty() || !out.get(out.size() - 1).equals2D(cc)) out.add(cc);
        }
        return out.toArray(Coordinate[]::new);
    }

    private static String name(JsonNode t) {
        for (String k : new String[] { "name:en", "name", "name:hi", "ref", "operator" }) {
            String v = t.path(k).asText("");
            if (!v.isBlank()) return v;
        }
        return null;
    }

    private static String detail(JsonNode t) {
        List<String> parts = new ArrayList<>();
        for (String k : new String[] { "railway", "highway", "waterway", "power", "amenity", "building", "landuse", "natural",
                "leisure", "place", "historic", "religion", "ref", "voltage", "operator", "surface", "lanes" }) {
            String v = t.path(k).asText("");
            if (!v.isBlank() && !v.equals("yes")) parts.add(k + ": " + v);
            else if (v.equals("yes") && k.equals("building")) parts.add("building");
        }
        return parts.isEmpty() ? null : String.join(", ", parts);
    }

    private static Double num(String s) {
        if (s == null) return null;
        try {
            return Double.parseDouble(s.replaceAll("[^0-9.]", ""));
        } catch (Exception e) {
            return null;
        }
    }

    public static double round(double v, int dp) {
        return KmlParser.round(v, dp);
    }

}
