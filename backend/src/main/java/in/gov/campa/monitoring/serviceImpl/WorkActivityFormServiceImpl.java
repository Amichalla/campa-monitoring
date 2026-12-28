package in.gov.campa.monitoring.serviceImpl;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.CampaActivity;
import in.gov.campa.monitoring.jpa.CampaWork;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.jpa.LogFrame;
import in.gov.campa.monitoring.repository.CampaWorkRepository;
import in.gov.campa.monitoring.repository.InspectionRepository;
import in.gov.campa.monitoring.repository.LogFrameRepository;
import in.gov.campa.monitoring.service.ActivityTreeService;
import in.gov.campa.monitoring.service.InspectionService;
import in.gov.campa.monitoring.service.WorkActivityFormService;

/**
 * Opens a log-frame form for a single APO activity row of a work (e.g. "Watch and Ward"), so every activity of the
 * work is inspected on its own form and the work is complete only when all of them are.
 */
@Service
public class WorkActivityFormServiceImpl implements WorkActivityFormService {

    private final CampaWorkRepository works;
    private final WorkInspectionSupport workSupport;
    private final ActivityTreeService tree;
    private final LogFrameRepository logframes;
    private final InspectionRepository inspections;
    private final InspectionService inspectionService;

    public WorkActivityFormServiceImpl(CampaWorkRepository works, WorkInspectionSupport workSupport, ActivityTreeService tree,
            LogFrameRepository logframes, InspectionRepository inspections, InspectionService inspectionService) {
        this.works = works;
        this.workSupport = workSupport;
        this.tree = tree;
        this.logframes = logframes;
        this.inspections = inspections;
        this.inspectionService = inspectionService;
    }


    @Transactional(readOnly = true)
    @Override
    public List<ActivityForm> list(AppUser me, Long workId) {
        boolean reporting = !me.getRole().isTpme();
        return list(workId).stream().map(f -> !reporting || f.inspectionId() == null || "APPROVED".equals(f.status()) ? f
                : new ActivityForm(f.seq(), f.name(), f.description(), f.campaActivityId(), f.logframeCode(), f.logframeName(),
                        f.hasForm(), null, "IN_PROGRESS", null, null, null)).toList();
    }

    @Transactional(readOnly = true)
    @Override
    public List<ActivityForm> list(Long workId) {
        CampaWork w = works.findById(workId).orElseThrow(() -> ApiException.notFound("APO work"));
        List<CampaActivity> sub = subActivities(w);
        List<Inspection> done = inspections.findByWorkWorkIdOrderByIdDesc(workId);
        JsonNode acts = workSupport.activities(w);
        List<ActivityForm> out = new ArrayList<>();
        for (int k = 0; k < acts.size(); k++) {
            JsonNode a = acts.get(k);
            int seq = k + 1;
            String name = a.path("name").asText("Activity");
            Optional<CampaActivity> c = tree.match(sub, w.getWorkType(), name);
            LogFrame lf = c.map(CampaActivity::getLogframeId).flatMap(logframes::findById).orElse(null);
            Inspection last = done.stream().filter(i -> Objects.equals(i.getWorkActivitySeq(), seq))
                    .max(Comparator.comparing(Inspection::getId)).orElse(null);
            out.add(new ActivityForm(seq, name, a.path("description").asText(""), c.map(CampaActivity::getId).orElse(null),
                    lf == null ? null : lf.getCode(), lf == null ? null : lf.getName(),
                    lf != null && lf.getFormTemplateId() != null,
                    last == null ? null : last.getId(), last == null ? null : last.getStatus().name(),
                    last == null ? null : last.getScore(),
                    last == null || last.getInspector() == null ? null : last.getInspector().getFullName(),
                    last == null || last.getInspector() == null ? null : last.getInspector().getId()));
        }
        return out;
    }

    @Transactional
    @Override
    public Inspection open(AppUser actor, Long workId, int seq, Long assigneeId, LocalDate dueDate) {
        CampaWork w = works.findById(workId).orElseThrow(() -> ApiException.notFound("APO work"));
        JsonNode acts = workSupport.activities(w);
        if (seq < 1 || seq > acts.size()) throw ApiException.badRequest("Unknown activity #" + seq + " for this work");
        Optional<Inspection> existing = existing(workId, seq);
        if (existing.isPresent()) {
            Inspection i = existing.get();
            String who = i.getInspector() == null ? "another inspector" : i.getInspector().getFullName();
            if (assigneeId != null && (i.getInspector() == null || !assigneeId.equals(i.getInspector().getId())))
                throw ApiException.badRequest("Activity #" + seq + " is already inspected/assigned to " + who
                        + " - an activity is inspected only once");
            try {
                return inspectionService.getVisible(actor, i.getId());
            } catch (ApiException e) {
                throw ApiException.forbidden("Activity #" + seq + " is already being inspected by " + who);
            }
        }
        InspectionServiceImpl.requireAssigner(actor);
        AppUser inspector = inspectionService.resolveInspector(actor, assigneeId);
        return create(actor, w, acts, seq, inspector, dueDate, "MANUAL", null);
    }

    @Transactional
    @Override
    public List<Inspection> assignAll(AppUser actor, CampaWork w, AppUser inspector, LocalDate dueDate, String mode, Long seed) {
        JsonNode acts = workSupport.activities(w);
        if (acts.isEmpty()) {
            boolean any = !inspections.findByWorkWorkIdOrderByIdDesc(w.getWorkId()).isEmpty();
            return any ? List.of() : List.of(inspectionService.createForWork(actor, w, inspector, null, dueDate, mode, seed));
        }
        List<Inspection> done = inspections.findByWorkWorkIdOrderByIdDesc(w.getWorkId());
        List<CampaActivity> sub = subActivities(w);
        List<Inspection> out = new ArrayList<>();
        for (int seq = 1; seq <= acts.size(); seq++) {
            int s = seq;
            if (done.stream().anyMatch(i -> Objects.equals(i.getWorkActivitySeq(), s))) continue;
            if (formOf(sub, w, acts.get(seq - 1).path("name").asText("Activity").trim()) == null) continue;
            out.add(create(actor, w, acts, seq, inspector, dueDate, mode, seed));
        }
        return out;
    }

    @Transactional
    @Override
    public List<Inspection> assignAll(AppUser actor, Long workId, Long assigneeId, LocalDate dueDate) {
        InspectionServiceImpl.requireAssigner(actor);
        CampaWork w = works.findById(workId).orElseThrow(() -> ApiException.notFound("APO work"));
        List<Inspection> made = assignAll(actor, w, inspectionService.resolveInspector(actor, assigneeId), dueDate, "MANUAL", null);
        if (made.isEmpty()) throw ApiException.badRequest("Nothing to assign: every activity is already assigned, or "
                + "National has not built the log-frame form for the remaining activities yet");
        return made;
    }

    private Inspection create(AppUser actor, CampaWork w, JsonNode acts, int seq, AppUser inspector, LocalDate dueDate,
            String mode, Long seed) {
        String name = acts.get(seq - 1).path("name").asText("Activity").trim();
        List<CampaActivity> sub = subActivities(w);
        Optional<CampaActivity> c = tree.match(sub, w.getWorkType(), name);
        Long formId = formOf(sub, w, name);
        if (formId == null)
            throw ApiException.badRequest("The log-frame form for \"" + name + "\" has not been built yet. National must "
                    + "build it in the Log Frame Designer before this activity can be inspected.");
        return inspectionService.createForWork(actor, w, inspector, formId, dueDate, mode, seed,
                new InspectionService.ActivityTarget(seq, name, c.map(CampaActivity::getId).orElse(null)));
    }

    /** Form of the log frame National linked to the activity's CAMPA master entry, or null if not built. */
    private Long formOf(List<CampaActivity> sub, CampaWork w, String name) {
        return tree.match(sub, w.getWorkType(), name).map(CampaActivity::getLogframeId).flatMap(logframes::findById)
                .map(LogFrame::getFormTemplateId).orElse(null);
    }

    /** The activity's inspection; a returned one stays the same record (it is corrected and resubmitted). */
    private Optional<Inspection> existing(Long workId, int seq) {
        return inspections.findByWorkWorkIdOrderByIdDesc(workId).stream()
                .filter(i -> Objects.equals(i.getWorkActivitySeq(), seq)).findFirst();
    }

    private List<CampaActivity> subActivities(CampaWork w) {
        return w.getMajorheadId() == null ? List.of() : tree.ofSubActivity(w.getMajorheadId().longValue());
    }
}
