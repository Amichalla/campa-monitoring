package in.gov.campa.monitoring.serviceImpl;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.dto.AnalyticsDtos.Query;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.CampaWork;
import in.gov.campa.monitoring.jpa.FormTemplate;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.jpa.LogFrame;
import in.gov.campa.monitoring.jpa.MasterCircle;
import in.gov.campa.monitoring.jpa.MasterDivision;
import in.gov.campa.monitoring.repository.FormTemplateRepository;
import in.gov.campa.monitoring.repository.LogFrameRepository;
import in.gov.campa.monitoring.repository.MasterCircleRepository;
import in.gov.campa.monitoring.repository.MasterDivisionRepository;
import in.gov.campa.monitoring.service.FormAnalyticsService;
import in.gov.campa.monitoring.service.ScoringService;

/**
 * Widgets on the data captured in log-frame inspection forms: any number / score field aggregated (sum, average,
 * min, max, count) or any choice field counted per option, by State, circle, division, year, activity, inspector or
 * month. Reporting roles see approved inspections only; TPM&E roles see submitted, verified and approved ones.
 */
@Service
public class FormAnalyticsServiceImpl implements FormAnalyticsService {
    public static final List<String> GROUPS = List.of("state", "circle", "division", "finYear", "activity", "inspector",
            "month", "status", "answer");
    public static final List<String> AGGS = List.of("sum", "avg", "min", "max", "count");
    public static final Set<String> NUMERIC = Set.of("number", "score");
    public static final Set<String> CHOICE = Set.of("select", "radio", "checkbox", "yesno");
    /** Pseudo fields every log frame has. */
    public static final String SCORE = "__score", LF_SCORE = "__logframeScore";
    private static final Set<Inspection.Status> DONE = Set.of(Inspection.Status.SUBMITTED, Inspection.Status.VERIFIED,
            Inspection.Status.APPROVED);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy-MM").withZone(ZoneId.of("Asia/Kolkata"));

    private final LogFrameRepository logframes;
    private final FormTemplateRepository forms;
    private final MasterDivisionRepository divisions;
    private final MasterCircleRepository circles;
    private final ScoringService scoring;
    private final ObjectMapper mapper;
    private final EntityManager em;

    public FormAnalyticsServiceImpl(LogFrameRepository logframes, FormTemplateRepository forms, MasterDivisionRepository divisions,
            MasterCircleRepository circles, ScoringService scoring, ObjectMapper mapper, EntityManager em) {
        this.logframes = logframes;
        this.forms = forms;
        this.divisions = divisions;
        this.circles = circles;
        this.scoring = scoring;
        this.mapper = mapper;
        this.em = em;
    }

    @Transactional(readOnly = true)
    @Override
    public List<LogframeFields> catalog(AppUser me) {
        guard(me);
        List<LogframeFields> out = new ArrayList<>();
        for (LogFrame l : logframes.findAll()) {
            if (l.getFormTemplateId() == null) continue;
            FormTemplate f = forms.findById(l.getFormTemplateId()).orElse(null);
            if (f == null) continue;
            long n = em.createQuery("select count(i) from Inspection i where i.form.formKey = :k and i.status in :st", Long.class)
                    .setParameter("k", f.getFormKey()).setParameter("st", statuses(me)).getSingleResult();
            out.add(new LogframeFields(l.getId(), l.getCode(), l.getName(), n, fields(f)));
        }
        out.sort(Comparator.comparing(LogframeFields::name, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    @Override
    public List<Field> fields(FormTemplate f) {
        List<Field> out = new ArrayList<>();
        out.add(new Field(SCORE, "Inspection score (composite)", "score", "Summary", List.of(), true));
        out.add(new Field(LF_SCORE, "Log frame indicator score (avg.)", "score", "Summary", List.of(), true));
        JsonNode schema = read(f.getSchemaJson());
        for (JsonNode s : schema.path("sections")) {
            for (JsonNode fl : s.path("fields")) {
                String type = fl.path("type").asText();
                if (!NUMERIC.contains(type) && !CHOICE.contains(type)) continue;
                List<String> opts = new ArrayList<>();
                if ("yesno".equals(type)) opts.addAll(List.of("Yes", "No"));
                fl.path("options").forEach(o -> opts.add(o.isObject() ? o.path("label").asText(o.path("value").asText()) : o.asText()));
                out.add(new Field(fl.path("key").asText(), fl.path("label").asText(fl.path("key").asText()), type,
                        s.path("title").asText(""), opts, NUMERIC.contains(type)));
            }
        }
        return out;
    }

    @Transactional(readOnly = true)
    @Override
    public FormResult data(AppUser me, Long logframeId, String fieldKey, String agg, String groupBy, Query q) {
        guard(me);
        LogFrame lf = logframes.findById(logframeId).orElseThrow(() -> ApiException.notFound("Log frame"));
        if (lf.getFormTemplateId() == null) throw ApiException.badRequest("Publish the log frame first - it has no form yet");
        FormTemplate form = forms.findById(lf.getFormTemplateId()).orElseThrow(() -> ApiException.notFound("Form"));
        Field field = fields(form).stream().filter(x -> x.key().equals(fieldKey)).findFirst()
                .orElseThrow(() -> ApiException.badRequest("Field '" + fieldKey + "' is not a number, score or choice field"));
        String dim = GROUPS.contains(groupBy) ? groupBy : "state";
        if ("answer".equals(dim) && field.numeric()) dim = "state";
        String fn = AGGS.contains(agg) ? agg : (field.numeric() ? "avg" : "count");
        JsonNode schema = read(form.getSchemaJson());

        Map<Long, Long> circleOfDiv = new HashMap<>();
        Map<Long, String> circleName = new HashMap<>();
        if ("circle".equals(dim) || q.circleId() != null) {
            for (MasterCircle c : circles.findAll()) if (c.getCircleId() != null) circleName.put(c.getCircleId(), c.getName());
            for (MasterDivision d : divisions.findAll())
                if (d.getDivId() != null && d.getCircleId() != null) circleOfDiv.put(d.getDivId(), d.getCircleId());
        }

        List<Inspection> list = em.createQuery("select i from Inspection i left join fetch i.work left join fetch i.inspector"
                + " where i.form.formKey = :k and i.status in :st", Inspection.class)
                .setParameter("k", form.getFormKey()).setParameter("st", statuses(me)).getResultList();

        Map<String, List<Double>> nums = new LinkedHashMap<>();
        Map<String, Map<String, Long>> choices = new LinkedHashMap<>();
        Map<String, Long> answered = new LinkedHashMap<>();
        long matched = 0;
        for (Inspection i : list) {
            if (!visible(me, i) || !matches(i, q, circleOfDiv)) continue;
            matched++;
            JsonNode answers = read(i.getAnswersJson());
            if (field.numeric()) {
                Double v = numeric(i, field, schema, answers);
                if (v == null) continue;
                String g = group(i, dim, circleOfDiv, circleName);
                nums.computeIfAbsent(g, k -> new ArrayList<>()).add(v);
            } else {
                List<String> vals = choiceValues(answers.path(field.key()));
                if (vals.isEmpty()) continue;
                String g = "answer".equals(dim) ? null : group(i, dim, circleOfDiv, circleName);
                for (String v : vals) {
                    String grp = g == null ? v : g;
                    choices.computeIfAbsent(grp, k -> new LinkedHashMap<>()).merge(v, 1L, Long::sum);
                }
                answered.merge(g == null ? "*" : g, 1L, Long::sum);
            }
        }

        List<FormRow> rows = new ArrayList<>();
        List<String> categories = new ArrayList<>();
        List<FormSeries> series = new ArrayList<>();
        if (field.numeric()) {
            nums.forEach((g, vs) -> rows.add(new FormRow(g, g, round(apply(fn, vs)), vs.size())));
            sortRows(rows, dim);
            categories = rows.stream().map(FormRow::label).toList();
            series.add(new FormSeries(field.label(), rows.stream().map(FormRow::value).toList()));
        } else if ("answer".equals(dim)) {
            List<String> order = new ArrayList<>(field.options());
            choices.keySet().forEach(k -> { if (!order.contains(k)) order.add(k); });
            for (String o : order) {
                long c = choices.getOrDefault(o, Map.of()).getOrDefault(o, 0L);
                if (c > 0 || field.options().contains(o)) rows.add(new FormRow(o, o, (double) c, c));
            }
            categories = rows.stream().map(FormRow::label).toList();
            series.add(new FormSeries(field.label(), rows.stream().map(FormRow::value).toList()));
        } else {
            answered.forEach((g, c) -> rows.add(new FormRow(g, g, (double) c, c)));
            sortRows(rows, dim);
            categories = rows.stream().map(FormRow::label).toList();
            List<String> opts = new ArrayList<>(field.options());
            choices.values().forEach(m -> m.keySet().forEach(k -> { if (!opts.contains(k)) opts.add(k); }));
            for (String o : opts) {
                List<Double> data = new ArrayList<>();
                for (String c : categories) data.add((double) choices.getOrDefault(c, Map.of()).getOrDefault(o, 0L));
                series.add(new FormSeries(o, data));
            }
        }
        return new FormResult(lf.getId(), lf.getName(), field.key(), field.label(), field.type(), field.numeric() ? fn : "count",
                dim, matched, rows, categories, series);
    }

    private Double numeric(Inspection i, Field f, JsonNode schema, JsonNode answers) {
        if (SCORE.equals(f.key())) return i.getScore();
        if (LF_SCORE.equals(f.key())) return i.getLogframeScore() != null ? i.getLogframeScore() : i.getScore();
        if ("score".equals(f.type())) {
            for (ScoringService.IndicatorScore s : scoring.score(schema, answers).indicators())
                if (s.key().equals(f.key())) return s.score() == null ? null : s.score().doubleValue();
            return null;
        }
        JsonNode v = answers.path(f.key());
        if (v.isNumber()) return v.asDouble();
        if (v.isTextual()) {
            try {
                return Double.parseDouble(v.asText().trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static List<String> choiceValues(JsonNode v) {
        List<String> out = new ArrayList<>();
        if (v.isArray()) v.forEach(x -> { if (!x.asText("").isBlank()) out.add(x.asText().trim()); });
        else if (v.isBoolean()) out.add(v.asBoolean() ? "Yes" : "No");
        else if (!v.isMissingNode() && !v.isNull() && !v.asText("").isBlank()) {
            String s = v.asText().trim();
            out.add("true".equalsIgnoreCase(s) ? "Yes" : "false".equalsIgnoreCase(s) ? "No" : s);
        }
        return out;
    }

    private static String group(Inspection i, String dim, Map<Long, Long> circleOfDiv, Map<Long, String> circleName) {
        CampaWork w = i.getWork();
        String v = switch (dim) {
            case "state" -> w != null && w.getStateName() != null ? w.getStateName() : i.getStateName();
            case "division" -> w != null && w.getDivisionName() != null ? w.getDivisionName() : i.getDivisionName();
            case "circle" -> {
                Long c = w == null || w.getDivId() == null ? null : circleOfDiv.get(w.getDivId());
                yield c == null ? "Circle not mapped" : circleName.getOrDefault(c, "Circle " + c);
            }
            case "finYear" -> w != null && w.getFinYear() != null ? w.getFinYear() : i.getFinYear();
            case "activity" -> i.getWorkActivityName() != null ? i.getWorkActivityName() : i.getSiteName();
            case "inspector" -> i.getInspector() == null ? null : i.getInspector().getFullName();
            case "month" -> i.getSubmittedAt() == null ? null : MONTH.format(i.getSubmittedAt());
            case "status" -> i.getStatus().name();
            default -> "All";
        };
        return v == null || v.isBlank() ? "Not specified" : v.trim();
    }

    private static void sortRows(List<FormRow> rows, String dim) {
        if ("finYear".equals(dim) || "month".equals(dim)) rows.sort(Comparator.comparing(FormRow::label));
        else rows.sort(Comparator.comparing((FormRow r) -> r.value() == null ? 0 : -r.value()).thenComparing(FormRow::label));
    }

    private static boolean matches(Inspection i, Query q, Map<Long, Long> circleOfDiv) {
        CampaWork w = i.getWork();
        if (q.stateId() != null && (w == null || !q.stateId().equals(w.getStateId()))) return false;
        if (q.divId() != null && (w == null || !q.divId().equals(w.getDivId()))) return false;
        if (q.circleId() != null && (w == null || w.getDivId() == null || !q.circleId().equals(circleOfDiv.get(w.getDivId()))))
            return false;
        String fy = w != null && w.getFinYear() != null ? w.getFinYear() : i.getFinYear();
        if (notBlank(q.finYear()) && !q.finYear().equals(fy)) return false;
        if (w != null) {
            if (notBlank(q.heading()) && !q.heading().equals(w.getMainName())) return false;
            if (notBlank(q.subActivity()) && !q.subActivity().equals(w.getMajorheadName())) return false;
            if (notBlank(q.workType()) && !q.workType().equals(w.getWorkTypeName())) return false;
        }
        if (q.activities() != null && !q.activities().isEmpty() && !q.activities().contains(i.getWorkActivityName())) return false;
        return true;
    }

    private static boolean visible(AppUser me, Inspection i) {
        CampaWork w = i.getWork();
        if (me.getRole() == Role.STATE_REVIEWER && notBlank(me.getStateName())) {
            String s = w != null && w.getStateName() != null ? w.getStateName() : i.getStateName();
            return s != null && s.trim().equalsIgnoreCase(me.getStateName().trim());
        }
        if (me.getRole() == Role.DFO && notBlank(me.getDivisionName())) {
            String d = w != null && w.getDivisionName() != null ? w.getDivisionName() : i.getDivisionName();
            return d != null && d.trim().equalsIgnoreCase(me.getDivisionName().trim());
        }
        return true;
    }

    private static Set<Inspection.Status> statuses(AppUser me) {
        return me.getRole().isTpme() ? DONE : Set.of(Inspection.Status.APPROVED);
    }

    private static void guard(AppUser me) {
        Role r = me.getRole();
        if (!(r.isTpme() || r == Role.NATIONAL_ADMIN || r == Role.CEO || r == Role.STATE_REVIEWER || r == Role.DFO))
            throw ApiException.forbidden("Not allowed");
    }

    public static double apply(String fn, List<Double> vs) {
        if (vs.isEmpty()) return 0;
        return switch (fn) {
            case "sum" -> vs.stream().mapToDouble(Double::doubleValue).sum();
            case "min" -> vs.stream().mapToDouble(Double::doubleValue).min().orElse(0);
            case "max" -> vs.stream().mapToDouble(Double::doubleValue).max().orElse(0);
            case "count" -> vs.size();
            default -> vs.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        };
    }

    private JsonNode read(String json) {
        try {
            return mapper.readTree(json == null || json.isBlank() ? "{}" : json);
        } catch (Exception e) {
            return mapper.createObjectNode();
        }
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static double round(double d) {
        return Math.round(d * 100) / 100.0;
    }
}
