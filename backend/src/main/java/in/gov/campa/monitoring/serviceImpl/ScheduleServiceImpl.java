package in.gov.campa.monitoring.serviceImpl;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.constant.ApoEnums;
import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.dto.ScheduleDto;
import in.gov.campa.monitoring.dto.ScheduleRequest;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.SelectionSchedule;
import in.gov.campa.monitoring.jpa.SelectionScheduleRevision;
import in.gov.campa.monitoring.jpa.apo.ApoPackage;
import in.gov.campa.monitoring.repository.CampaWorkRepository;
import in.gov.campa.monitoring.repository.apo.ApoPackageRepository;
import in.gov.campa.monitoring.repository.SelectionScheduleRepository;
import in.gov.campa.monitoring.repository.SelectionScheduleRevisionRepository;
import in.gov.campa.monitoring.repository.UserRepository;
import in.gov.campa.monitoring.security.MonitoringAccess;
import in.gov.campa.monitoring.service.PackageEventService;
import in.gov.campa.monitoring.service.ScheduleService;

/** National configuration of random-selection dates with full revision history (BRD §4.1). */
@Service
public class ScheduleServiceImpl implements ScheduleService {
    private final SelectionScheduleRepository schedules;
    private final SelectionScheduleRevisionRepository revisions;
    private final UserRepository users;
    private final CampaWorkRepository works;
    private final in.gov.campa.monitoring.serviceImpl.WorkQueryCache workCache;
    private final MonitoringAccess access;
    private final MonitoringMapper mapper;
    private final PackageEventService events;
    private final ApoPackageRepository apoPackages;
    private final in.gov.campa.monitoring.service.AssignmentService assignments;

    public ScheduleServiceImpl(SelectionScheduleRepository schedules, SelectionScheduleRevisionRepository revisions, UserRepository users,
            CampaWorkRepository works, MonitoringAccess access, MonitoringMapper mapper, PackageEventService events,
            in.gov.campa.monitoring.serviceImpl.WorkQueryCache workCache, ApoPackageRepository apoPackages,
            in.gov.campa.monitoring.service.AssignmentService assignments) {
        this.assignments = assignments;
        this.apoPackages = apoPackages;
        this.workCache = workCache;
        this.schedules = schedules;
        this.revisions = revisions;
        this.users = users;
        this.works = works;
        this.access = access;
        this.mapper = mapper;
        this.events = events;
    }

    @Transactional(readOnly = true)
    @Override
    public List<ScheduleDto> list(AppUser actor) {
        access.requireNationalOrState(actor);
        List<SelectionSchedule> all = actor.getRole() == Role.STATE_REVIEWER
                ? schedules.findByStateNameIgnoreCaseOrderByCycleDescPackageNoAsc(String.valueOf(actor.getStateName()))
                : schedules.findAllByOrderByCycleDescStateNameAscPackageNoAsc();
        return all.stream()
                .map(s -> mapper.schedule(s, entityName(s.getEntityUserId()), revisions.findByScheduleIdOrderByChangedAtDesc(s.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    @Override
    public ScheduleDto get(AppUser actor, Long id) {
        SelectionSchedule s = load(id);
        access.requireNationalOrState(actor, s.getStateName());
        return mapper.schedule(s, entityName(s.getEntityUserId()), revisions.findByScheduleIdOrderByChangedAtDesc(id));
    }

    @Transactional
    @Override
    public ScheduleDto create(AppUser actor, ScheduleRequest r) {
        access.requireNationalOrState(actor);
        Scope sc = scope(r);
        schedules.findByStateIdAndPackageNoAndCycle(r.stateId(), sc.packageNo(), sc.cycle()).ifPresent(x -> {
            throw ApiException.badRequest("A selection date already exists for this State/UT, package and cycle - revise it instead");
        });
        if (r.selectionDate().isBefore(LocalDate.now())) throw ApiException.badRequest("Selection date cannot be in the past");
        SelectionSchedule s = new SelectionSchedule();
        s.setStateId(r.stateId());
        s.setPackageNo(sc.packageNo());
        s.setCycle(sc.cycle());
        s.setSelectionDate(r.selectionDate());
        s.setOriginalDate(r.selectionDate());
        s.setCreatedByName(actor.getFullName());
        applyScope(actor, s, r, sc);
        s = schedules.save(s);
        events.record(null, s.getId(), "SCHEDULE_CREATED", describe(s), actor);
        return mapper.schedule(s, entityName(s.getEntityUserId()), List.of());
    }

    @Transactional
    @Override
    public ScheduleDto revise(AppUser actor, Long id, ScheduleRequest r) {
        SelectionSchedule s = load(id);
        access.requireNationalOrState(actor, s.getStateName());
        if (s.getStatus() == SelectionSchedule.Status.EXECUTED)
            throw ApiException.badRequest("Selection has already been executed and locked - it cannot be changed");
        Scope sc = scope(r);
        if (!sc.packageNo().equals(s.getPackageNo()) || !sc.cycle().equals(s.getCycle())) {
            schedules.findByStateIdAndPackageNoAndCycle(s.getStateId(), sc.packageNo(), sc.cycle()).filter(x -> !x.getId().equals(id))
                    .ifPresent(x -> {
                        throw ApiException.badRequest("Another selection schedule already exists for this State/UT, package and cycle");
                    });
            s.setPackageNo(sc.packageNo());
            s.setCycle(sc.cycle());
        }
        boolean dateChanged = !Objects.equals(s.getSelectionDate(), r.selectionDate());
        if (dateChanged) {
            if (r.reason() == null || r.reason().trim().length() < 5)
                throw ApiException.badRequest("Reason for changing the selection date is mandatory");
            if (r.selectionDate().isBefore(LocalDate.now())) throw ApiException.badRequest("Selection date cannot be in the past");
            SelectionScheduleRevision rev = new SelectionScheduleRevision();
            rev.setScheduleId(s.getId());
            rev.setPreviousDate(s.getSelectionDate());
            rev.setRevisedDate(r.selectionDate());
            rev.setReason(r.reason().trim());
            rev.setChangedByName(actor.getFullName());
            revisions.save(rev);
            s.setSelectionDate(r.selectionDate());
            s.setRevisionCount(s.getRevisionCount() + 1);
        }
        applyScope(actor, s, r, sc);
        s.setStatus(SelectionSchedule.Status.SCHEDULED);
        s.setUpdatedAt(java.time.Instant.now());
        events.record(null, s.getId(), dateChanged ? "SCHEDULE_REVISED" : "SCHEDULE_UPDATED",
                describe(s) + (dateChanged ? " | reason: " + r.reason().trim() : ""), actor);
        return mapper.schedule(s, entityName(s.getEntityUserId()), revisions.findByScheduleIdOrderByChangedAtDesc(id));
    }

    @Transactional
    @Override
    public void delete(AppUser actor, Long id) {
        SelectionSchedule s = load(id);
        access.requireNationalOrState(actor, s.getStateName());
        if (s.getStatus() == SelectionSchedule.Status.EXECUTED) throw ApiException.badRequest("Executed selections cannot be deleted");
        events.record(null, id, "SCHEDULE_DELETED", describe(s), actor);
        schedules.delete(s);
    }

    @Override
    public SelectionSchedule load(Long id) {
        return schedules.findById(id).orElseThrow(() -> ApiException.notFound("Selection schedule"));
    }

    /** Package number + cycle of the schedule: from the generated APO package, or as entered for legacy schedules. */
    record Scope(Integer packageNo, String cycle, ApoPackage apo) {}

    private Scope scope(ScheduleRequest r) {
        if (r.apoPackageId() != null) {
            ApoPackage ap = apoPackages.findById(r.apoPackageId()).orElseThrow(() -> ApiException.notFound("APO package"));
            if (!ap.getStateId().equals(r.stateId())) throw ApiException.badRequest("The selected APO package belongs to another State/UT");
            if (ap.getStatus() != ApoEnums.PackageStatus.COMPLETED)
                throw ApiException.badRequest("The selected APO package is not generated completely yet");
            if (ap.getActivityCount() == 0) throw ApiException.badRequest("The selected APO package has no activities");
            return new Scope(ap.getPackageType() == ApoEnums.PackageType.PACKAGE_1 ? 1 : 2, ap.getReferenceFinancialYear(), ap);
        }
        if (r.packageNo() == null || r.cycle() == null || r.cycle().isBlank())
            throw ApiException.badRequest("Select a generated APO package");
        return new Scope(r.packageNo(), r.cycle().trim(), null);
    }

    private void applyScope(AppUser actor, SelectionSchedule s, ScheduleRequest r, Scope sc) {
        String stateName = r.stateName();
        if (stateName == null || stateName.isBlank()) {
            stateName = workCache.<List<Object[]>>get("stateCounts", works::stateCounts).stream().filter(o -> r.stateId().equals(o[0])).map(o -> (String) o[1]).findFirst()
                    .orElse(null);
        }
        if (stateName == null) stateName = in.gov.campa.monitoring.serviceImpl.apo.ApoStates.name(r.stateId());
        access.requireNationalOrState(actor, stateName);
        s.setStateName(stateName);
        Long entityUserId = r.entityUserId();
        // Stage 4: the package goes to the Monitoring Entity holding an ACTIVE contract for this State/UT and package.
        in.gov.campa.monitoring.jpa.EntityAssignment active = assignments.activeFor(stateName, sc.packageNo(), sc.cycle());
        if (entityUserId == null && active != null) entityUserId = active.getFacilitatorUserId();
        if (entityUserId != null) {
            AppUser e = users.findById(entityUserId).orElseThrow(() -> ApiException.notFound("TPM&E entity"));
            if (e.getRole() != Role.FACILITATOR) throw ApiException.badRequest("Selected user is not a TPM&E entity (facilitator)");
            if (actor.getRole() == Role.STATE_REVIEWER && (active == null || !entityUserId.equals(active.getFacilitatorUserId())))
                throw ApiException.badRequest("Select the Monitoring Entity holding an active contract for "
                        + MonitoringMapper.packageLabel(sc.packageNo()) + " in " + stateName);
        }
        s.setEntityUserId(entityUserId);
        s.setLogframeCodes(r.logframeCodes() == null ? null
                : String.join(",", r.logframeCodes().stream().map(String::trim).filter(x -> !x.isEmpty()).distinct().toList()));
        if (sc.apo() != null) {
            s.setApoPackageId(sc.apo().getId());
            s.setApoPackageName(sc.apo().getPackageName() + " (" + sc.apo().getActivityCount() + " activities)");
            s.setSamplePercent(100);
        } else {
            s.setApoPackageId(null);
            s.setApoPackageName(null);
            if (r.samplePercent() != null) s.setSamplePercent(r.samplePercent());
        }
    }

    private String describe(SelectionSchedule s) {
        return s.getStateName() + " / " + MonitoringMapper.packageLabel(s.getPackageNo()) + " / " + s.getCycle() + " on "
                + s.getSelectionDate() + (s.getApoPackageId() != null ? " (APO package #" + s.getApoPackageId() + ")"
                        : " (" + s.getSamplePercent() + "% per activity)");
    }

    private String entityName(Long id) {
        return id == null ? null : users.findById(id).map(AppUser::getFullName).orElse(null);
    }
}
