package in.gov.campa.monitoring.serviceImpl;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.CampaWork;
import in.gov.campa.monitoring.jpa.FormTemplate;
import in.gov.campa.monitoring.jpa.Inspection.Status;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.repository.ActivityRepository;
import in.gov.campa.monitoring.repository.CampaWorkRepository;
import in.gov.campa.monitoring.repository.FormTemplateRepository;
import in.gov.campa.monitoring.repository.InspectionRepository;
import in.gov.campa.monitoring.repository.LogFrameRepository;
import in.gov.campa.monitoring.service.ActivityTreeService;
import in.gov.campa.monitoring.service.AiService;
import in.gov.campa.monitoring.service.DeviceService;
import in.gov.campa.monitoring.service.FormService;
import in.gov.campa.monitoring.service.InspectionService;
import in.gov.campa.monitoring.service.NotificationService;
import in.gov.campa.monitoring.service.ScoringService;
import in.gov.campa.monitoring.service.UserService;
import in.gov.campa.monitoring.validation.FieldMath;

@Service
public class InspectionServiceImpl implements InspectionService {
    private final InspectionRepository inspections;
    private final ActivityRepository activities;
    private final FormTemplateRepository forms;
    private final FormService formService;
    private final UserService users;
    private final ScoringService scoring;
    private final AiService ai;
    private final NotificationService notifications;
    @org.springframework.beans.factory.annotation.Autowired @org.springframework.context.annotation.Lazy
    private in.gov.campa.monitoring.service.PortalNotifier notifier;
    @org.springframework.beans.factory.annotation.Autowired @org.springframework.context.annotation.Lazy
    private in.gov.campa.monitoring.service.FieldSessionService fieldSessions;
    private final ObjectMapper mapper;
    private final CampaWorkRepository works;
    private final WorkInspectionSupport workSupport;
    private final DeviceService devices;
    private final ActivityTreeService tree;
    private final LogFrameRepository logframes;

    public InspectionServiceImpl(InspectionRepository inspections, ActivityRepository activities,
            FormTemplateRepository forms, FormService formService, UserService users, ScoringService scoring,
            AiService ai, NotificationService notifications, ObjectMapper mapper, CampaWorkRepository works,
            WorkInspectionSupport workSupport, DeviceService devices, ActivityTreeService tree,
            LogFrameRepository logframes) {
        this.tree = tree;
        this.logframes = logframes;
        this.devices = devices;
        this.works = works;
        this.workSupport = workSupport;
        this.inspections = inspections;
        this.activities = activities;
        this.forms = forms;
        this.formService = formService;
        this.users = users;
        this.scoring = scoring;
        this.ai = ai;
        this.notifications = notifications;
        this.mapper = mapper;
    }

    @Override
    public Specification<Inspection> scope(AppUser u, Filter f) {
        return (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            var approved = cb.equal(root.get("status"), Status.APPROVED);
            switch (u.getRole()) {
                case NATIONAL_ADMIN, CEO -> p.add(approved);
                case FACILITATOR -> p.add(cb.equal(root.get("facilitator").get("id"), u.getId()));
                case TEAM_LEAD -> p.add(cb.or(cb.equal(root.get("teamLead").get("id"), u.getId()),
                        cb.equal(root.get("inspector").get("id"), u.getId())));
                case GROUND_WORKER -> p.add(cb.equal(root.get("inspector").get("id"), u.getId()));
                case STATE_REVIEWER -> p.add(cb.and(approved, cb.equal(cb.lower(root.get("stateName")), lower(u.getStateName()))));
                case DFO -> p.add(cb.and(approved, cb.equal(cb.lower(root.get("divisionName")), lower(u.getDivisionName()))));
                default -> p.add(cb.disjunction());
            }
            if (f != null) {
                if (f.status() != null) p.add(cb.equal(root.get("status"), f.status()));
                if (f.activityId() != null) p.add(cb.equal(root.get("activity").get("id"), f.activityId()));
                if (f.stateName() != null && !f.stateName().isBlank())
                    p.add(cb.equal(cb.lower(root.get("stateName")), lower(f.stateName())));
                if (f.q() != null && !f.q().isBlank()) {
                    String like = "%" + f.q().toLowerCase() + "%";
                    p.add(cb.or(cb.like(cb.lower(root.get("siteName")), like),
                            cb.like(cb.lower(root.get("divisionName")), like)));
                }
            }
            return cb.and(p.toArray(Predicate[]::new));
        };
    }

    @Transactional(readOnly = true)
    @Override
    public List<Inspection> list(AppUser u, Filter f) {
        return inspections.findAll(scope(u, f), Sort.by(Sort.Direction.DESC, "updatedAt"));
    }

    @Transactional
    @Override
    public Inspection getVisible(AppUser u, Long id) {
        Inspection i = inspections.findById(id).orElseThrow(() -> ApiException.notFound("Inspection"));
        if (inspections.count(scope(u, null).and((r, q, cb) -> cb.equal(r.get("id"), id))) == 0)
            throw ApiException.forbidden("You cannot view this inspection");
        bindMappedForm(i);
        return i;
    }

    /**
     * Package forms follow National's activity -> log-frame mapping: a form still untouched (ASSIGNED) switches to the
     * currently mapped log-frame form; one already being filled only picks it up if it had no form at all.
     */
    private void bindMappedForm(Inspection i) {
        if (i.getCampaActivityId() == null || !"TPME_PACKAGE".equals(i.getAssignmentMode())) return;
        boolean fresh = i.getStatus() == Status.ASSIGNED;
        if (!fresh && (i.getForm() != null || !List.of(Status.DRAFT, Status.RETURNED).contains(i.getStatus()))) return;
        Long lf = tree.effectiveLogframes().get(i.getCampaActivityId());
        if (lf == null) return;
        logframes.findById(lf)
                .map(l -> l.getFormTemplateId()).filter(id -> i.getForm() == null || !id.equals(i.getForm().getId()))
                .flatMap(forms::findById).ifPresent(i::setForm);
    }

    @Transactional
    @Override
    public Inspection create(AppUser actor, CreateRequest r) {
        requireAssigner(actor);
        if (r.workId() != null) {
            CampaWork w = works.findById(r.workId()).orElseThrow(() -> ApiException.notFound("APO work"));
            return createForWork(actor, w, resolveInspector(actor, r.assigneeId()), null, r.dueDate(), "MANUAL", null);
        }
        if (r.activityId() == null) throw ApiException.badRequest("Select an activity or an APO work");
        var activity = activities.findById(r.activityId()).orElseThrow(() -> ApiException.notFound("Activity"));
        // The form is always the one built for the activity; users do not pick it.
        FormTemplate form = forms.findByCurrentTrueAndPublishedTrueAndActivityIdOrderByNameAsc(activity.getId()).stream()
                        .findFirst().orElseGet(() -> formService.generateForActivity(null, activity.getId()));
        if (r.siteName() == null || r.siteName().isBlank()) throw ApiException.badRequest("Site name is required");

        AppUser inspector = resolveInspector(actor, r.assigneeId());
        Inspection i = new Inspection();
        i.setActivity(activity);
        i.setForm(form);
        i.setSiteName(r.siteName().trim());
        i.setStateName(r.stateName());
        i.setDivisionName(r.divisionName());
        i.setFinYear(r.finYear());
        i.setDueDate(r.dueDate());
        i.setInspector(inspector);
        i.setAssignedBy(actor);
        i.setAssignmentMode("MANUAL");
        applyHierarchy(i, actor, inspector);
        ObjectNode answers = mapper.createObjectNode();
        answers.put("site_name", i.getSiteName());
        if (r.stateName() != null) answers.put("state", r.stateName());
        if (r.divisionName() != null) answers.put("division", r.divisionName());
        i.setAnswersJson(answers.toString());
        i = inspections.save(i);
        if (inspector != actor) {
            notifications.notifyUser(inspector, "New site inspection assigned",
                    activity.getName() + " - " + i.getSiteName() + (r.dueDate() == null ? "" : " (due " + r.dueDate() + ")"),
                    "/inspections/" + i.getId());
        }
        return i;
    }

    /**
     * Facilitators assign (manually or by random draw) to their team leads and ground workers; a team lead assigns to
     * own ground workers or takes an activity personally. National builds the forms but does not assign.
     */
    public static void requireAssigner(AppUser actor) {
        if (actor.getRole() != Role.FACILITATOR && actor.getRole() != Role.TEAM_LEAD)
            throw ApiException.forbidden("Only facilitators and team leads assign site inspections");
    }

    @Override
    public AppUser resolveInspector(AppUser actor, Long assigneeId) {
        if (actor.getRole() == Role.FACILITATOR && (assigneeId == null || assigneeId.equals(actor.getId())))
            throw ApiException.badRequest("Choose a team lead or field enumerator - the facilitator assigns, not inspects");
        if (assigneeId == null || assigneeId.equals(actor.getId())) return actor;
        AppUser inspector = users.get(assigneeId);
        boolean allowed = switch (actor.getRole()) {
            case FACILITATOR -> inspector.getFacilitator() != null
                    && inspector.getFacilitator().getId().equals(actor.getId());
            case TEAM_LEAD -> inspector.getTeamLead() != null && inspector.getTeamLead().getId().equals(actor.getId());
            default -> false;
        };
        if (!allowed || !inspector.isActive()) throw ApiException.forbidden("You can only assign inspections to your own active team");
        return inspector;
    }

    private void applyHierarchy(Inspection i, AppUser actor, AppUser inspector) {
        i.setInspector(inspector);
        i.setAssignedBy(actor);
        i.setStatus(inspector.getId().equals(actor.getId()) ? Status.DRAFT : Status.ASSIGNED);
        switch (inspector.getRole()) {
            case GROUND_WORKER -> {
                i.setTeamLead(inspector.getTeamLead());
                i.setFacilitator(inspector.getFacilitator());
            }
            case TEAM_LEAD -> {
                i.setTeamLead(inspector);
                i.setFacilitator(inspector.getFacilitator());
            }
            case FACILITATOR -> i.setFacilitator(inspector);
            default -> { }
        }
    }

    @Transactional
    @Override
    public Inspection createForWork(AppUser actor, CampaWork w, AppUser inspector, Long formId, LocalDate dueDate,
            String mode, Long seed) {
        return createForWork(actor, w, inspector, formId, dueDate, mode, seed, null);
    }


    @Transactional
    @Override
    public Inspection createForWork(AppUser actor, CampaWork w, AppUser inspector, Long formId, LocalDate dueDate,
            String mode, Long seed, ActivityTarget target) {
        var activity = workSupport.activityFor(w);
        FormTemplate form = formId != null ? formService.get(formId)
                : forms.findByCurrentTrueAndPublishedTrueAndActivityIdOrderByNameAsc(activity.getId()).stream()
                        .findFirst().orElseGet(() -> formService.generateForActivity(null, activity.getId()));
        Inspection i = new Inspection();
        i.setWork(w);
        i.setWorkWeight(WorkInspectionSupport.weight(w));
        i.setAssignmentMode(mode);
        i.setAssignmentSeed(seed);
        i.setActivity(activity);
        i.setForm(form);
        i.setSiteName(WorkInspectionSupport.siteName(w) + (target == null ? "" : " / " + target.name()));
        Integer only = target == null || target.seq() <= 0 ? null : target.seq();
        if (target != null) {
            i.setWorkActivitySeq(only);
            i.setWorkActivityName(target.name());
            i.setCampaActivityId(target.campaActivityId());
        }
        ObjectNode answers = workSupport.prefill(w, only);
        i.setStateName(answers.path("state").asText(null));
        i.setDivisionName(w.getDivisionName());
        i.setFinYear(w.getFinYear());
        i.setDueDate(dueDate);
        applyHierarchy(i, actor, inspector);
        i.setAnswersJson(answers.toString());
        i = inspections.save(i);
        if (!inspector.getId().equals(actor.getId())) {
            notifications.notifyUser(inspector, ("RANDOM".equals(mode) ? "Randomly assigned" : "New") + " APO work inspection",
                    w.getWorkCode() + " - " + w.getMajorheadName() + ", " + w.getDivisionName()
                            + (dueDate == null ? "" : " (due " + dueDate + ")"),
                    "/inspections/" + i.getId());
        }
        return i;
    }

    @Override
    public JsonNode schemaOf(Inspection i) {
        return workSupport.schemaFor(i);
    }

    @Transactional
    @Override
    public Inspection saveAnswers(AppUser actor, Long id, JsonNode answers, String deviceUuid, String userAgent) {
        DeviceServiceImpl.require(deviceUuid);
        Inspection i = applyDraft(actor, id, answers);
        devices.record(actor, i, deviceUuid, userAgent, false);
        return i;
    }

    private Inspection applyDraft(AppUser actor, Long id, JsonNode answers) {
        Inspection i = getVisible(actor, id);
        requireInspector(actor, i);
        if (!List.of(Status.ASSIGNED, Status.DRAFT, Status.RETURNED).contains(i.getStatus()))
            throw ApiException.badRequest("Inspection is already " + i.getStatus());
        applyAnswers(i, answers);
        if (i.getStatus() == Status.ASSIGNED) i.setStatus(Status.DRAFT);
        return i;
    }

    @Transactional
    @Override
    public Inspection submit(AppUser actor, Long id, JsonNode answers, String deviceUuid, String userAgent) {
        DeviceServiceImpl.require(deviceUuid);
        Inspection i = applyDraft(actor, id, answers);
        if (i.getForm() == null && i.getWork() == null)
            throw ApiException.badRequest("No log-frame form is mapped to this activity yet - National must map it in Activity Form Mapping");
        JsonNode schema = workSupport.schemaFor(i);
        JsonNode a = parse(i.getAnswersJson());
        if (a instanceof ObjectNode on) {
            FieldMath.recompute(schema, on);
            i.setAnswersJson(on.toString());
        }
        List<String> missing = FieldMath.missing(schema, a);
        if (!missing.isEmpty())
            throw ApiException.badRequest("Please fill required fields: " + String.join(", ", missing.subList(0, Math.min(6, missing.size())))
                    + (missing.size() > 6 ? " ..." : ""));
        ScoringService.Result result = applyScore(i, schema, a);
        i.setStatus(Status.SUBMITTED);
        i.setSubmittedAt(Instant.now());
        i.setReviewComment(null);
        devices.record(actor, i, deviceUuid, userAgent, true);
        AppUser reviewer = approver(i);
        if (reviewer != null) notifier.formSubmitted(reviewer, formRef(i),
                actor.getFullName() + " submitted " + i.getSiteName() + " (score " + (i.getScore() == null ? "-" : i.getScore()) + "/5)",
                "/inspections/" + i.getId());
        fieldSessions.countSubmission(actor);
        return i;
    }

    /**
     * The one person who approves an inspection: the team lead for a ground worker's activity, the facilitator for an
     * activity the team lead (or a ground worker without a team lead) inspected. State/UT and DFO have no approval role.
     */
    /** Reference shown in notifications and the WhatsApp templates. */
    static String formRef(Inspection i) {
        return String.format("FRM-%06d", i.getId());
    }

    public static AppUser approver(Inspection i) {
        AppUser insp = i.getInspector();
        AppUser tl = i.getTeamLead();
        if (insp != null && insp.getRole() == Role.GROUND_WORKER && tl != null && !tl.getId().equals(insp.getId())) return tl;
        return i.getFacilitator();
    }

    public static boolean canApprove(AppUser actor, Inspection i) {
        AppUser a = approver(i);
        return a != null && a.getId().equals(actor.getId())
                && List.of(Status.SUBMITTED, Status.VERIFIED).contains(i.getStatus());
    }

    @Transactional
    @Override
    public Inspection review(AppUser actor, Long id, String action, String comment) {
        Inspection i = getVisible(actor, id);
        AppUser approver = approver(i);
        boolean mine = approver != null && approver.getId().equals(actor.getId());
        if (!mine) throw ApiException.forbidden(approver == null ? "No approver is set for this inspection"
                : "Only " + approver.getFullName() + " (" + approver.getRole().getLabel() + ") can approve or return this inspection");
        if (!List.of(Status.SUBMITTED, Status.VERIFIED).contains(i.getStatus()))
            throw ApiException.badRequest("Only a submitted inspection can be approved or returned");
        switch (action == null ? "" : action.toUpperCase()) {
            case "APPROVE", "VERIFY" -> {
                i.setStatus(Status.APPROVED);
                i.setApprovedAt(Instant.now());
                notifier.formApproved(i.getInspector(), i.getFacilitator(), formRef(i), i.getSiteName() + " was approved by "
                        + actor.getFullName() + " and is now visible to National, CEO, State/UT and DFO", "/inspections/" + i.getId());
            }
            case "RETURN" -> {
                if (comment == null || comment.isBlank()) throw ApiException.badRequest("Comment is required when returning");
                i.setStatus(Status.RETURNED);
                notifier.formReturned(i.getInspector(), formRef(i), i.getSiteName() + ": " + comment, "/inspections/" + i.getId());
            }
            default -> throw ApiException.badRequest("Unknown action");
        }
        if (comment != null && !comment.isBlank()) i.setReviewComment(comment);
        i.setUpdatedAt(Instant.now());
        return i;
    }

    @Transactional
    @Override
    public Inspection regenerateSummary(AppUser actor, Long id) {
        Inspection i = getVisible(actor, id);
        applyScore(i, workSupport.schemaFor(i), parse(i.getAnswersJson()));
        return i;
    }

    /** Log-frame score for all inspections; APO works additionally get the weighted composite. */
    private ScoringService.Result applyScore(Inspection i, JsonNode schema, JsonNode a) {
        ScoringService.Result result = scoring.score(schema, a);
        i.setScoreBreakdownJson(mapper.valueToTree(result).toString());
        if (i.getWork() != null) {
            var c = workSupport.composite(i.getWork(), result, a);
            i.setLogframeScore(c.components().get("logframe"));
            i.setCompositeJson(mapper.valueToTree(c).toString());
            i.setWorkWeight(c.workWeight());
            i.setScore(c.composite());
            i.setGrade(c.grade());
            String summary = ai.inspectionSummary(i, schema, a, result);
            if (summary != null && c.composite() != null) {
                summary = summary.replaceFirst("scored ([\\d.]+)/5 - [^\\n]*? across",
                        java.util.regex.Matcher.quoteReplacement("scored " + c.composite() + "/5 - " + c.grade()
                                + " (composite; log-frame indicator average ") + "$1/5) across");
            }
            StringBuilder sb = new StringBuilder(summary == null ? "" : summary);
            sb.append("\n\nComposite score ").append(c.composite() == null ? "-" : c.composite()).append("/5 (")
                    .append(c.grade() == null ? "n/a" : c.grade()).append("): log-frame ").append(nv(c.components().get("logframe")))
                    .append(", ground verification ").append(nv(c.components().get("verification")))
                    .append(", quality ").append(nv(c.components().get("quality")))
                    .append(", reported physical ").append(nv(c.components().get("physical")))
                    .append(", fund utilisation ").append(nv(c.components().get("financial"))).append(".");
            if (!c.flags().isEmpty()) sb.append("\nRed flags: ").append(String.join("; ", c.flags())).append(".");
            i.setAiSummary(sb.toString().trim());
        } else {
            i.setLogframeScore(result.average());
            i.setScore(result.average());
            i.setGrade(result.grade());
            i.setAiSummary(ai.inspectionSummary(i, schema, a, result));
        }
        return result;
    }

    private static String nv(Double d) {
        return d == null ? "-" : String.valueOf(d);
    }

    private void applyAnswers(Inspection i, JsonNode answers) {
        if (answers == null || !answers.isObject()) return;
        i.setAnswersJson(answers.toString());
        if (answers.hasNonNull("site_name") && !answers.get("site_name").asText().isBlank())
            i.setSiteName(answers.get("site_name").asText());
        if (answers.hasNonNull("state")) i.setStateName(answers.get("state").asText());
        if (answers.hasNonNull("division")) i.setDivisionName(answers.get("division").asText());
        JsonNode gps = answers.path("gps");
        if (gps.hasNonNull("lat")) {
            i.setLatitude(gps.get("lat").asDouble());
            i.setLongitude(gps.path("lng").asDouble());
        }
        i.setPhotoCount(countPhotos(answers));
        i.setUpdatedAt(Instant.now());
    }

    private int countPhotos(JsonNode answers) {
        List<Long> ids = new ArrayList<>();
        FieldMath.collectFileIds(answers, ids);
        return ids.size();
    }

    private void requireInspector(AppUser actor, Inspection i) {
        if (i.getInspector() == null || !i.getInspector().getId().equals(actor.getId()))
            throw ApiException.forbidden("Only the assigned inspector can edit this inspection");
    }

    private JsonNode parse(String json) {
        try {
            return mapper.readTree(json == null ? "{}" : json);
        } catch (Exception e) {
            return mapper.createObjectNode();
        }
    }

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase();
    }
}
