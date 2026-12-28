package in.gov.campa.monitoring.serviceImpl;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import in.gov.campa.monitoring.dto.LogFrameMetaDto.FieldType;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.service.ActivityService;
import in.gov.campa.monitoring.service.FormService;

/**
 * Validates a designer definition and compiles it into the dynamic-form schema used by inspections.
 * Indicator blocks expand into target/achieved (or value), auto score 0-5 by band, evidence checklist, quality,
 * geo-tagged photos and remarks; field blocks are copied as-is.
 */
@Component
public class LogFrameCompiler {
    public static final List<FieldType> FIELD_TYPES = List.of(
            new FieldType("text", "Short text", "type", false),
            new FieldType("textarea", "Long text", "align-left", false),
            new FieldType("number", "Number", "hash", false),
            new FieldType("date", "Date", "calendar", false),
            new FieldType("time", "Time", "clock", false),
            new FieldType("select", "Dropdown", "chevron-down", true),
            new FieldType("radio", "Single choice", "circle-dot", true),
            new FieldType("checkbox", "Multiple choice", "check-square", true),
            new FieldType("yesno", "Yes / No", "toggle", false),
            new FieldType("gps", "GPS location", "map-pin", false),
            new FieldType("photo", "Geo-tagged photo", "camera", false),
            new FieldType("file", "File / KML", "paperclip", false),
            new FieldType("interval_photo", "Interval photos (by length)", "ruler", false),
            new FieldType("formula", "Calculated (formula / %)", "calculator", false),
            new FieldType("signature", "Signature", "pen", false),
            new FieldType("email", "Email", "mail", false),
            new FieldType("phone", "Phone", "phone", false),
            new FieldType("heading", "Heading / note", "heading", false));

    private static final Set<String> TYPES = new HashSet<>(FIELD_TYPES.stream().map(FieldType::type).toList());
    private static final Set<String> WITH_OPTIONS = Set.of("select", "radio", "checkbox");

    private final ObjectMapper mapper;
    private final FormGenerator generator;
    private final FormService forms;
    private final ActivityService activities;

    public LogFrameCompiler(ObjectMapper mapper, FormGenerator generator, FormService forms, ActivityService activities) {
        this.mapper = mapper;
        this.generator = generator;
        this.forms = forms;
        this.activities = activities;
    }

    public JsonNode bands() {
        return activities.logframes().path("bands");
    }

    public void validate(JsonNode def) {
        JsonNode sections = def.path("sections");
        if (!sections.isArray() || sections.isEmpty()) throw ApiException.badRequest("Add at least one section");
        JsonNode bands = bands();
        int n = 0;
        for (JsonNode s : sections) {
            n++;
            if (s.path("title").asText("").isBlank()) throw ApiException.badRequest("Section " + n + " needs a title");
            JsonNode items = s.path("items");
            if (!items.isArray() || items.isEmpty())
                throw ApiException.badRequest("Section '" + s.path("title").asText() + "' is empty - drag an indicator or field into it");
            boolean repeatable = s.path("repeatable").asBoolean(false);
            for (JsonNode it : items) {
                String kind = it.path("kind").asText();
                if ("indicator".equals(kind)) {
                    if (repeatable)
                        throw ApiException.badRequest("Section '" + s.path("title").asText() + "' repeats per row - indicators cannot be placed in it, use fields");
                    if (it.path("work").asText("").isBlank() || it.path("indicator").asText("").isBlank())
                        throw ApiException.badRequest("Every indicator needs a 'work to be measured' and an indicator");
                    if (!bands.has(it.path("band").asText("STD")))
                        throw ApiException.badRequest("Unknown score band '" + it.path("band").asText() + "'");
                } else if ("field".equals(kind)) {
                    String type = it.path("type").asText();
                    if (!TYPES.contains(type)) throw ApiException.badRequest("Unknown field type '" + type + "'");
                    if (it.path("label").asText("").isBlank()) throw ApiException.badRequest("Every field needs a label");
                    if (WITH_OPTIONS.contains(type) && (!it.path("options").isArray() || it.path("options").isEmpty()))
                        throw ApiException.badRequest("Field '" + it.path("label").asText() + "' needs options");
                } else {
                    throw ApiException.badRequest("Unknown block kind '" + kind + "'");
                }
            }
        }
        forms.validate(compile("Validation", def));
    }

    public ObjectNode compile(String title, JsonNode def) {
        ObjectNode schema = mapper.createObjectNode();
        schema.put("title", "Site Inspection Logbook - " + title);
        schema.put("source", "Log frame designer");
        ArrayNode out = schema.putArray("sections");
        if (def.path("includeSiteProfile").asBoolean(true)) out.add(generator.siteSection());
        int w = 0;
        int s = 0;
        for (JsonNode sec : def.path("sections")) {
            s++;
            ObjectNode fs = mapper.createObjectNode();
            fs.put("id", "lf" + s);
            fs.put("title", sec.path("title").asText());
            fs.put("description", sec.path("description").asText(""));
            if (sec.path("repeatable").asBoolean(false)) {
                fs.put("repeatable", true);
                fs.put("key", sec.path("key").asText(""));
                for (String k : List.of("minRows", "maxRows")) if (sec.path(k).canConvertToInt()) fs.put(k, sec.path(k).asInt());
                for (String k : List.of("addLabel", "rowsFromKey"))
                    if (!sec.path(k).asText("").isBlank()) fs.put(k, sec.path(k).asText());
            }
            ArrayNode fields = fs.putArray("fields");
            for (JsonNode it : sec.path("items")) {
                if ("indicator".equals(it.path("kind").asText())) {
                    w++;
                    ObjectNode compiled = generator.indicatorSection("w" + w, it);
                    ObjectNode heading = mapper.createObjectNode();
                    heading.put("key", "w" + w + "_heading");
                    heading.put("label", it.path("work").asText());
                    heading.put("type", "heading");
                    heading.put("required", false);
                    heading.put("help", compiled.path("description").asText());
                    fields.add(heading);
                    compiled.path("fields").forEach(fields::add);
                } else {
                    fields.add(copyField(it));
                }
            }
            out.add(fs);
        }
        if (def.path("datasheets").asBoolean(false)) generator.dataSheets().forEach(out::add);
        return schema;
    }

    private ObjectNode copyField(JsonNode it) {
        ObjectNode f = mapper.createObjectNode();
        f.put("key", it.path("key").asText());
        f.put("label", it.path("label").asText());
        f.put("type", it.path("type").asText());
        f.put("required", it.path("required").asBoolean(false));
        for (String k : List.of("help", "placeholder", "unit", "formula", "lengthKey", "intervalMode"))
            if (it.hasNonNull(k) && !it.path(k).asText().isBlank()) f.put(k, it.path(k).asText());
        for (String k : List.of("min", "max", "decimals", "interval", "maxPoints")) if (it.path(k).isNumber()) f.set(k, it.path(k));
        if (it.path("multiple").asBoolean(false)) f.put("multiple", true);
        if (it.path("readonly").asBoolean(false)) f.put("readonly", true);
        if (it.path("options").isArray()) f.set("options", it.path("options"));
        if (it.path("tiers").isArray() && !it.path("tiers").isEmpty()) f.set("tiers", it.path("tiers"));
        if (it.path("showIf").isObject()) f.set("showIf", it.path("showIf"));
        if (it.path("requiredIf").isObject()) f.set("requiredIf", it.path("requiredIf"));
        return f;
    }

    /** Converts a seed log frame from logframes.json into a designer definition (one section per work). */
    public ObjectNode fromSeed(JsonNode lf) {
        ObjectNode def = mapper.createObjectNode();
        def.put("includeSiteProfile", true);
        def.put("includeSummary", false);
        def.put("datasheets", lf.path("datasheets").asBoolean(false));
        ArrayNode sections = def.putArray("sections");
        int i = 0;
        for (JsonNode w : lf.path("works")) {
            i++;
            ObjectNode s = sections.addObject();
            s.put("id", "s" + i);
            s.put("title", w.path("work").asText());
            s.put("description", "");
            ObjectNode it = s.putArray("items").addObject();
            it.put("kind", "indicator");
            it.put("id", "i" + i);
            it.put("work", w.path("work").asText());
            it.put("indicator", w.path("indicator").asText());
            it.put("band", w.path("band").asText("STD"));
            it.put("method", w.path("method").asText());
            it.set("evidence", w.path("evidence").isArray() ? w.path("evidence") : mapper.createArrayNode());
        }
        return def;
    }
}
