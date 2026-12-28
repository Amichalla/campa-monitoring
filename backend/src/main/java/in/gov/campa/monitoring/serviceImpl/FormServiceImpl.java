package in.gov.campa.monitoring.serviceImpl;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.validation.FieldMath;
import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.Activity;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.FormTemplate;
import in.gov.campa.monitoring.repository.ActivityRepository;
import in.gov.campa.monitoring.repository.FormTemplateRepository;
import in.gov.campa.monitoring.service.FormService;

@Service
public class FormServiceImpl implements FormService {
    public static final Set<String> FIELD_TYPES = Set.of("text", "textarea", "number", "date", "time", "select", "radio",
            "checkbox", "yesno", "gps", "photo", "file", "table", "score", "signature", "heading", "email", "phone",
            "formula", "interval_photo");

    private final FormTemplateRepository forms;
    private final ActivityRepository activities;
    private final FormGenerator generator;
    private final ObjectMapper mapper;

    public FormServiceImpl(FormTemplateRepository forms, ActivityRepository activities, FormGenerator generator,
            ObjectMapper mapper) {
        this.forms = forms;
        this.activities = activities;
        this.generator = generator;
        this.mapper = mapper;
    }

    @Override
    public FormTemplate get(Long id) {
        return forms.findById(id).orElseThrow(() -> ApiException.notFound("Form"));
    }

    @Transactional
    @Override
    public FormTemplate create(AppUser actor, FormRequest r) {
        requireDesigner(actor);
        FormTemplate f = new FormTemplate();
        f.setFormKey(UUID.randomUUID().toString());
        apply(f, r, actor);
        return forms.save(f);
    }

    @Transactional
    @Override
    public FormTemplate update(AppUser actor, Long id, FormRequest r) {
        requireDesigner(actor);
        FormTemplate old = get(id);
        FormTemplate latest = forms.findByFormKeyOrderByVersionDesc(old.getFormKey()).get(0);
        latest.setCurrent(false);
        FormTemplate f = new FormTemplate();
        f.setFormKey(old.getFormKey());
        f.setVersion(latest.getVersion() + 1);
        f.setActivity(old.getActivity());
        f.setName(old.getName());
        f.setDescription(old.getDescription());
        f.setSchemaJson(old.getSchemaJson());
        f.setPublished(old.isPublished());
        if (r.activityId() == null) f.setActivity(null);
        apply(f, r, actor);
        return forms.save(f);
    }

    @Transactional
    @Override
    public FormTemplate generateForActivity(AppUser actor, Long activityId) {
        requireDesigner(actor);
        Activity a = activities.findById(activityId).orElseThrow(() -> ApiException.notFound("Activity"));
        JsonNode schema = generator.generate(a.getName(), a.getGroupName());
        FormTemplate f = new FormTemplate();
        f.setFormKey(UUID.randomUUID().toString());
        f.setActivity(a);
        f.setName("Inspection logbook - " + a.getName());
        f.setDescription(schema.path("source").asText());
        f.setSchemaJson(schema.toString());
        f.setCreatedByName(actor == null ? "System" : actor.getFullName());
        return forms.save(f);
    }

    @Transactional
    @Override
    public FormTemplate copy(AppUser actor, Long id, Long activityId, String name) {
        requireDesigner(actor);
        FormTemplate src = get(id);
        FormTemplate f = new FormTemplate();
        f.setFormKey(UUID.randomUUID().toString());
        Activity a = activityId == null ? src.getActivity()
                : activities.findById(activityId).orElseThrow(() -> ApiException.notFound("Activity"));
        f.setActivity(a);
        f.setName(name != null && !name.isBlank() ? name.trim()
                : a != null && (src.getActivity() == null || !a.getId().equals(src.getActivity().getId())) ? "Logbook - " + a.getName()
                : src.getName() + " (copy)");
        f.setDescription(src.getDescription());
        f.setSchemaJson(src.getSchemaJson());
        f.setPublished(false);
        f.setCreatedByName(actor == null ? "System" : actor.getFullName());
        return forms.save(f);
    }

    @Transactional
    @Override
    public void archive(AppUser actor, Long id) {
        requireDesigner(actor);
        FormTemplate f = get(id);
        f.setPublished(false);
    }

    @Override
    public List<FormTemplate> versions(Long id) {
        return forms.findByFormKeyOrderByVersionDesc(get(id).getFormKey());
    }

    private void apply(FormTemplate f, FormRequest r, AppUser actor) {
        if (r.activityId() != null)
            f.setActivity(activities.findById(r.activityId()).orElseThrow(() -> ApiException.notFound("Activity")));
        if (r.name() != null && !r.name().isBlank()) f.setName(r.name().trim());
        if (r.description() != null) f.setDescription(r.description());
        if (r.published() != null) f.setPublished(r.published());
        if (r.schema() != null) {
            validate(r.schema());
            f.setSchemaJson(r.schema().toString());
        }
        if (f.getName() == null || f.getSchemaJson() == null) throw ApiException.badRequest("Name and schema are required");
        f.setCreatedByName(actor.getFullName());
    }

    @Override
    public void validate(JsonNode schema) {
        JsonNode sections = schema.path("sections");
        if (!sections.isArray() || sections.isEmpty()) throw ApiException.badRequest("Form needs at least one section");
        Set<String> keys = new HashSet<>();
        Map<String, String> types = new HashMap<>();
        for (JsonNode s : sections) {
            if (s.path("title").asText().isBlank()) throw ApiException.badRequest("Every section needs a title");
            if (s.path("repeatable").asBoolean(false)) {
                String sk = s.path("key").asText();
                if (!sk.matches("[A-Za-z][A-Za-z0-9_]{0,60}"))
                    throw ApiException.badRequest("Repeatable section '" + s.path("title").asText() + "' needs a valid key");
                if (!keys.add(sk)) throw ApiException.badRequest("Duplicate key '" + sk + "'");
                int min = s.path("minRows").asInt(0), max = s.path("maxRows").asInt(0);
                if (min < 0 || max < 0 || (max > 0 && min > max))
                    throw ApiException.badRequest("Section '" + s.path("title").asText() + "': min rows cannot exceed max rows");
            }
            for (JsonNode fld : s.path("fields")) {
                String key = fld.path("key").asText();
                String type = fld.path("type").asText();
                if (!key.matches("[A-Za-z][A-Za-z0-9_]{0,60}"))
                    throw ApiException.badRequest("Invalid field key '" + key + "'");
                if (!keys.add(key)) throw ApiException.badRequest("Duplicate field key '" + key + "'");
                if (!FIELD_TYPES.contains(type)) throw ApiException.badRequest("Unknown field type '" + type + "'");
                if (fld.path("label").asText().isBlank()) throw ApiException.badRequest("Field '" + key + "' needs a label");
                types.put(key, type);
            }
        }
        for (JsonNode s : sections) {
            String from = s.path("rowsFromKey").asText("");
            if (s.path("repeatable").asBoolean(false) && !from.isBlank() && !keys.contains(from))
                throw ApiException.badRequest("Section '" + s.path("title").asText() + "' takes its row count from unknown field '" + from + "'");
            for (JsonNode fld : s.path("fields")) {
                String label = fld.path("label").asText();
                for (String rule : List.of("showIf", "requiredIf")) {
                    String dep = fld.path(rule).path("key").asText("");
                    if (dep.isBlank()) continue;
                    if (dep.equals(fld.path("key").asText()) || !keys.contains(dep))
                        throw ApiException.badRequest("Field '" + label + "' has a " + rule + " rule on unknown field '" + dep + "'");
                }
                String type = fld.path("type").asText();
                if ("formula".equals(type)) {
                    String expr = fld.path("formula").asText("");
                    if (expr.isBlank()) throw ApiException.badRequest("Calculated field '" + label + "' needs a formula");
                    try {
                        FieldMath.check(expr);
                    } catch (IllegalArgumentException e) {
                        throw ApiException.badRequest("Calculated field '" + label + "': " + e.getMessage());
                    }
                    for (String ref : FieldMath.references(expr))
                        if (ref.equals(fld.path("key").asText()) || !keys.contains(ref))
                            throw ApiException.badRequest("Calculated field '" + label + "' uses unknown field '" + ref + "'");
                }
                if ("interval_photo".equals(type)) {
                    String lk = fld.path("lengthKey").asText("");
                    if (!lk.isBlank() && !Set.of("number", "formula").contains(types.getOrDefault(lk, "")))
                        throw ApiException.badRequest("Interval photos '" + label + "' must take length from a number field");
                    if ("fixed".equals(fld.path("intervalMode").asText("")) && fld.path("interval").asDouble(0) <= 0)
                        throw ApiException.badRequest("Interval photos '" + label + "' needs an interval in metres");
                    for (JsonNode t : fld.path("tiers"))
                        if (t.path("every").asDouble(0) <= 0)
                            throw ApiException.badRequest("Interval photos '" + label + "': every tier needs a positive interval");
                }
            }
        }
    }

    @Override
    public boolean isDesigner(AppUser actor) {
        return actor != null && Role.NATIONAL.contains(actor.getRole());
    }

    private void requireDesigner(AppUser actor) {
        if (actor != null && !Role.NATIONAL.contains(actor.getRole()))
            throw ApiException.forbidden("Only National (CEO / National admin) can design inspection forms");
    }

    @Override
    public JsonNode schemaOf(FormTemplate f) {
        try {
            JsonNode schema = mapper.readTree(f.getSchemaJson());
            // dropped from every logbook: the "Overall assessment" section and the site profile's financial fields;
            // forms built earlier still carry them
            if (schema.path("sections").isArray())
                for (java.util.Iterator<JsonNode> sec = schema.path("sections").iterator(); sec.hasNext();)
                    if ("summary".equals(sec.next().path("id").asText())) sec.remove();
            for (JsonNode s : schema.path("sections"))
                if ("site".equals(s.path("id").asText()) && s.path("fields").isArray())
                    for (java.util.Iterator<JsonNode> it = s.path("fields").iterator(); it.hasNext();)
                        if (DROPPED_SITE_FIELDS.contains(it.next().path("key").asText())) it.remove();
            return schema;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static final java.util.Set<String> DROPPED_SITE_FIELDS = java.util.Set.of("sanctioned_amount", "expenditure", "officials_present");
}
