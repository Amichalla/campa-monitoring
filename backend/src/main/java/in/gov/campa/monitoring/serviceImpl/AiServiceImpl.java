package in.gov.campa.monitoring.serviceImpl;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;

import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.service.AiService;
import in.gov.campa.monitoring.service.ScoringService;

/**
 * AI features. Uses an LLM when AI_BASE_URL is configured; every method has a deterministic, rule-based fallback
 * so the portal works fully offline / on NIC infrastructure without external AI.
 */
@Service
public class AiServiceImpl implements AiService {
    private final AiClient client;
    private final ObjectMapper mapper;

    public AiServiceImpl(AiClient client, ObjectMapper mapper) {
        this.client = client;
        this.mapper = mapper;
    }

    @Override
    public boolean llmEnabled() {
        return client.enabled();
    }

    // ------------------------------------------------------------------ forms

    @Override
    public JsonNode refineForm(JsonNode base, String prompt) {
        if (prompt == null || prompt.isBlank()) return base;
        if (client.enabled()) {
            String out = client.complete(List.of(
                    msg("system", """
                            You design mobile site-inspection forms for CAMPA (Compensatory Afforestation) third-party \
                            monitoring. You receive a JSON form schema and an instruction. Return ONLY the full updated \
                            JSON schema with the same structure: {title, source, sections:[{id,title,description,fields:[{key,label,type,required,options?,columns?,scoring?,unit?}]}]}. \
                            Allowed field types: text, textarea, number, date, time, select, radio, checkbox, yesno, gps, photo, file, table, score, signature, heading, email, phone. \
                            Keep existing keys unchanged, use snake_case unique keys for new fields."""),
                    msg("user", "Instruction: " + prompt + "\n\nSchema:\n" + base.toString())), 0.2, true);
            JsonNode parsed = parse(out);
            if (parsed != null && parsed.path("sections").isArray() && parsed.path("sections").size() > 0) return parsed;
        }
        return ruleRefine(base, prompt);
    }

    /** Offline: "add tree height, girth, canopy cover" -> appends fields in an "Additional checks" section. */
    private JsonNode ruleRefine(JsonNode base, String prompt) {
        ObjectNode copy = base.deepCopy();
        String p = prompt.trim();
        String lower = p.toLowerCase(Locale.ROOT);
        int idx = lower.indexOf("add ");
        String list = idx >= 0 ? p.substring(idx + 4) : p;
        List<String> items = new ArrayList<>();
        for (String s : list.split(",|;|\\band\\b|\\baur\\b|\\n")) {
            String t = s.replaceAll("(?i)fields?|questions?|please|bhi", "").trim();
            if (t.length() >= 2 && t.length() <= 80) items.add(t);
        }
        if (items.isEmpty()) return copy;
        ArrayNode sections = copy.withArray("sections");
        ObjectNode sec = sections.addObject();
        sec.put("id", "additional_" + System.currentTimeMillis() % 100000);
        sec.put("title", "Additional checks");
        sec.put("description", "Added from: " + p);
        ArrayNode fields = sec.putArray("fields");
        for (String it : items) {
            String l = it.toLowerCase(Locale.ROOT);
            ObjectNode f = fields.addObject();
            f.put("key", "x_" + l.replaceAll("[^a-z0-9]+", "_").replaceAll("(^_|_$)", ""));
            f.put("label", Character.toUpperCase(it.charAt(0)) + it.substring(1));
            String type = l.matches(".*(photo|image|picture|tasveer).*") ? "photo"
                    : l.matches(".*(gps|location|lat|coordinate).*") ? "gps"
                    : l.matches(".*(date|tarikh).*") ? "date"
                    : l.matches(".*(yes|whether|available|present|hai kya).*") ? "yesno"
                    : l.matches(".*(height|girth|number|count|area|ha|percent|%|rate|km|cm|length|width|depth|no\\.).*") ? "number"
                    : l.matches(".*(remark|comment|observation|description|detail).*") ? "textarea" : "text";
            f.put("type", type);
            f.put("required", false);
            if (type.equals("photo")) f.put("multiple", true);
        }
        return copy;
    }

    // ------------------------------------------------------------ inspections

    @Override
    public String inspectionSummary(Inspection i, JsonNode schema, JsonNode answers, ScoringService.Result r) {
        String rule = ruleInspectionSummary(i, answers, r);
        if (!client.enabled()) return rule;
        String facts;
        try {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("activity", i.getActivity() == null ? null : i.getActivity().getName());
            f.put("site", i.getSiteName());
            f.put("state", i.getStateName());
            f.put("division", i.getDivisionName());
            f.put("average", r.average());
            f.put("grade", r.grade());
            f.put("indicators", r.indicators());
            f.put("observations", textAnswers(schema, answers));
            facts = mapper.writeValueAsString(f);
        } catch (Exception e) {
            return rule;
        }
        String out = client.complete(List.of(
                msg("system", """
                        You are a CAMPA third-party monitoring & evaluation analyst. Write a concise inspection summary \
                        (max 180 words) with: overall assessment, strengths, gaps (indicators scoring 0-2), and 3 \
                        actionable recommendations aligned to the M&E framework. Plain text with short bullet lines."""),
                msg("user", facts)), 0.3, false);
        return out == null ? rule : out;
    }

    private String ruleInspectionSummary(Inspection i, JsonNode answers, ScoringService.Result r) {
        StringBuilder sb = new StringBuilder();
        String act = i.getActivity() == null ? "the activity" : i.getActivity().getName();
        sb.append("Site ").append(nz(i.getSiteName())).append(" (").append(act).append(")");
        if (r.average() != null) {
            sb.append(" scored ").append(r.average()).append("/5 - ").append(r.grade()).append(" across ")
                    .append(r.scored()).append(" of ").append(r.total()).append(" indicators.\n");
        } else {
            sb.append(": no measurable indicators were scored yet.\n");
        }
        var strong = r.indicators().stream().filter(x -> x.score() != null && x.score() >= 4).toList();
        var weak = r.indicators().stream().filter(x -> x.score() != null && x.score() <= 2).toList();
        var missing = r.indicators().stream().filter(x -> x.score() == null).toList();
        if (!strong.isEmpty()) sb.append("Strengths: ")
                .append(strong.stream().map(x -> x.label() + " (" + x.score() + ")").collect(Collectors.joining("; "))).append(".\n");
        if (!weak.isEmpty()) {
            sb.append("Gaps: ")
                    .append(weak.stream().map(x -> x.label() + " (" + x.score() + ")").collect(Collectors.joining("; "))).append(".\n");
            sb.append("Recommendations:\n");
            int n = 0;
            for (var w : weak) {
                if (n++ >= 4) break;
                sb.append("- ").append(recommend(w.band(), w.label())).append("\n");
            }
        }
        if (!missing.isEmpty()) sb.append("Data not recorded for ").append(missing.size())
                .append(" indicator(s); complete measurements for an objective score.\n");
        int photos = i.getPhotoCount();
        if (photos < 3) sb.append("Only ").append(photos).append(" geo-tagged photo(s) attached; at least 3 are recommended as evidence.\n");
        if (i.getLatitude() == null) sb.append("GPS location of the site was not captured.\n");
        return sb.toString().trim();
    }

    private static String recommend(String band, String label) {
        String l = label == null ? "" : label.toLowerCase(Locale.ROOT);
        if (l.contains("surviv")) return "Undertake casualty replacement and strengthen watering / protection to improve " + label + ".";
        if (l.contains("fire")) return "Create and maintain fire lines, engage fire watchers before the fire season.";
        if (l.contains("soil") || l.contains("moisture") || l.contains("check dam") || l.contains("trench"))
            return "Repair / desilt soil & moisture conservation structures and verify design specifications for " + label + ".";
        if (l.contains("nursery") || l.contains("seedling")) return "Improve nursery practices (grading, hardening, record keeping) for " + label + ".";
        if (l.contains("fenc") || l.contains("protection") || l.contains("graz")) return "Repair fencing / engage watch & ward to reduce biotic pressure.";
        if (l.contains("weed") || l.contains("invasive") || l.contains("lantana")) return "Schedule follow-up uprooting of invasive species and monitor regrowth.";
        if ("INV".equals(band)) return "Reduce the negative factor measured under " + label + " through targeted field action.";
        return "Prepare an action plan with timelines to improve " + label + " and verify in the next inspection.";
    }

    private List<String> textAnswers(JsonNode schema, JsonNode answers) {
        List<String> out = new ArrayList<>();
        for (JsonNode s : schema.path("sections")) for (JsonNode f : s.path("fields")) {
            String type = f.path("type").asText();
            if (!type.equals("textarea") && !type.equals("text")) continue;
            String v = answers.path(f.path("key").asText()).asText("");
            if (!v.isBlank()) out.add(f.path("label").asText() + ": " + (v.length() > 300 ? v.substring(0, 300) : v));
            if (out.size() > 25) return out;
        }
        return out;
    }

    // ------------------------------------------------------------------- chat

    @Override
    public String chat(AppUser user, String message, List<ChatTurn> history, String statsContext) {
        String m = message == null ? "" : message.trim();
        if (m.isEmpty()) return "Please type a question.";
        if (client.enabled()) {
            List<Map<String, String>> msgs = new ArrayList<>();
            msgs.add(msg("system", SYSTEM_GUIDE
                    + "\nCurrent user: " + (user == null ? "public visitor (not logged in)"
                            : user.getFullName() + ", role " + user.getRole().getLabel()
                                    + (user.getStateName() == null ? "" : ", state " + user.getStateName()))
                    + (statsContext == null ? "" : "\nLive portal statistics visible to this user (JSON): " + statsContext)));
            if (history != null) history.stream().skip(Math.max(0, history.size() - 10))
                    .forEach(h -> msgs.add(msg("assistant".equals(h.role()) ? "assistant" : "user", h.content())));
            msgs.add(msg("user", m));
            String out = client.complete(msgs, 0.4, false);
            if (out != null) return out;
        }
        return ruleChat(user, m, statsContext);
    }

    private static final String SYSTEM_GUIDE = """
            You are the AI assistant of the CAMPA TPM&E (Third Party Monitoring & Evaluation) portal (Ministry of Environment, \
            Forest and Climate Change, India). Answer briefly and helpfully in the user's language (English, Hindi or Hinglish).
            Portal facts:
            - Login: PARIVESH single sign-on (DFOs / State CAMPA officials) or TPM&E local login.
            - TPM&E hierarchy: National Admin creates Facilitators; each Facilitator creates its own Team Leads and Field Enumerators \
            State/UT-wise, can promote a Field Enumerator to Team Lead and assign Field Enumerators to a Team Lead of the same State/UT.
            - Every inspection save records the device UUID; the device is registered against the user, facilitator and State/UT.
            - Site inspections (logbook): pick an activity (from the CAMPA progress API), the dynamic form opens, capture GPS, \
            geo-tagged photos, measurements; indicators are auto-scored 0-5 using the M&E framework marking bands; \
            grades Excellent >=4.5, Very Good >=3.5, Good >=2.5, Average >=1.5, else Poor. Workflow: Field Enumerator submits -> \
            Team Lead verifies -> Facilitator approves. Drafts save offline.
            - CAMPA APO works are synced from PARIVESH; Facilitators can randomly assign works for inspection.
            - Forms are versioned and can be extended by National Admin in the Form Builder (with AI suggestions).
            - The CAMPA Chronicle newsletter is a separate portal (not part of TPM&E).
            - Every table has PDF, print, CSV and Excel (with pivot) export.
            - Install on iPhone: open in Safari -> Share -> Add to Home Screen, then enable notifications (iOS 16.4+).
            Never invent numbers: use only the statistics provided.""";

    private record Faq(String[] keys, String answer) {}

    private static final List<Faq> FAQ = List.of(
            new Faq(new String[] { "team lead", "teamlead", "tl ", "promote", "ground worker", "gw", "member", "team bana", "field enumerator" },
                    "Team management: open **Team** (Facilitator login) -> *Add member*, choose Team Lead or Field Enumerator. To promote a Field Enumerator use *Make Team Lead*; to place Field Enumerators under a Team Lead use *Assign Team Lead*. Only the National Admin can create Facilitators."),
            new Faq(new String[] { "facilitator" },
                    "The State/UT Authority records the contract with a Monitoring Entity from **Contracts & assignments** and creates the Portal Facilitator login there. After activation the Portal Facilitator adds Team Leads and Field Enumerators (with Aadhaar and photograph) from **Users**."),
            new Faq(new String[] { "inspection", "logbook", "site visit", "nirikshan", "form fill", "inspect" },
                    "Site inspection: go to **Inspections -> New**, choose the activity and site, then fill the logbook form on your phone - capture GPS, geo-tagged photos and measurements. Scores are calculated automatically (0-5 per indicator). Save as draft (works offline) and *Submit*; your Team Lead verifies and the Facilitator approves."),
            new Faq(new String[] { "score", "marking", "grade", "band", "rating" },
                    "Scoring follows the M&E framework marking bands: each indicator gets 0-5 from its achievement % or measured value (inverse indicators like mortality are reversed). Overall grade: Excellent >=4.5, Very Good >=3.5, Good >=2.5, Average >=1.5, otherwise Poor."),
            new Faq(new String[] { "form builder", "new field", "add field", "dynamic form", "form edit", "form change" },
                    "National Admin can open **Form Builder**, pick an activity, add/edit sections and fields (text, number, GPS, photo, table, score...) or type an instruction for the AI to suggest fields. Each save creates a new version; old inspections keep their version."),
            new Faq(new String[] { "activity", "activities", "campa api", "sync" },
                    "Activities come from the CAMPA progress API (getProgresStateDetail). National Admin can press **Sync** on the Activities page; if the API is unavailable the M&E framework activity list is used."),
            new Faq(new String[] { "excel", "pdf", "export", "download", "print", "pivot" },
                    "Every table has buttons for **Excel** (includes a ready Pivot sheet), **PDF**, **CSV** and **Print**. Each inspection also has its own PDF report."),
            new Faq(new String[] { "notification", "push", "iphone", "ios", "install", "app", "home screen" },
                    "Install the app: on iPhone open the portal in Safari -> Share -> *Add to Home Screen*, open it from the icon and tap *Enable notifications* (iOS 16.4+). On Android/desktop use the *Install* prompt. You will then receive push alerts for assignments and reviews."),
            new Faq(new String[] { "parivesh", "login", "password", "sign in" },
                    "Two logins are available: **PARIVESH** (use your PARIVESH credentials - for DFOs and State CAMPA) and **TPM&E** (username/password created by National Admin or your Facilitator). You can change your TPM&E password from the profile menu."));

    private String ruleChat(AppUser user, String m, String stats) {
        String l = " " + m.toLowerCase(Locale.ROOT) + " ";
        if (l.matches(".*\\b(hi|hello|hey|namaste|namaskar|helo)\\b.*") && l.length() < 30)
            return "Namaste" + (user == null ? "" : " " + user.getFullName()) + "! I am your CAMPA TPM&E assistant. Ask me about inspections, APO works, scores, logbook forms or team management.";
        if (stats != null && l.matches(".*(how many|kitne|kitna|count|total|status|stats|summary|pending|dashboard|average|report).*"))
            return "Here is the latest summary visible to you:\n" + humanStats(stats);
        Faq best = null;
        int bestHits = 0;
        for (Faq f : FAQ) {
            int hits = 0;
            for (String k : f.keys()) if (l.contains(k)) hits++;
            if (hits > bestHits) {
                bestHits = hits;
                best = f;
            }
        }
        if (best != null) return best.answer();
        return "I can help with: logging in (PARIVESH / TPM&E), creating team members, filling inspection logbooks, scores, "
                + "APO works, exports and installing the app on iPhone. Please rephrase your question"
                + (client.enabled() ? "." : " (advanced AI answers are enabled when the administrator configures AI_BASE_URL).");
    }

    private String humanStats(String stats) {
        try {
            JsonNode n = mapper.readTree(stats);
            StringBuilder sb = new StringBuilder();
            n.fields().forEachRemaining(e -> {
                if (e.getValue().isObject()) {
                    sb.append("- ").append(label(e.getKey())).append(": ");
                    List<String> parts = new ArrayList<>();
                    e.getValue().fields().forEachRemaining(x -> parts.add(label(x.getKey()) + " " + x.getValue().asText()));
                    sb.append(String.join(", ", parts)).append("\n");
                } else if (e.getValue().isValueNode()) {
                    sb.append("- ").append(label(e.getKey())).append(": ").append(e.getValue().asText()).append("\n");
                }
            });
            return sb.toString().trim();
        } catch (Exception e) {
            return stats;
        }
    }

    private static String label(String key) {
        String s = key.replaceAll("([a-z])([A-Z])", "$1 $2").replace('_', ' ').toLowerCase(Locale.ROOT);
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // ---------------------------------------------------------------- helpers

    private JsonNode parse(String s) {
        if (s == null) return null;
        try {
            String t = s.trim();
            if (t.startsWith("```")) t = t.replaceAll("^```(json)?", "").replaceAll("```$", "").trim();
            return mapper.readTree(t);
        } catch (Exception e) {
            return null;
        }
    }

    private static Map<String, String> msg(String role, String content) {
        return Map.of("role", role, "content", content == null ? "" : content);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
