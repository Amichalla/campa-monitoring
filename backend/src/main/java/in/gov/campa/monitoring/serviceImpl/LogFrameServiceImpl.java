package in.gov.campa.monitoring.serviceImpl;

import java.io.InputStream;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.dto.LogFrameDto;
import in.gov.campa.monitoring.dto.LogFrameMetaDto;
import in.gov.campa.monitoring.dto.LogFrameRequest;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.CampaActivity;
import in.gov.campa.monitoring.jpa.FormTemplate;
import in.gov.campa.monitoring.jpa.LogFrame;
import in.gov.campa.monitoring.repository.ActivityRepository;
import in.gov.campa.monitoring.repository.CampaActivityRepository;
import in.gov.campa.monitoring.repository.FormTemplateRepository;
import in.gov.campa.monitoring.repository.LogFrameRepository;
import in.gov.campa.monitoring.service.ActivityService;
import in.gov.campa.monitoring.service.ActivityTreeService;
import in.gov.campa.monitoring.service.FormService;
import in.gov.campa.monitoring.service.LogFrameService;

/** CRUD, seeding and publishing of designer log frames. Only National (CEO / National admin) may design. */
@Service
public class LogFrameServiceImpl implements LogFrameService {
    private final LogFrameRepository logframes;
    private final LogFrameCompiler compiler;
    private final FormService forms;
    private final FormTemplateRepository formRepo;
    private final ActivityRepository activityRepo;
    private final ActivityService activities;
    private final CampaActivityRepository campaActivities;
    private final ActivityTreeService tree;
    private final ObjectMapper mapper;

    public LogFrameServiceImpl(LogFrameRepository logframes, LogFrameCompiler compiler, FormService forms, FormTemplateRepository formRepo,
            ActivityRepository activityRepo, ActivityService activities, CampaActivityRepository campaActivities, ActivityTreeService tree,
            ObjectMapper mapper) {
        this.logframes = logframes;
        this.compiler = compiler;
        this.forms = forms;
        this.formRepo = formRepo;
        this.activityRepo = activityRepo;
        this.activities = activities;
        this.campaActivities = campaActivities;
        this.tree = tree;
        this.mapper = mapper;
    }

    @Override
    public LogFrameMetaDto meta() {
        Set<String> evidence = new LinkedHashSet<>();
        for (JsonNode a : activities.logframes().path("activities"))
            for (JsonNode w : a.path("works"))
                for (JsonNode e : w.path("evidence")) evidence.add(e.asText());
        return new LogFrameMetaDto(compiler.bands(), LogFrameCompiler.FIELD_TYPES, List.copyOf(evidence),
                List.of("MANDATORY", "OPTIONAL", "OTHER"));
    }

    @Transactional(readOnly = true)
    @Override
    public List<LogFrameDto> list() {
        Map<Long, Long> linked = new HashMap<>();
        for (Object[] r : campaActivities.countByLogframe()) linked.put((Long) r[0], (Long) r[1]);
        return logframes.findAllByOrderByCategoryAscCodeAsc().stream().map(l -> dto(l, false, linked.getOrDefault(l.getId(), 0L))).toList();
    }

    @Transactional(readOnly = true)
    @Override
    public LogFrameDto get(Long id) {
        return dto(load(id), true);
    }

    @Transactional
    @Override
    public LogFrameDto create(AppUser actor, LogFrameRequest r) {
        requireDesigner(actor);
        if (logframes.existsByCodeIgnoreCase(r.code().trim())) throw ApiException.badRequest("Log frame code '" + r.code() + "' already exists");
        compiler.validate(r.definition());
        LogFrame l = new LogFrame();
        l.setCode(r.code().trim().toUpperCase());
        apply(l, r, actor);
        return dto(logframes.save(l), true);
    }

    @Transactional
    @Override
    public LogFrameDto update(AppUser actor, Long id, LogFrameRequest r) {
        requireDesigner(actor);
        LogFrame l = load(id);
        if (!l.getCode().equalsIgnoreCase(r.code().trim())) {
            if (logframes.existsByCodeIgnoreCase(r.code().trim())) throw ApiException.badRequest("Log frame code '" + r.code() + "' already exists");
            l.setCode(r.code().trim().toUpperCase());
        }
        compiler.validate(r.definition());
        apply(l, r, actor);
        l.setVersion(l.getVersion() + 1);
        return dto(l, true);
    }

    @Transactional
    @Override
    public void delete(AppUser actor, Long id) {
        requireDesigner(actor);
        LogFrame l = load(id);
        if (l.getFormTemplateId() != null) throw ApiException.badRequest("Published log frames cannot be deleted (their form is in use)");
        if (campaActivities.countByLogframeId(id) > 0) throw ApiException.badRequest("Unlink the CAMPA activities from this log frame first");
        logframes.delete(l);
    }

    @Transactional(readOnly = true)
    @Override
    public JsonNode preview(Long id) {
        LogFrame l = load(id);
        return compiler.compile(l.getName(), read(l.getDefinitionJson()));
    }

    @Override
    public JsonNode previewDraft(JsonNode definition, String name) {
        compiler.validate(definition);
        return compiler.compile(name == null || name.isBlank() ? "Draft" : name, definition);
    }

    @Transactional
    @Override
    public LogFrameDto publish(AppUser actor, Long id, Long activityId) {
        requireDesigner(actor);
        LogFrame l = load(id);
        JsonNode def = read(l.getDefinitionJson());
        compiler.validate(def);
        JsonNode schema = compiler.compile(l.getName(), def);
        Long act = activityId != null ? activityId
                : l.getActivityId() != null ? l.getActivityId() : activityRepo.findByCode(l.getCode()).map(a -> a.getId()).orElse(null);
        String desc = "Log frame " + l.getCode() + " v" + l.getVersion() + (l.getDescription() == null ? "" : " - " + l.getDescription());
        FormService.FormRequest req = new FormService.FormRequest(act, "Inspection logbook - " + l.getName(), desc, schema, true);
        FormTemplate f = l.getFormTemplateId() != null && formRepo.existsById(l.getFormTemplateId())
                ? forms.update(actor, l.getFormTemplateId(), req)
                : forms.create(actor, req);
        l.setFormTemplateId(f.getId());
        l.setActivityId(act);
        l.setStatus(LogFrame.Status.PUBLISHED);
        l.setPublishedVersion(l.getVersion());
        l.setUpdatedByName(actor.getFullName());
        l.setUpdatedAt(Instant.now());
        return dto(l, true);
    }

    @Transactional
    @Override
    public int seed() {
        JsonNode catalog = readResource("seed/activity-logframes.json");
        Set<String> perActivity = new HashSet<>();
        for (JsonNode p : catalog.path("programmes")) perActivity.add(p.path("code").asText().toUpperCase(Locale.ROOT));
        int n = 0;
        for (JsonNode a : activities.logframes().path("activities")) {
            String code = a.path("code").asText();
            // Programmes with per-activity log frames (CA, ANR, AR) no longer get one combined log frame.
            if (code.isBlank() || perActivity.contains(code.toUpperCase(Locale.ROOT)) || logframes.existsByCodeIgnoreCase(code)) continue;
            LogFrame l = new LogFrame();
            l.setCode(code.toUpperCase());
            l.setName(a.path("name").asText());
            l.setCategory(a.path("category").asText(null));
            l.setDescription("M&E Framework for CAMPA - Table 9 log frame");
            l.setDefinitionJson(compiler.fromSeed(a).toString());
            l.setSource("SEED");
            l.setUpdatedByName("System");
            logframes.save(l);
            n++;
        }
        return n + seedPerActivity(catalog, perActivity);
    }

    /**
     * One published log frame per CAMPA activity of each programme (CA - Fencing, CA - Nursery, ANR - Fencing ...), linked
     * to that activity. Activities still on the old combined seed log frame (code CA / ANR / AR) are moved over and the
     * combined draft is removed when nothing uses it any more.
     */
    private int seedPerActivity(JsonNode catalog, Set<String> programmeCodes) {
        Map<Long, LogFrame> legacy = new HashMap<>();
        for (String c : programmeCodes)
            logframes.findByCodeIgnoreCase(c).filter(l -> "SEED".equals(l.getSource())).ifPresent(l -> legacy.put(l.getId(), l));
        Set<String> skip = new HashSet<>();
        for (JsonNode s : catalog.path("skip")) skip.add(ActivityTreeServiceImpl.norm(s.asText()));
        int created = 0;
        for (JsonNode p : catalog.path("programmes")) {
            String prog = p.path("code").asText().toUpperCase(Locale.ROOT);
            long subId = p.path("subActivityId").asLong();
            Map<String, Seed> groups = new LinkedHashMap<>();
            for (CampaActivity a : campaActivities.findBySubActivityIdAndActiveTrueOrderByWorkTypeIdAscSortOrderAsc(subId)) {
                String name = ActivityTreeServiceImpl.norm(a.getName());
                if (skip.contains(name)) continue;
                Seed s = seedFor(catalog, prog, a);
                groups.computeIfAbsent(s.code(), k -> s).names().add(a.getName());
            }
            for (Seed s : groups.values()) {
                LogFrame l = logframes.findByCodeIgnoreCase(s.code()).orElse(null);
                if (l == null) {
                    ObjectNode def = definition(s.template(), p);
                    compiler.validate(def);
                    l = new LogFrame();
                    l.setCode(s.code());
                    l.setName(p.path("name").asText() + " - " + s.title());
                    l.setCategory(p.path("category").asText(null));
                    l.setDescription("Inspection log frame for '" + s.title() + "' under " + p.path("name").asText());
                    l.setDefinitionJson(def.toString());
                    l.setSource("SEED");
                    l.setUpdatedByName("System");
                    logframes.save(l);
                    publish(systemActor(), l.getId(), null);
                    created++;
                }
                tree.bindByName(l.getId(), s.names(), subId, legacy.keySet());
            }
        }
        for (LogFrame l : legacy.values())
            if (l.getFormTemplateId() == null && campaActivities.countByLogframeId(l.getId()) == 0) logframes.delete(l);
        return created;
    }

    private record Seed(String code, String title, JsonNode template, Set<String> names) {}

    private Seed seedFor(JsonNode catalog, String prog, CampaActivity a) {
        String name = ActivityTreeServiceImpl.norm(a.getName());
        for (JsonNode t : catalog.path("templates")) {
            for (JsonNode m : t.path("match"))
                if (ActivityTreeServiceImpl.norm(m.asText()).equals(name))
                    return new Seed(prog + "-" + t.path("code").asText(), t.path("name").asText(), t, new LinkedHashSet<>());
            var it = t.path("perActivity").fields();
            while (it.hasNext()) {
                var e = it.next();
                if (ActivityTreeServiceImpl.norm(e.getKey()).equals(name))
                    return new Seed(prog + "-" + e.getValue().asText(), t.path("name").asText() + ": " + a.getName(), t, new LinkedHashSet<>());
            }
        }
        String code = prog + "-A" + a.getActivityId();
        return new Seed(code.length() > 20 ? code.substring(0, 20) : code, a.getName(), catalog.path("fallback"), new LinkedHashSet<>());
    }

    /** Template -> designer definition: fills section / item ids and defaults items without a kind to fields. */
    private ObjectNode definition(JsonNode template, JsonNode programme) {
        ObjectNode def = mapper.createObjectNode();
        def.put("includeSiteProfile", true);
        def.put("includeSummary", true);
        def.put("datasheets", template.path("datasheets").asBoolean(false)
                || programme.path("datasheets").asBoolean(false) && template.path("ecological").asBoolean(false));
        ArrayNode sections = def.putArray("sections");
        int s = 0, f = 0, i = 0;
        for (JsonNode src : template.path("sections")) {
            ObjectNode sec = ((ObjectNode) src).deepCopy();
            sec.put("id", "s" + ++s);
            if (!sec.has("description")) sec.put("description", "");
            ArrayNode items = mapper.createArrayNode();
            for (JsonNode it : src.path("items")) {
                ObjectNode item = ((ObjectNode) it).deepCopy();
                boolean indicator = "indicator".equals(item.path("kind").asText());
                item.put("kind", indicator ? "indicator" : "field");
                item.put("id", indicator ? "i" + ++i : "f" + ++f);
                if (!indicator && !item.has("required")) item.put("required", false);
                items.add(item);
            }
            sec.set("items", items);
            sections.add(sec);
        }
        return def;
    }

    private static AppUser systemActor() {
        AppUser system = new AppUser();
        system.setRole(Role.NATIONAL_ADMIN);
        system.setFullName("System");
        return system;
    }

    private JsonNode readResource(String path) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return mapper.readTree(in);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot read " + path, e);
        }
    }

    @Transactional
    @Override
    public Long seedPublished(String code, String name, String category, String description, JsonNode def) {
        if (logframes.existsByCodeIgnoreCase(code)) return null;
        compiler.validate(def);
        LogFrame l = new LogFrame();
        l.setCode(code.toUpperCase());
        l.setName(name);
        l.setCategory(category);
        l.setDescription(description);
        l.setDefinitionJson(def.toString());
        l.setSource("SEED");
        l.setUpdatedByName("System");
        logframes.save(l);
        publish(systemActor(), l.getId(), null);
        return l.getId();
    }

    private void apply(LogFrame l, LogFrameRequest r, AppUser actor) {
        l.setName(r.name().trim());
        l.setCategory(r.category());
        l.setDescription(r.description());
        l.setDefinitionJson(r.definition().toString());
        l.setUpdatedByName(actor.getFullName());
        l.setUpdatedAt(Instant.now());
    }

    private LogFrameDto dto(LogFrame l, boolean withDefinition) {
        return dto(l, withDefinition, l.getId() == null ? 0 : campaActivities.countByLogframeId(l.getId()));
    }

    private LogFrameDto dto(LogFrame l, boolean withDefinition, long linked) {
        JsonNode def = read(l.getDefinitionJson());
        int sections = def.path("sections").size();
        int indicators = 0;
        int fields = 0;
        for (JsonNode s : def.path("sections"))
            for (JsonNode it : s.path("items")) {
                if ("indicator".equals(it.path("kind").asText())) indicators++;
                else fields++;
            }
        boolean dirty = l.getPublishedVersion() == null || l.getPublishedVersion() != l.getVersion();
        return new LogFrameDto(l.getId(), l.getCode(), l.getName(), l.getCategory(), l.getDescription(), l.getStatus().name(),
                l.getVersion(), l.getPublishedVersion(), dirty, l.getFormTemplateId(), l.getActivityId(), sections, indicators, fields,
                linked, l.getUpdatedByName(), l.getUpdatedAt(), withDefinition ? def : null);
    }

    private LogFrame load(Long id) {
        return logframes.findById(id).orElseThrow(() -> ApiException.notFound("Log frame"));
    }

    private JsonNode read(String json) {
        try {
            return mapper.readTree(json);
        } catch (Exception e) {
            throw new IllegalStateException("Corrupt log frame definition", e);
        }
    }

    private static void requireDesigner(AppUser actor) {
        if (actor == null || !Role.NATIONAL.contains(actor.getRole()))
            throw ApiException.forbidden("Only National (CEO / National admin) can design log frames");
    }
}
