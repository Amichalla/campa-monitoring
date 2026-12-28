package in.gov.campa.monitoring.serviceImpl;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.io.WKTWriter;
import org.locationtech.jts.operation.union.UnaryUnionOp;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Reads a KML / KMZ file into placemarks (name, description, extended data, geometry) and a JTS geometry of all
 * polygons, with area in hectares worked out on a local metric projection (accurate for plantation-size parcels).
 */
public final class KmlParser {
    public static final double EARTH_R = 6_371_008.8;
    private static final GeometryFactory GF = new GeometryFactory();

    private KmlParser() {}

    public record Geom(String type, List<List<double[]>> rings) {}

    public record Feature(String name, String description, Map<String, String> props, List<Geom> geoms, double areaHa,
            double perimeterM, int vertices) {}

    public record Parsed(String title, List<Feature> features, Geometry polygons, double areaHa, double perimeterM,
            int vertices, double[] centroid, double[] bbox, String hash) {
        public boolean hasGeometry() {
            return bbox != null;
        }

        public String wkt() {
            return polygons == null || polygons.isEmpty() ? null : new WKTWriter().write(polygons);
        }
    }

    public static byte[] unzipIfKmz(byte[] data) throws IOException {
        if (data.length < 4 || data[0] != 'P' || data[1] != 'K') return data;
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                if (!e.isDirectory() && e.getName().toLowerCase(Locale.ROOT).endsWith(".kml")) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    z.transferTo(out);
                    return out.toByteArray();
                }
            }
        }
        throw new IOException("KMZ has no .kml inside");
    }

    public static Parsed parse(byte[] raw) throws Exception {
        byte[] data = unzipIfKmz(raw);
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        f.setXIncludeAware(false);
        f.setExpandEntityReferences(false);
        DocumentBuilder b = f.newDocumentBuilder();
        Document doc = b.parse(new ByteArrayInputStream(data));

        String title = null;
        NodeList docs = doc.getElementsByTagNameNS("*", "Document");
        if (docs.getLength() > 0) title = childText((Element) docs.item(0), "name");

        List<Feature> features = new ArrayList<>();
        List<Polygon> allPolys = new ArrayList<>();
        NodeList pms = doc.getElementsByTagNameNS("*", "Placemark");
        for (int i = 0; i < pms.getLength(); i++) {
            Element pm = (Element) pms.item(i);
            List<Geom> geoms = new ArrayList<>();
            List<Polygon> polys = new ArrayList<>();
            readGeometry(pm, geoms, polys);
            if (geoms.isEmpty()) continue;
            double area = 0, perim = 0;
            int verts = 0;
            for (Geom g : geoms) {
                for (List<double[]> r : g.rings()) {
                    verts += r.size();
                    perim += length(r);
                }
            }
            for (Polygon p : polys) area += areaM2(p);
            allPolys.addAll(polys);
            features.add(new Feature(childText(pm, "name"), childText(pm, "description"), extendedData(pm), geoms,
                    round(area / 10_000, 4), round(perim, 1), verts));
        }

        Geometry union = null;
        if (!allPolys.isEmpty()) {
            List<Geometry> fixed = new ArrayList<>();
            for (Polygon p : allPolys) fixed.add(p.isValid() ? p : p.buffer(0));
            union = UnaryUnionOp.union(fixed);
        }
        double area = union == null ? 0 : areaM2(union) / 10_000;
        double perim = features.stream().mapToDouble(Feature::perimeterM).sum();
        int verts = features.stream().mapToInt(Feature::vertices).sum();

        double[] bbox = null, centroid = null;
        double minLat = 90, maxLat = -90, minLng = 180, maxLng = -180;
        boolean any = false;
        for (Feature ft : features)
            for (Geom g : ft.geoms())
                for (List<double[]> r : g.rings())
                    for (double[] c : r) {
                        any = true;
                        minLat = Math.min(minLat, c[0]);
                        maxLat = Math.max(maxLat, c[0]);
                        minLng = Math.min(minLng, c[1]);
                        maxLng = Math.max(maxLng, c[1]);
                    }
        if (any) {
            bbox = new double[] { minLat, minLng, maxLat, maxLng };
            if (union != null && !union.isEmpty()) {
                var c = union.getInteriorPoint().getCoordinate();
                centroid = new double[] { c.y, c.x };
            } else centroid = new double[] { (minLat + maxLat) / 2, (minLng + maxLng) / 2 };
        }
        return new Parsed(title, features, union, round(area, 4), round(perim, 1), verts, centroid, bbox, hash(union));
    }

    private static void readGeometry(Element pm, List<Geom> geoms, List<Polygon> polys) {
        NodeList pg = pm.getElementsByTagNameNS("*", "Polygon");
        for (int i = 0; i < pg.getLength(); i++) {
            Element p = (Element) pg.item(i);
            List<List<double[]>> rings = new ArrayList<>();
            List<double[]> outer = ringOf(p, "outerBoundaryIs");
            if (outer.size() < 3) continue;
            rings.add(outer);
            NodeList inners = p.getElementsByTagNameNS("*", "innerBoundaryIs");
            List<LinearRing> holes = new ArrayList<>();
            for (int j = 0; j < inners.getLength(); j++) {
                List<double[]> in = coords((Element) inners.item(j));
                if (in.size() < 3) continue;
                rings.add(in);
                holes.add(ring(in));
            }
            geoms.add(new Geom("Polygon", rings));
            polys.add(GF.createPolygon(ring(outer), holes.toArray(LinearRing[]::new)));
        }
        NodeList ls = pm.getElementsByTagNameNS("*", "LineString");
        for (int i = 0; i < ls.getLength(); i++) {
            List<double[]> c = coords((Element) ls.item(i));
            if (c.size() < 2) continue;
            // a closed line traced around a parcel is treated as the parcel boundary
            boolean closed = c.size() >= 4 && same(c.get(0), c.get(c.size() - 1));
            geoms.add(new Geom(closed ? "Polygon" : "LineString", List.of(c)));
            if (closed) polys.add(GF.createPolygon(ring(c)));
        }
        NodeList lr = pm.getElementsByTagNameNS("*", "LinearRing");
        for (int i = 0; i < lr.getLength(); i++) {
            Element r = (Element) lr.item(i);
            if (hasAncestor(r, "Polygon")) continue;
            List<double[]> c = coords(r);
            if (c.size() < 3) continue;
            geoms.add(new Geom("Polygon", List.of(c)));
            polys.add(GF.createPolygon(ring(c)));
        }
        NodeList pt = pm.getElementsByTagNameNS("*", "Point");
        for (int i = 0; i < pt.getLength(); i++) {
            List<double[]> c = coords((Element) pt.item(i));
            if (!c.isEmpty()) geoms.add(new Geom("Point", List.of(List.of(c.get(0)))));
        }
    }

    private static boolean hasAncestor(Node n, String local) {
        for (Node p = n.getParentNode(); p != null; p = p.getParentNode())
            if (local.equals(p.getLocalName())) return true;
        return false;
    }

    private static List<double[]> ringOf(Element polygon, String boundary) {
        NodeList b = polygon.getElementsByTagNameNS("*", boundary);
        return b.getLength() == 0 ? List.of() : coords((Element) b.item(0));
    }

    /** All lat/lng pairs of the first coordinates element below {@code e} (KML order is lng,lat[,alt]). */
    public static List<double[]> coords(Element e) {
        String text;
        if ("coordinates".equals(e.getLocalName())) text = e.getTextContent();
        else {
            NodeList cs = e.getElementsByTagNameNS("*", "coordinates");
            text = cs.getLength() == 0 ? "" : cs.item(0).getTextContent();
        }
        List<double[]> out = new ArrayList<>();
        if (text == null) return out;
        for (String t : text.trim().split("\\s+")) {
            if (t.isBlank()) continue;
            String[] p = t.split(",");
            if (p.length < 2) continue;
            try {
                double lng = Double.parseDouble(p[0]), lat = Double.parseDouble(p[1]);
                if (Math.abs(lat) <= 90 && Math.abs(lng) <= 180) out.add(new double[] { lat, lng });
            } catch (NumberFormatException ignored) {
                // skip malformed tuple
            }
        }
        return out;
    }

    private static LinearRing ring(List<double[]> latLng) {
        List<Coordinate> c = new ArrayList<>();
        for (double[] p : latLng) c.add(new Coordinate(p[1], p[0]));
        if (!c.get(0).equals2D(c.get(c.size() - 1))) c.add(new Coordinate(c.get(0)));
        while (c.size() < 4) c.add(new Coordinate(c.get(0)));
        return GF.createLinearRing(c.toArray(Coordinate[]::new));
    }

    private static boolean same(double[] a, double[] b) {
        return Math.abs(a[0] - b[0]) < 1e-9 && Math.abs(a[1] - b[1]) < 1e-9;
    }

    private static String childText(Element e, String local) {
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling())
            if (n instanceof Element c && local.equals(c.getLocalName())) {
                String t = c.getTextContent();
                return t == null || t.isBlank() ? null : t.trim();
            }
        return null;
    }

    /** ExtendedData Data/value pairs and SchemaData SimpleData fields (attribute table of the placemark). */
    private static Map<String, String> extendedData(Element pm) {
        Map<String, String> out = new LinkedHashMap<>();
        NodeList data = pm.getElementsByTagNameNS("*", "Data");
        for (int i = 0; i < data.getLength(); i++) {
            Element d = (Element) data.item(i);
            String k = d.getAttribute("name");
            String dn = childText(d, "displayName");
            String v = childText(d, "value");
            if (!k.isBlank() || dn != null) out.put(dn != null ? dn : k, v == null ? "" : v);
        }
        NodeList sd = pm.getElementsByTagNameNS("*", "SimpleData");
        for (int i = 0; i < sd.getLength(); i++) {
            Element d = (Element) sd.item(i);
            out.put(d.getAttribute("name"), d.getTextContent() == null ? "" : d.getTextContent().trim());
        }
        return out;
    }

    /** Area in m² on an equirectangular projection centred on the geometry (sub-0.1% error for parcels of a few km). */
    public static double areaM2(Geometry g) {
        if (g == null || g.isEmpty()) return 0;
        var c = g.getEnvelopeInternal().centre();
        double k = Math.cos(Math.toRadians(c.y));
        Geometry p = g.copy();
        p.apply((org.locationtech.jts.geom.CoordinateFilter) co -> {
            co.x = Math.toRadians(co.x - c.x) * EARTH_R * k;
            co.y = Math.toRadians(co.y - c.y) * EARTH_R;
        });
        p.geometryChanged();
        return p.getArea();
    }

    public static double length(List<double[]> latLng) {
        double s = 0;
        for (int i = 1; i < latLng.size(); i++) s += haversine(latLng.get(i - 1), latLng.get(i));
        return s;
    }

    public static double haversine(double[] a, double[] b) {
        double dLat = Math.toRadians(b[0] - a[0]), dLng = Math.toRadians(b[1] - a[1]);
        double h = Math.pow(Math.sin(dLat / 2), 2)
                + Math.cos(Math.toRadians(a[0])) * Math.cos(Math.toRadians(b[0])) * Math.pow(Math.sin(dLng / 2), 2);
        return 2 * EARTH_R * Math.asin(Math.min(1, Math.sqrt(h)));
    }

    private static String hash(Geometry g) {
        if (g == null || g.isEmpty()) return null;
        try {
            Geometry n = g.copy();
            n.apply((org.locationtech.jts.geom.CoordinateFilter) co -> {
                co.x = Math.round(co.x * 1e6) / 1e6;
                co.y = Math.round(co.y * 1e6) / 1e6;
            });
            n.geometryChanged();
            n.normalize();
            byte[] d = MessageDigest.getInstance("SHA-256").digest(new WKTWriter().write(n).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (Exception e) {
            return null;
        }
    }

    public static double round(double v, int dp) {
        double f = Math.pow(10, dp);
        return Math.round(v * f) / f;
    }
}
