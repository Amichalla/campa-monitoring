package in.gov.campa.monitoring.serviceImpl;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import in.gov.campa.monitoring.service.ActivityService;

/**
 * Builds a mobile-friendly inspection logbook form from an M&E log frame:
 * site profile -> one section per "work to be measured" (target/achieved, auto score, evidence,
 * geo-tagged photos, remarks) -> optional FAO ANR data sheets -> overall observations.
 */
@Component
public class FormGenerator {
    private final ObjectMapper mapper;
    private final ActivityService activities;

    public FormGenerator(ObjectMapper mapper, ActivityService activities) {
        this.mapper = mapper;
        this.activities = activities;
    }

    public ObjectNode generate(String activityName, String groupName) {
        JsonNode lf = activities.matchLogframe(activityName, groupName);
        ObjectNode schema = mapper.createObjectNode();
        schema.put("title", "Site Inspection Logbook - " + activityName);
        schema.put("source", lf == null ? "Generic TPM&E template"
                : "M&E Framework log frame: " + lf.path("name").asText());
        ArrayNode sections = schema.putArray("sections");
        sections.add(siteSection());
        if (lf != null) {
            int i = 1;
            JsonNode bands = activities.logframes().path("bands");
            for (JsonNode w : lf.path("works")) {
                sections.add(workSection("w" + i++, w, bands.path(w.path("band").asText("STD"))));
            }
            if (lf.path("datasheets").asBoolean(false)) {
                sections.add(sampleUnitSheet());
                sections.add(treesSheet());
                sections.add(groundFloraSheet());
            }
        } else {
            ObjectNode generic = mapper.createObjectNode()
                    .put("work", activityName).put("indicator", "Physical achievement vs target")
                    .put("band", "STD").put("method", "Physical verification").putNull("evidence");
            generic.putArray("evidence").add("Geo-tagged photographs").add("Measurement books / records");
            sections.add(workSection("w1", generic, activities.logframes().path("bands").path("STD")));
        }
        return schema;
    }

    /** Site profile section shared by every logbook. */
    public ObjectNode siteSection() {
        ObjectNode s = section("site", "Site profile", "Identification of the inspected site (as per APO/SoR).");
        ArrayNode f = s.withArray("fields");
        f.add(field("site_name", "Site / plantation name", "text", true));
        f.add(field("inspection_date", "Date of inspection", "date", true));
        f.add(field("state", "State / UT", "text", true));
        f.add(field("division", "Forest division", "text", true));
        f.add(field("range", "Range / beat", "text", false));
        f.add(field("apo_year", "APO year of sanction", "select", true).set("options",
                arr("2019-20", "2020-21", "2021-22", "2022-23", "2023-24", "2024-25", "2025-26", "2026-27")));
        f.add(field("area_ha", "Treated area (ha)", "number", false));
        f.add(field("gps", "GPS location of site", "gps", true));
        f.add(field("kml", "KML / boundary file", "file", false));
        f.add(field("site_photos", "Site photographs (geo-tagged)", "photo", false).put("multiple", true));
        return s;
    }

    /** Section for one log-frame "work to be measured" (target/achieved, auto score 0-5, evidence, photos, remarks). */
    public ObjectNode indicatorSection(String id, JsonNode w) {
        return workSection(id, w, activities.logframes().path("bands").path(w.path("band").asText("STD")));
    }

    /** FAO ANR data sheets 2-4. */
    public List<ObjectNode> dataSheets() {
        return List.of(sampleUnitSheet(), treesSheet(), groundFloraSheet());
    }

    private ObjectNode workSection(String id, JsonNode w, JsonNode band) {
        ObjectNode s = section(id, w.path("work").asText(),
                "Indicator: " + w.path("indicator").asText() + ". Method: " + w.path("method").asText());
        ArrayNode f = s.withArray("fields");
        String mode = band.path("mode").asText("ratio");
        ObjectNode scoring = mapper.createObjectNode();
        scoring.put("band", w.path("band").asText("STD"));
        scoring.put("label", band.path("label").asText());
        scoring.set("thresholds", band.path("thresholds"));
        scoring.put("inverse", band.path("inverse").asBoolean(false));
        scoring.put("mode", mode);
        switch (mode) {
            case "ratio" -> {
                f.add(field(id + "_target", "Target / approved (" + w.path("indicator").asText() + ")", "number", true));
                f.add(field(id + "_achieved", "Achieved / physically verified", "number", true));
                scoring.put("targetKey", id + "_target").put("achievedKey", id + "_achieved");
            }
            case "percent" -> {
                f.add(field(id + "_value", w.path("indicator").asText() + " (%)", "number", true)
                        .put("min", 0).put("max", 100).put("unit", "%"));
                scoring.put("valueKey", id + "_value");
            }
            default -> {
                f.add(field(id + "_value", w.path("indicator").asText(), "number", true).put("step", "0.01"));
                scoring.put("valueKey", id + "_value");
            }
        }
        f.add(field(id + "_score", "Score - " + w.path("work").asText(), "score", false)
                .put("help", "Auto-calculated 0-5: " + band.path("label").asText())
                .set("scoring", scoring));
        ArrayNode ev = mapper.createArrayNode();
        for (JsonNode e : w.path("evidence")) ev.add(e.asText());
        if (!ev.isEmpty()) f.add(field(id + "_evidence", "Verifiable evidence checked", "checkbox", false).set("options", ev));
        f.add(field(id + "_quality", "Quality of work", "radio", false)
                .set("options", arr("Good", "Satisfactory", "Poor", "Not applicable")));
        f.add(field(id + "_photos", "Geo-tagged photographs", "photo", false).put("multiple", true));
        f.add(field(id + "_remarks", "Observations / deviations", "textarea", false));
        return s;
    }

    private ObjectNode sampleUnitSheet() {
        ObjectNode s = section("ds2", "Data Sheet 2: Sample unit details (FAO ANR)",
                "Circular sample units 10 m diameter. Photos at SU centre pole looking N, W, S, E.");
        ArrayNode f = s.withArray("fields");
        f.add(field("su_id", "Sample unit ID", "text", false));
        f.add(field("su_plot", "Plot type", "radio", false).set("options", arr("ANR plot", "Control plot")));
        f.add(field("su_elevation", "Elevation range (m)", "text", false));
        f.add(field("su_gps", "SU centre GPS", "gps", false));
        f.add(field("su_fire", "Sign of fire", "yesno", false));
        f.add(field("su_erosion", "Sign of erosion", "yesno", false));
        f.add(field("su_photos", "Photos N / E / S / W", "photo", false).put("multiple", true));
        f.add(field("su_features", "Other distinguishing features", "textarea", false));
        return s;
    }

    private ObjectNode treesSheet() {
        ObjectNode s = section("ds3", "Data Sheet 3: Trees (> 50 cm) within 5 m radius",
                "Record local & scientific name, height, RCD/GBH, health score (0-3), crown width, coppice shoots.");
        ObjectNode t = field("trees", "Trees", "table", false);
        ArrayNode cols = t.putArray("columns");
        cols.add(field("local_name", "Local name", "text", false));
        cols.add(field("sci_name", "Scientific name", "text", false));
        cols.add(field("height_cm", "Height (cm)", "number", false));
        cols.add(field("rcd_mm", "RCD (mm)", "number", false));
        cols.add(field("gbh_cm", "GBH (cm)", "number", false));
        cols.add(field("health", "Health (0-3)", "select", false).set("options", arr("0", "1", "2", "3")));
        cols.add(field("crown_cm", "Crown width (cm)", "number", false));
        cols.add(field("coppice", "Coppicing shoots", "number", false));
        s.withArray("fields").add(t);
        return s;
    }

    private ObjectNode groundFloraSheet() {
        ObjectNode s = section("ds4", "Data Sheet 4: Ground flora (Braun-Blanquet)", "Cover score per structural feature.");
        ArrayNode f = s.withArray("fields");
        ArrayNode bb = arr("0.1", "1", "2", "3", "4", "5");
        for (String feature : List.of("Rock", "Bare soil", "Leaf litter", "All grasses", "All other herbs", "Shrubs",
                "Tree crown cover")) {
            f.add(field("gf_" + feature.toLowerCase().replaceAll("[^a-z]+", "_"), feature, "select", false)
                    .set("options", bb));
        }
        ObjectNode t = field("gf_species", "Species cover", "table", false);
        ArrayNode cols = t.putArray("columns");
        cols.add(field("local_name", "Local name", "text", false));
        cols.add(field("sci_name", "Scientific name", "text", false));
        cols.add(field("score", "Score", "select", false).set("options", bb));
        cols.add(field("is_tree", "Tree seedling?", "yesno", false));
        f.add(t);
        return s;
    }

    private ObjectNode section(String id, String title, String description) {
        ObjectNode s = mapper.createObjectNode();
        s.put("id", id);
        s.put("title", title);
        s.put("description", description);
        s.putArray("fields");
        return s;
    }

    private ObjectNode field(String key, String label, String type, boolean required) {
        ObjectNode f = mapper.createObjectNode();
        f.put("key", key);
        f.put("label", label);
        f.put("type", type);
        f.put("required", required);
        return f;
    }

    private ArrayNode arr(String... values) {
        ArrayNode a = mapper.createArrayNode();
        for (String v : values) a.add(v);
        return a;
    }
}
