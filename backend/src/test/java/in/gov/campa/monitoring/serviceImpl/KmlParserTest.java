package in.gov.campa.monitoring.serviceImpl;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.io.WKTReader;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KmlParserTest {

    private static byte[] resource(String name) throws Exception {
        try (InputStream in = KmlParserTest.class.getResourceAsStream("/kml/" + name)) {
            assertNotNull(in, name);
            return in.readAllBytes();
        }
    }

    private static String square(String name, double lng, double lat, double side) {
        String c = lng + "," + lat + ",0 " + (lng + side) + "," + lat + ",0 " + (lng + side) + "," + (lat + side) + ",0 "
                + lng + "," + (lat + side) + ",0 " + lng + "," + lat + ",0";
        return "<?xml version=\"1.0\"?><kml xmlns=\"http://www.opengis.net/kml/2.2\"><Document><Placemark><name>" + name
                + "</name><ExtendedData><SchemaData><SimpleData name=\"Compartment\">C-12</SimpleData></SchemaData></ExtendedData>"
                + "<Polygon><outerBoundaryIs><LinearRing><coordinates>" + c
                + "</coordinates></LinearRing></outerBoundaryIs></Polygon></Placemark></Document></kml>";
    }

    @Test
    void parsesParivesh40HaBoundary() throws Exception {
        KmlParser.Parsed p = KmlParser.parse(resource("npv-1144-40-hec.kml"));
        assertTrue(p.hasGeometry());
        assertEquals(1, p.features().size());
        assertTrue(p.areaHa() > 35 && p.areaHa() < 45, "area " + p.areaHa());
        assertTrue(p.centroid()[0] > 21 && p.centroid()[0] < 27, "MP latitude " + p.centroid()[0]);
        assertTrue(p.centroid()[1] > 74 && p.centroid()[1] < 83, "MP longitude " + p.centroid()[1]);
        assertNotNull(p.hash());
    }

    @Test
    void readsExtendedDataAndDetectsOverlap() throws Exception {
        KmlParser.Parsed a = KmlParser.parse(square("A", 80.0, 24.0, 0.01).getBytes(StandardCharsets.UTF_8));
        KmlParser.Parsed b = KmlParser.parse(square("B", 80.005, 24.0, 0.01).getBytes(StandardCharsets.UTF_8));
        KmlParser.Parsed far = KmlParser.parse(square("C", 81.0, 24.0, 0.01).getBytes(StandardCharsets.UTF_8));
        assertEquals("C-12", a.features().get(0).props().get("Compartment"));

        Geometry ga = new WKTReader().read(a.wkt());
        Geometry gb = new WKTReader().read(b.wkt());
        double ov = KmlParser.areaM2(ga.intersection(gb)) / 10000.0;
        assertTrue(Math.abs(ov - a.areaHa() / 2) < 0.5, "half overlap " + ov + " of " + a.areaHa());
        assertFalse(ga.intersects(new WKTReader().read(far.wkt())));
        assertEquals(a.hash(), KmlParser.parse(square("A copy", 80.0, 24.0, 0.01).getBytes(StandardCharsets.UTF_8)).hash());
    }
}
