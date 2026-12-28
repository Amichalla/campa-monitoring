package in.gov.campa.monitoring.service;

import java.time.Instant;
import java.util.List;

/**
 * What else lies on a KML site: railway lines, roads, rivers / canals, power lines, schools, hospitals, religious
 * places, buildings, settlements, farmland, water bodies... from OpenStreetMap (Overpass API). For every feature the
 * length / area inside the boundary and the % of the KML area it takes are computed (lines use a typical corridor
 * width, or the OSM width tag). Results are cached per KML in kml_land; the first call runs in the background.
 */
public interface KmlLandService {

    record Category(String category, String group, boolean concern, String color, int inside, int nearby, double lengthM, double areaHa, double pct) {
    }

    record Feature(String id, String category, String name, String detail, boolean concern, String color, boolean inside, Double lengthM, Double areaHa, Double pct, Double distanceM, Double widthM, String type, List<List<double[]>> lines, List<List<List<double[]>>> polygons, double[] point) {
    }

    record Land(String uuid, String status, String error, Instant fetchedAt, String source, Double kmlAreaHa, double footprintHa, double footprintPct, int insideCount, int nearbyCount, List<Category> categories, List<Feature> features, List<String> notes) {

        public Land withStatus(String s, String err) {
            return new Land(uuid, s, err, fetchedAt, source, kmlAreaHa, footprintHa, footprintPct, insideCount, nearbyCount, categories, features, notes);
        }
    }

    /**
     * Cached result, or starts the OpenStreetMap lookup in the background (status RUNNING; poll again).
     */
    Land get(String uuid, boolean refresh);
}
