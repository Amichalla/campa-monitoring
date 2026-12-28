package in.gov.campa.monitoring.serviceImpl;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import in.gov.campa.monitoring.jpa.Activity;
import in.gov.campa.monitoring.jpa.CampaWork;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.repository.ActivityRepository;
import in.gov.campa.monitoring.service.ActivityService;
import in.gov.campa.monitoring.service.FormService;
import in.gov.campa.monitoring.service.ScoringService;

/**
 * Glue between PARIVESH APO works and TPM&E inspections: picks the log frame for a work, injects a per-activity
 * physical verification section into the logbook, pre-fills answers from the APO, and computes the
 * weighted composite score and the work weightage used for person-wise scoring.
 */
@Component
public class WorkInspectionSupport {
    /** Composite weights (sum = 1). Missing components are dropped and the rest re-normalised. */
    public static final Map<String, Double> WEIGHTS = Map.of(
            "logframe", 0.35, "verification", 0.30, "quality", 0.10, "physical", 0.15, "financial", 0.10);

    private static final String[][] RULES = {
            { "incremental cost of compensatory", "CA" }, { "compensatory afforestation", "CA" },
            { "catchment", "CAT" }, { "wild life management", "IWMP" }, { "wildlife management", "IWMP" },
            { "assisted natural", "ANR" }, { "artificial regeneration", "AR" }, { "silvicultur", "SILV" },
            { "protection of plantations", "PROT" }, { "pest and disease", "PEST" }, { "fire", "FIRE" },
            { "soil and moisture", "SMC" }, { "relocation of villages", "VR" }, { "wildlife habitat", "IWMP" },
            { "wildlife corridors", "IWMP" }, { "animal rescue", "IWMP" }, { "biological diversity", "IWMP" },
            { "nurser", "NUR" }, { "planting material", "NUR" }, { "wood-saving", "WSD" },
            { "inspection paths", "INFRA" }, { "buildings", "INFRA" }, { "survey and mapping", "SURV" },
            { "publicity", "OTH-COMM" }, { "casual engagement", "OTH-COMM" }, { "certification", "OTH-SCI" },
            { "information technology", "OTH-SCI" }, { "office", "OTH-POL" }, { "salary", "OTH-POL" },
            { "sitting fees", "OTH-POL" }, { "staff cars", "OTH-POL" }, { "state authority", "OTH-POL" } };

    private final ActivityRepository activities;
    private final ActivityService activityService;
    private final FormService forms;
    private final ObjectMapper mapper;

    public WorkInspectionSupport(ActivityRepository activities, ActivityService activityService, FormService forms,
            ObjectMapper mapper) {
        this.activities = activities;
        this.activityService = activityService;
        this.forms = forms;
        this.mapper = mapper;
    }

    /** Maps a work's major head (and activity names) to an M&E log-frame activity code. */
    public String logframeCode(String majorhead, String mainName, String workTypeName, JsonNode acts) {
        String head = norm(majorhead);
        for (String[] r : RULES) if (head.contains(r[0])) return r[1];
        StringBuilder text = new StringBuilder(head).append(' ').append(norm(workTypeName));
        for (JsonNode a : acts) text.append(' ').append(norm(a.path("name").asText()));
        JsonNode lf = activityService.matchLogframe(text.toString(), mainName);
        if (lf != null) return lf.path("code").asText();
        return norm(mainName).contains("6(a)") ? "CA" : "OTH-POL";
    }

    public Activity activityFor(CampaWork w) {
        return activityForCode(w.getLogframeCode());
    }

    /** Log-frame (M&E) activity by code, falling back to CA. */
    public Activity activityForCode(String logframeCode) {
        Activity a = findActivity(logframeCode);
        return a != null ? a : activities.findByActiveTrueOrderByCategoryAscGroupNameAscNameAsc().get(0);
    }

    /** Like {@link #activityForCode} but null when no log-frame activity is configured at all. */
    public Activity findActivity(String logframeCode) {
        String code = logframeCode == null ? "CA" : logframeCode;
        return activities.findByCode(code).or(() -> activities.findByCode("CA"))
                .orElseGet(() -> activities.findByActiveTrueOrderByCategoryAscGroupNameAscNameAsc().stream().findFirst().orElse(null));
    }

    /**
     * Work weightage (1.0 - 4.5 points): base 1 + sanctioned fund (1 point per Rs 25 lakh, max 2)
     * + number of APO activities (0.25 per extra activity, max 1) + 0.5 for blocks of 10 ha or more.
     */
    public static double weight(CampaWork w) {
        double lakh = nz(w.getFundNational()) / 100000.0;
        double v = 1 + Math.min(2, lakh / 25.0) + Math.min(1, 0.25 * Math.max(0, w.getActivityCount() - 1));
        if (isHa(w) && nz(w.getApprovedPhysical()) >= 10) v += 0.5;
        return Math.round(v * 100) / 100.0;
    }

    public JsonNode activities(CampaWork w) {
        try {
            return mapper.readTree(w.getActivitiesJson() == null ? "[]" : w.getActivitiesJson());
        } catch (Exception e) {
            return mapper.createArrayNode();
        }
    }

    /** Reported (claimed) physical achievement for an APO activity row. */
    public static Double reported(CampaWork w, JsonNode a, int count) {
        Double v = dbl(a.path("carriedOut"));
        if (v == null && count == 1) v = w.getCarriedOut();
        if (v == null) v = dbl(a.path("approvedPhysical"));
        if (v == null) v = dbl(a.path("quantity"));
        return v;
    }

    /** Form schema for an inspection, with the APO work verification section injected after the site profile. */
    public JsonNode schemaFor(Inspection i) {
        JsonNode base = i.getForm() == null ? mapper.createObjectNode().set("sections", mapper.createArrayNode())
                : forms.schemaOf(i.getForm());
        if (i.getWork() == null) return base;
        ObjectNode schema = base.deepCopy();
        ArrayNode src = (ArrayNode) schema.withArray("sections");
        ArrayNode out = mapper.createArrayNode();
        boolean added = false;
        for (JsonNode s : src) {
            out.add(s);
            if (!added && "site".equals(s.path("id").asText())) {
                out.add(verificationSection(i.getWork(), i.getWorkActivitySeq()));
                added = true;
            }
        }
        if (!added) out.insert(0, verificationSection(i.getWork(), i.getWorkActivitySeq()));
        schema.set("sections", out);
        return schema;
    }

    public ObjectNode verificationSection(CampaWork w) {
        return verificationSection(w, null);
    }

    /** APO verification section; {@code only} (1-based) limits it to one APO activity for activity-wise monitoring. */
    public ObjectNode verificationSection(CampaWork w, Integer only) {
        ObjectNode s = mapper.createObjectNode();
        s.put("id", "apo_work");
        s.put("title", "APO work verification - " + w.getWorkCode());
        s.put("description", "Verify each activity sanctioned in the APO (PARIVESH CAMPA) on the ground. "
                + "Score = physically verified / reported carried-out, banded 0-5 as per the M&E framework.");
        ArrayNode f = s.putArray("fields");
        f.add(field("work_kml_match", "Site boundary matches the KML / APO location", "radio", true)
                .set("options", arr("Yes", "Partially", "No")));
        f.add(field("work_board", "Work display board with APO details present at site", "yesno", false));
        JsonNode acts = activities(w);
        String unit = w.getUnitHeading() == null ? "" : w.getUnitHeading();
        int n = acts.size();
        for (int k = 0; k < n; k++) {
            if (only != null && only != k + 1) continue;
            JsonNode a = acts.get(k);
            String p = "wa" + (k + 1);
            String title = "A" + (k + 1) + ". " + a.path("name").asText("Activity").trim();
            String desc = a.path("description").asText("");
            f.add(field(p + "_h", title + (desc.isBlank() ? "" : " - " + desc.trim()), "heading", false));
            f.add(field(p + "_reported", "Reported carried-out physical", "number", false)
                    .put("readonly", true).put("unit", unit)
                    .put("help", "Physical target (APO): " + fmt(dbl(a.path("approvedPhysical")) != null ? dbl(a.path("approvedPhysical")) : dbl(a.path("quantity")))));
            f.add(field(p + "_verified", "Physically verified on ground", "number", true).put("unit", unit).put("step", "0.01"));
            ObjectNode sc = mapper.createObjectNode();
            JsonNode band = activityService.logframes().path("bands").path("STD");
            sc.put("band", "STD").put("label", band.path("label").asText()).put("mode", "ratio")
                    .put("targetKey", p + "_reported").put("achievedKey", p + "_verified").put("inverse", false);
            sc.set("thresholds", band.path("thresholds"));
            f.add(field(p + "_score", "Verification score - " + title, "score", false)
                    .put("help", "Auto 0-5: " + band.path("label").asText()).set("scoring", sc));
            f.add(field(p + "_quality", "Quality of work", "radio", true)
                    .set("options", arr("Good", "Satisfactory", "Poor", "Not applicable")));
            f.add(field(p + "_records", "Expenditure supported by records (MB / vouchers)", "yesno", false));
            f.add(field(p + "_photos", "Geo-tagged photographs", "photo", false).put("multiple", true));
            f.add(field(p + "_remarks", "Observations", "textarea", false));
        }
        return s;
    }

    /** Answers pre-filled from the APO when the inspection is created. */
    public ObjectNode prefill(CampaWork w) {
        return prefill(w, null);
    }

    /** Answers pre-filled from the APO; {@code only} (1-based) limits the activity figures to one APO activity. */
    public ObjectNode prefill(CampaWork w, Integer only) {
        ObjectNode a = mapper.createObjectNode();
        a.put("site_name", siteName(w));
        a.put("state", title(w.getStateName()));
        a.put("division", w.getDivisionName());
        if (w.getFinYear() != null && w.getFinYear().length() == 9)
            a.put("apo_year", w.getFinYear().substring(0, 5) + w.getFinYear().substring(7));
        if (isHa(w) && w.getApprovedPhysical() != null) a.put("area_ha", w.getApprovedPhysical());
        // amounts are not pre-filled: TPM&E inspectors see only the physical target and record expenditure from site records
        if (w.getLatitude() != null && w.getLongitude() != null)
            a.set("apo_location", mapper.createObjectNode().put("lat", w.getLatitude()).put("lng", w.getLongitude()));
        JsonNode acts = activities(w);
        for (int k = 0; k < acts.size(); k++) {
            if (only != null && only != k + 1) continue;
            Double r = reported(w, acts.get(k), acts.size());
            if (r != null) a.put("wa" + (k + 1) + "_reported", r);
        }
        return a;
    }

    public static String siteName(CampaWork w) {
        return w.getWorkCode() + " - " + (w.getMajorheadName() == null ? "" : w.getMajorheadName().trim());
    }

    public record Composite(Double composite, String grade, Map<String, Double> components,
            Map<String, Double> weights, Double physicalPct, Double financialPct, Double workWeight, List<String> flags) {}

    /** Weighted composite of log-frame indicators, ground verification, quality, reported progress and fund use. */
    public Composite composite(CampaWork w, ScoringService.Result r, JsonNode answers) {
        Map<String, Double> c = new LinkedHashMap<>();
        List<String> flags = new ArrayList<>();
        double lf = 0, vf = 0;
        int nl = 0, nv = 0;
        for (var x : r.indicators()) {
            if (x.score() == null) continue;
            if (x.key().startsWith("wa")) {
                vf += x.score();
                nv++;
                if (x.input() != null && x.input() < 80) flags.add("Physical shortfall: " + x.label().replace("Verification score - ", "")
                        + " (" + x.input() + "% of reported)");
            } else {
                lf += x.score();
                nl++;
            }
        }
        c.put("logframe", nl == 0 ? null : round2(lf / nl));
        c.put("verification", nv == 0 ? null : round2(vf / nv));
        double q = 0;
        int nq = 0;
        Iterator<Map.Entry<String, JsonNode>> it = answers.fields();
        while (it.hasNext()) {
            var e = it.next();
            if (!e.getKey().endsWith("_quality")) continue;
            Double v = switch (e.getValue().asText("")) {
                case "Good" -> 5.0;
                case "Satisfactory" -> 3.0;
                case "Poor" -> 1.0;
                default -> null;
            };
            if (v != null) {
                q += v;
                nq++;
            }
        }
        c.put("quality", nq == 0 ? null : round2(q / nq));
        Double phys = pct(w.getCarriedOut(), w.getApprovedPhysical());
        Double fin = pct(w.getUtilisedFund(), w.getFundNational());
        c.put("physical", phys == null ? null : (double) band(Math.min(phys, 100)));
        c.put("financial", fin == null ? null : (double) band(Math.min(fin, 100)));
        if (phys != null && phys > 105) flags.add("Reported physical exceeds approved (" + phys + "%)");
        if (fin != null && fin > 100) flags.add("Fund utilised exceeds National CAMPA approval (" + fin + "%)");
        if ("No".equals(answers.path("work_kml_match").asText())) flags.add("Site does not match the APO KML");
        // DEMO-OFF KML: uncomment to red-flag inspections where the inspector's GPS was outside the APO KML
        // JsonNode kc = answers.path("_kml_check");
        // if (kc.path("inside").isBoolean() && !kc.path("inside").asBoolean())
        //     flags.add("Inspector GPS was outside the APO KML boundary"
        //             + (kc.path("distanceM").isNumber() ? " (" + Math.round(kc.path("distanceM").asDouble()) + " m away)" : ""));
        double sum = 0, wsum = 0;
        for (var e : c.entrySet()) {
            if (e.getValue() == null) continue;
            sum += e.getValue() * WEIGHTS.get(e.getKey());
            wsum += WEIGHTS.get(e.getKey());
        }
        Double comp = wsum == 0 ? null : round2(sum / wsum);
        return new Composite(comp, ScoringServiceImpl.grade(comp), c, WEIGHTS, phys, fin, weight(w), flags);
    }

    public static int band(double pct) {
        int[] t = { 10, 20, 40, 60, 80 };
        int s = 0;
        for (int x : t) if (pct > x) s++;
        return s;
    }

    public static Double pct(Double a, Double b) {
        if (a == null || b == null || b <= 0) return null;
        return round2(a * 100.0 / b);
    }

    public static boolean isHa(CampaWork w) {
        return w.getUnitHeading() != null && w.getUnitHeading().toLowerCase(Locale.ROOT).contains("ha");
    }

    public static String title(String s) {
        if (s == null) return null;
        StringBuilder b = new StringBuilder();
        for (String p : s.toLowerCase(Locale.ROOT).split(" ")) {
            if (p.isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            b.append(List.of("and", "of", "the").contains(p) ? p : Character.toUpperCase(p.charAt(0)) + p.substring(1));
        }
        return b.toString();
    }

    public static double nz(Double d) {
        return d == null ? 0 : d;
    }

    public static Double round2(double d) {
        return Math.round(d * 100) / 100.0;
    }

    public static Double dbl(JsonNode n) {
        if (n == null || n.isMissingNode() || n.isNull()) return null;
        if (n.isNumber()) return n.asDouble();
        try {
            return Double.valueOf(n.asText().trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static String fmt(Double d) {
        if (d == null) return "-";
        return d == Math.rint(d) ? String.format("%,.0f", d) : String.format("%,.2f", d);
    }

    public static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    private ObjectNode field(String key, String label, String type, boolean required) {
        ObjectNode f = mapper.createObjectNode();
        f.put("key", key);
        f.put("label", label);
        f.put("type", type);
        f.put("required", required);
        return f;
    }

    private ArrayNode arr(String... v) {
        ArrayNode a = mapper.createArrayNode();
        for (String s : v) a.add(s);
        return a;
    }
}
