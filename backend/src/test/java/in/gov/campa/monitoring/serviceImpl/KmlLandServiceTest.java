package in.gov.campa.monitoring.serviceImpl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.io.WKTReader;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import in.gov.campa.monitoring.service.KmlLandService;

class KmlLandServiceTest {
    private static final String SQUARE = "POLYGON ((81.74 24.40, 81.7499 24.40, 81.7499 24.409, 81.74 24.409, 81.74 24.40))";

    @Test
    void measuresRailwaySchoolBuildingAndNearbyFeatures() throws Exception {
        String osm = """
                {"elements":[
                 {"type":"way","id":1,"tags":{"railway":"rail","name":"Katni-Singrauli line"},
                  "geometry":[{"lat":24.4045,"lon":81.73},{"lat":24.4045,"lon":81.76}]},
                 {"type":"node","id":2,"lat":24.4045,"lon":81.745,"tags":{"amenity":"school","name":"GPS Bhatgawan"}},
                 {"type":"way","id":3,"tags":{"building":"house"},
                  "geometry":[{"lat":24.4010,"lon":81.7410},{"lat":24.4010,"lon":81.7412},{"lat":24.4012,"lon":81.7412},
                              {"lat":24.4012,"lon":81.7410},{"lat":24.4010,"lon":81.7410}]},
                 {"type":"way","id":4,"tags":{"waterway":"stream"},
                  "geometry":[{"lat":24.4100,"lon":81.74},{"lat":24.4100,"lon":81.75}]},
                 {"type":"node","id":5,"lat":24.42,"lon":81.745,"tags":{"place":"village","name":"Far away"}},
                 {"type":"node","id":6,"lat":24.405,"lon":81.745,"tags":{"shop":"kiosk"}}
                ]}""";
        JsonNode j = new ObjectMapper().readTree(osm);
        KmlLandService.Land l = KmlLandServiceImpl.analyse("u1", SQUARE, null, j, "test");

        assertEquals("READY", l.status());
        assertEquals(3, l.insideCount(), "railway, school, building");
        assertEquals(1, l.nearbyCount(), "stream ~110 m north");
        KmlLandService.Feature rail = l.features().stream().filter(f -> f.category().equals("Railway line")).findFirst().orElseThrow();
        assertTrue(rail.inside());
        assertEquals(1002, rail.lengthM(), 5);
        assertEquals(1.50, rail.pct(), 0.05, "15 m corridor x ~1 km over ~100 ha");
        assertEquals(15.0, rail.widthM());
        KmlLandService.Feature school = l.features().stream().filter(f -> f.category().equals("School / college")).findFirst().orElseThrow();
        assertTrue(school.inside());
        assertNotNull(school.point());
        KmlLandService.Feature stream = l.features().stream().filter(f -> f.category().equals("Stream / drain")).findFirst().orElseThrow();
        assertFalse(stream.inside());
        assertEquals(111, stream.distanceM(), 3);
        assertNull(stream.pct());
        assertTrue(l.footprintPct() > 1.5 && l.footprintPct() < 1.6, "rail + building, union: " + l.footprintPct());
        assertTrue(l.features().stream().noneMatch(f -> "Far away".equals(f.name())));
    }

    @Test
    void classifiesCommonTags() throws Exception {
        ObjectMapper m = new ObjectMapper();
        assertEquals("National highway / expressway", KmlLandServiceImpl.classify(m.readTree("{\"highway\":\"trunk\"}")).name());
        assertEquals("Religious place", KmlLandServiceImpl.classify(m.readTree("{\"amenity\":\"place_of_worship\",\"building\":\"temple\"}")).name());
        assertEquals("Power line (HT)", KmlLandServiceImpl.classify(m.readTree("{\"power\":\"line\"}")).name());
        assertEquals("Agriculture / orchard", KmlLandServiceImpl.classify(m.readTree("{\"landuse\":\"farmland\"}")).name());
        assertNull(KmlLandServiceImpl.classify(m.readTree("{\"shop\":\"kiosk\"}")));
    }

    @Test
    void overlapPairKinds() throws Exception {
        WKTReader r = new WKTReader();
        var a = r.read(SQUARE);
        var half = r.read("POLYGON ((81.745 24.40, 81.7549 24.40, 81.7549 24.409, 81.745 24.409, 81.745 24.40))");
        var inner = r.read("POLYGON ((81.742 24.402, 81.744 24.402, 81.744 24.404, 81.742 24.404, 81.742 24.402))");
        var p = KmlOverlapIndexImpl.pair("a", a, "h1", "b", half, "h2");
        assertEquals("PARTIAL", p.kind());
        assertEquals(49.5, p.pctA(), 0.5);
        assertEquals("CONTAINS", KmlOverlapIndexImpl.pair("a", a, "h1", "c", inner, "h3").kind());
        assertEquals("SAME_BOUNDARY", KmlOverlapIndexImpl.pair("a", a, "h1", "d", a.copy(), "h1").kind());
        assertNull(KmlOverlapIndexImpl.pair("a", a, "h1", "e", r.read("POLYGON ((82 25, 82.01 25, 82.01 25.01, 82 25))"), "h4"));
    }
}
