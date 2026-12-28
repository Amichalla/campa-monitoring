package in.gov.campa.monitoring.service;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.constant.PackageStatus;
import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.dto.AssignmentDtos.ActionResult;
import in.gov.campa.monitoring.dto.AssignmentDtos.ActivationRequest;
import in.gov.campa.monitoring.dto.AssignmentDtos.AssignmentRequest;
import in.gov.campa.monitoring.dto.AssignmentDtos.AssignmentView;
import in.gov.campa.monitoring.dto.AssignmentDtos.CloseRequest;
import in.gov.campa.monitoring.dto.AssignmentDtos.DisableRequest;
import in.gov.campa.monitoring.dto.AssignmentDtos.ExtendRequest;
import in.gov.campa.monitoring.dto.AssignmentDtos.FacilitatorRequest;
import in.gov.campa.monitoring.dto.AssignmentDtos.FacilitatorView;
import in.gov.campa.monitoring.dto.AssignmentDtos.PackageAllocationRequest;
import in.gov.campa.monitoring.dto.AssignmentDtos.ReplaceFacilitatorRequest;
import in.gov.campa.monitoring.dto.AssignmentDtos.RestoreRequest;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.EntityAssignment;
import in.gov.campa.monitoring.jpa.EntityAssignment.Status;
import in.gov.campa.monitoring.jpa.MonitoringEntity;
import in.gov.campa.monitoring.jpa.MonitoringPackage;
import in.gov.campa.monitoring.repository.EntityAssignmentRepository;
import in.gov.campa.monitoring.repository.InspectionRepository;
import in.gov.campa.monitoring.repository.MonitoringEntityRepository;
import in.gov.campa.monitoring.repository.MonitoringPackageRepository;
import in.gov.campa.monitoring.repository.SelectionScheduleRepository;
import in.gov.campa.monitoring.repository.UserRepository;
import in.gov.campa.monitoring.serviceImpl.apo.ApoStates;

/**
 * State/UT contracting, package allocation, assignment activation and access management (Stages 2, 3, 4, 9 and 10).
 * Every action is written to the audit trail and visible to the National Authority.
 */
@Service
public class AssignmentService {
    private static final Logger log = LoggerFactory.getLogger(AssignmentService.class);
    /** Contract expiry reminders: one month, 15 days and 5 days before the end date. */
    static final int[] REMINDER_DAYS = { 30, 15, 5 };
    private static final Set<Status> OPEN = EnumSet.of(Status.DRAFT, Status.ACTIVE, Status.SUSPENDED, Status.DISABLED);

    private final EntityAssignmentRepository assignments;
    private final MonitoringEntityRepository entities;
    private final UserRepository users;
    private final MonitoringPackageRepository packages;
    private final SelectionScheduleRepository schedules;
    private final InspectionRepository inspections;
    private final PasswordEncoder encoder;
    private final AuditService audit;
    private final PortalNotifier notifier;
    private final MessagingService messaging;
    private final SecureRandom random = new SecureRandom();

    public AssignmentService(EntityAssignmentRepository assignments, MonitoringEntityRepository entities, UserRepository users,
            MonitoringPackageRepository packages, SelectionScheduleRepository schedules, InspectionRepository inspections,
            PasswordEncoder encoder, AuditService audit, @Lazy PortalNotifier notifier, MessagingService messaging) {
        this.assignments = assignments;
        this.entities = entities;
        this.users = users;
        this.packages = packages;
        this.schedules = schedules;
        this.inspections = inspections;
        this.encoder = encoder;
        this.audit = audit;
        this.notifier = notifier;
        this.messaging = messaging;
    }

    // ------------------------------------------------------------------ queries

    @Transactional(readOnly = true)
    public List<AssignmentView> list(AppUser actor) {
        List<EntityAssignment> list;
        if (actor.getRole().isNational()) list = assignments.findAllByOrderByUpdatedAtDesc();
        else if (actor.getRole() == Role.STATE_REVIEWER)
            list = actor.getStateName() == null ? List.of() : assignments.findByStateNameIgnoreCaseOrderByUpdatedAtDesc(actor.getStateName());
        else if (actor.getRole() == Role.FACILITATOR) list = assignments.findByFacilitatorUserId(actor.getId());
        else throw ApiException.forbidden("You cannot view Monitoring Entity assignments");
        return list.stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public AssignmentView get(AppUser actor, Long id) {
        EntityAssignment a = load(id);
        requireView(actor, a);
        return view(a);
    }

    /** Dropdown data for the contract form. */
    @Transactional(readOnly = true)
    public Map<String, Object> options(AppUser actor) {
        if (!actor.getRole().isNational() && actor.getRole() != Role.STATE_REVIEWER)
            throw ApiException.forbidden("Only National and State/UT Authorities can record contracts");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("entities", entities.findAllByOrderByNameAsc().stream().filter(e -> e.getStatus() == MonitoringEntity.Status.ENABLED)
                .map(e -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", e.getId());
                    m.put("name", e.getName());
                    m.put("entityType", e.getEntityType());
                    m.put("contactPerson", e.getContactPerson());
                    m.put("email", e.getEmail());
                    m.put("mobile", e.getMobile());
                    m.put("address", e.getAddress());
                    return m;
                }).toList());
        out.put("states", ApoStates.all().entrySet().stream()
                .filter(s -> actor.getRole().isNational() || s.getValue().equalsIgnoreCase(String.valueOf(actor.getStateName())))
                .map(s -> Map.of("id", s.getKey(), "name", s.getValue())).toList());
        out.put("minMonitoringPercent", EntityAssignment.MIN_MONITORING_PERCENT);
        out.put("tenureYears", EntityAssignment.DEFAULT_TENURE_YEARS);
        out.put("emailEnabled", messaging.emailEnabled());
        out.put("whatsappEnabled", messaging.whatsappEnabled());
        return out;
    }

    /** Monitoring percentage the State/UT decided for its contracts (used as the randomisation default). */
    @Transactional(readOnly = true)
    public Integer monitoringPercentFor(String stateName) {
        if (stateName == null) return null;
        return assignments.findByStateNameIgnoreCaseOrderByUpdatedAtDesc(stateName).stream().filter(a -> OPEN.contains(a.getStatus()))
                .map(EntityAssignment::getMonitoringPercent).max(Integer::compareTo).orElse(null);
    }

    /** The active assignment holding a package of a State/UT, if the State allocated it. */
    @Transactional(readOnly = true)
    public EntityAssignment activeFor(String stateName, int packageNo, String cycle) {
        if (stateName == null) return null;
        return assignments.findByStateNameIgnoreCaseOrderByUpdatedAtDesc(stateName).stream()
                .filter(a -> a.getStatus() == Status.ACTIVE && packageNos(a).contains(packageNo))
                .filter(a -> a.getCycle() == null || cycle == null || a.getCycle().equals(cycle)).findFirst().orElse(null);
    }

    @Transactional(readOnly = true)
    public EntityAssignment activeForFacilitator(Long facilitatorId) {
        return facilitatorId == null ? null
                : assignments.findFirstByFacilitatorUserIdAndStatusOrderByUpdatedAtDesc(facilitatorId, Status.ACTIVE).orElse(null);
    }

    // ------------------------------------------------------------------ Stage 2: contracting

    @Transactional
    public ActionResult create(AppUser actor, AssignmentRequest r) {
        requireStateAuthority(actor);
        MonitoringEntity e = entities.findById(r.entityId()).orElseThrow(() -> ApiException.notFound("Monitoring Entity"));
        if (e.getStatus() != MonitoringEntity.Status.ENABLED)
            throw ApiException.badRequest(e.getName() + " is disabled in the Monitoring Entity master");
        if (r.facilitator() == null) throw ApiException.badRequest("Portal Facilitator login details are required");
        EntityAssignment a = new EntityAssignment();
        String stateName = actor.getRole() == Role.STATE_REVIEWER ? actor.getStateName()
                : r.stateName() != null ? r.stateName() : r.stateId() == null ? null : ApoStates.name(r.stateId());
        if (stateName == null || stateName.isBlank()) throw ApiException.badRequest("State/UT is required");
        a.setStateName(stateName.trim());
        a.setStateId(ApoStates.idOf(a.getStateName()));
        a.setEntityId(e.getId());
        a.setEntityName(e.getName());
        applyContract(a, r, e);
        a.setCreatedById(actor.getId());
        a.setCreatedByName(actor.getFullName());
        a = assignments.save(a);
        AppUser f = newFacilitator(actor, a, r.facilitator());
        a.setFacilitatorUserId(f.getId());
        audit.record(actor, "CONTRACT_RECORDED", "ASSIGNMENT", a.getId(), a.getStateName(), a.getEntityName(),
                "Work order " + a.getWorkOrderNo() + ", contract " + a.getContractNo() + " (" + a.getStartDate() + " to " + a.getEndDate()
                        + "), monitoring " + a.getMonitoringPercent() + "%, Portal Facilitator login " + f.getUsername() + " created");
        return new ActionResult(view(a), f.getUsername(), null, false,
                "Contract recorded as Draft. Allocate packages and activate the assignment to enable the Portal Facilitator login.");
    }

    @Transactional
    public AssignmentView update(AppUser actor, Long id, AssignmentRequest r) {
        EntityAssignment a = loadForState(actor, id);
        if (a.getStatus() == Status.CLOSED) throw ApiException.badRequest("A closed assignment is read-only");
        MonitoringEntity e = entities.findById(r.entityId()).orElseThrow(() -> ApiException.notFound("Monitoring Entity"));
        if (!e.getId().equals(a.getEntityId())) {
            if (a.getStatus() != Status.DRAFT) throw ApiException.badRequest("The Monitoring Entity can only be changed while the assignment is a Draft");
            if (e.getStatus() != MonitoringEntity.Status.ENABLED) throw ApiException.badRequest(e.getName() + " is disabled");
            a.setEntityId(e.getId());
            a.setEntityName(e.getName());
            users.findById(a.getFacilitatorUserId()).ifPresent(f -> f.setOrganisation(e.getName()));
        }
        LocalDate oldEnd = a.getEndDate();
        applyContract(a, r, e);
        if (!a.getEndDate().equals(oldEnd)) a.setRemindersSent(null);
        if (r.facilitator() != null && a.getStatus() == Status.DRAFT) {
            AppUser f = users.findById(a.getFacilitatorUserId()).orElse(null);
            if (f != null) applyFacilitator(f, r.facilitator());
        }
        a.setUpdatedAt(Instant.now());
        audit.record(actor, "CONTRACT_UPDATED", "ASSIGNMENT", id, a.getStateName(), a.getEntityName(),
                "Contract " + a.getContractNo() + ", " + a.getStartDate() + " to " + a.getEndDate() + ", monitoring " + a.getMonitoringPercent() + "%");
        return view(a);
    }

    // ------------------------------------------------------------------ Stage 3: package allocation

    @Transactional
    public AssignmentView allocatePackages(AppUser actor, Long id, PackageAllocationRequest r) {
        EntityAssignment a = loadForState(actor, id);
        if (a.getStatus() != Status.DRAFT && a.getStatus() != Status.ACTIVE)
            throw ApiException.badRequest("Packages can only be allocated to a Draft or Active assignment");
        Set<Integer> wanted = new TreeSet<>(r.packageNos());
        if (wanted.isEmpty() || !Set.of(1, 2).containsAll(wanted)) throw ApiException.badRequest("Select Package 1 and/or Package 2");
        String cycle = r.cycle() == null || r.cycle().isBlank() ? a.getCycle() : r.cycle().trim();
        if (cycle != null && !cycle.matches("\\d{4}-\\d{4}")) throw ApiException.badRequest("Cycle must look like 2025-2026");
        for (EntityAssignment o : assignments.findByStateNameIgnoreCaseOrderByUpdatedAtDesc(a.getStateName())) {
            if (o.getId().equals(a.getId()) || !OPEN.contains(o.getStatus())) continue;
            if (o.getCycle() != null && cycle != null && !o.getCycle().equals(cycle)) continue;
            for (Integer p : packageNos(o))
                if (wanted.contains(p))
                    throw ApiException.badRequest("Package " + p + " is already allocated to " + o.getEntityName() + " ("
                            + PortalNotifier.assignmentRef(o) + ")");
        }
        Set<Integer> before = packageNos(a);
        a.setPackageNos(String.join(",", wanted.stream().map(String::valueOf).toList()));
        a.setCycle(cycle);
        a.setUpdatedAt(Instant.now());
        audit.record(actor, "PACKAGES_ALLOCATED", "ASSIGNMENT", id, a.getStateName(), a.getEntityName(),
                PortalNotifier.packages(a) + (cycle == null ? "" : " for " + cycle));
        if (a.getStatus() == Status.ACTIVE) {
            AppUser f = facilitator(a);
            for (Integer p : wanted)
                if (!before.contains(p)) notifier.packageAllocated(a, f, "Package " + p, "/assignments/" + a.getId());
        }
        return view(a);
    }

    @Transactional
    public AssignmentView submitForActivation(AppUser actor, Long id) {
        EntityAssignment a = loadForState(actor, id);
        if (a.getStatus() != Status.DRAFT) throw ApiException.badRequest("Only a Draft assignment can be submitted for activation");
        if (packageNos(a).isEmpty()) throw ApiException.badRequest("Allocate Package 1 and/or Package 2 before submitting");
        a.setSubmittedAt(Instant.now());
        a.setUpdatedAt(Instant.now());
        audit.record(actor, "ALLOCATION_SUBMITTED", "ASSIGNMENT", id, a.getStateName(), a.getEntityName(),
                PortalNotifier.packages(a) + " submitted for assignment activation");
        return view(a);
    }

    // ------------------------------------------------------------------ Stage 4: activation decision

    @Transactional
    public ActionResult activate(AppUser actor, Long id, ActivationRequest r) {
        EntityAssignment a = loadForState(actor, id);
        if (a.getStatus() != Status.DRAFT) throw ApiException.badRequest("Only a Draft assignment can be activated");
        if (!r.activate()) {
            a.setRemarks(r.remarks());
            a.setUpdatedAt(Instant.now());
            audit.record(actor, "KEPT_AS_DRAFT", "ASSIGNMENT", id, a.getStateName(), a.getEntityName(),
                    "Assignment kept in Draft for further review" + (r.remarks() == null ? "" : ": " + r.remarks()));
            return new ActionResult(view(a), null, null, false, "Assignment kept in Draft status for further review");
        }
        if (packageNos(a).isEmpty()) throw ApiException.badRequest("Allocate Package 1 and/or Package 2 before activation");
        MonitoringEntity e = entities.findById(a.getEntityId()).orElseThrow(() -> ApiException.notFound("Monitoring Entity"));
        if (e.getStatus() != MonitoringEntity.Status.ENABLED)
            throw ApiException.badRequest(e.getName() + " is disabled by the National Authority");
        if (a.getEndDate() != null && a.getEndDate().isBefore(LocalDate.now()))
            throw ApiException.badRequest("The contract has already expired - extend it before activation");
        AppUser f = facilitator(a);
        if (f == null) throw ApiException.badRequest("No Portal Facilitator login exists for this assignment");
        String password = temporaryPassword();
        f.setPasswordHash(encoder.encode(password));
        f.setActive(true);
        f.setAccessSuspended(false);
        f.setAccessSuspendedReason(null);
        a.setStatus(Status.ACTIVE);
        a.setActivatedAt(Instant.now());
        a.setRemarks(r.remarks());
        a.setStatusReason(null);
        a.setUpdatedAt(Instant.now());
        audit.record(actor, "ASSIGNMENT_ACTIVATED", "ASSIGNMENT", id, a.getStateName(), a.getEntityName(),
                PortalNotifier.packages(a) + "; Portal Facilitator " + f.getUsername() + " enabled");
        notifier.entityActivated(a, f, password);
        for (Integer p : packageNos(a)) notifier.packageAllocated(a, f, "Package " + p, "/assignments/" + a.getId());
        boolean emailed = messaging.emailEnabled() && f.getEmail() != null;
        return new ActionResult(view(a), f.getUsername(), emailed ? null : password, emailed,
                emailed ? "Assignment activated. Login details were sent to the Portal Facilitator by email and WhatsApp."
                        : "Assignment activated. Email delivery is not configured - share these login details with the Portal Facilitator securely.");
    }

    // ------------------------------------------------------------------ Stage 10: access management

    @Transactional
    public AssignmentView disable(AppUser actor, Long id, DisableRequest r) {
        EntityAssignment a = loadForState(actor, id);
        boolean suspend = "SUSPEND".equalsIgnoreCase(r.mode());
        if (!suspend && !"DISABLE".equalsIgnoreCase(r.mode())) throw ApiException.badRequest("Mode must be SUSPEND or DISABLE");
        if (a.getStatus() != Status.ACTIVE && !(a.getStatus() == Status.SUSPENDED && !suspend))
            throw ApiException.badRequest("Only an Active assignment can be " + (suspend ? "suspended" : "disabled"));
        LocalDate effective = r.effectiveDate() == null ? LocalDate.now() : r.effectiveDate();
        if (effective.isAfter(LocalDate.now())) throw ApiException.badRequest("Effective date cannot be in the future");
        a.setStatus(suspend ? Status.SUSPENDED : Status.DISABLED);
        a.setStatusReason(r.reason().trim());
        a.setEffectiveDate(effective);
        a.setUpdatedAt(Instant.now());
        int n = setTeamAccess(a, true, (suspend ? "Suspended" : "Disabled") + " by the State/UT Authority: " + r.reason().trim());
        audit.record(actor, suspend ? "ACCESS_SUSPENDED" : "ACCESS_DISABLED", "ASSIGNMENT", id, a.getStateName(), a.getEntityName(),
                "Reason: " + r.reason().trim() + " | effective " + effective + " | " + n + " login(s) blocked");
        notifier.entityDisabled(a, facilitator(a), r.reason().trim(), suspend);
        return view(a);
    }

    @Transactional
    public AssignmentView restore(AppUser actor, Long id, RestoreRequest r) {
        EntityAssignment a = loadForState(actor, id);
        if (a.getStatus() != Status.SUSPENDED && a.getStatus() != Status.DISABLED)
            throw ApiException.badRequest("Only a Suspended or Disabled assignment can be restored");
        if (a.getStatusReason() != null && a.getStatusReason().startsWith(MonitoringEntityService.NATIONAL_SUSPENSION))
            throw ApiException.badRequest("This entity was disabled by the National Authority - it is restored when National enables it");
        MonitoringEntity e = entities.findById(a.getEntityId()).orElseThrow(() -> ApiException.notFound("Monitoring Entity"));
        if (e.getStatus() != MonitoringEntity.Status.ENABLED) throw ApiException.badRequest(e.getName() + " is disabled by the National Authority");
        doRestore(a);
        audit.record(actor, "ACCESS_RESTORED", "ASSIGNMENT", id, a.getStateName(), a.getEntityName(),
                "Reason: " + r.reason().trim() + (r.approvalReference() == null || r.approvalReference().isBlank() ? ""
                        : " | approval " + r.approvalReference().trim()));
        notifier.entityRestored(a, facilitator(a));
        return view(a);
    }

    /** Used when the National Authority disables the entity in the master list. */
    @Transactional
    public void suspendBySystem(AppUser actor, EntityAssignment a, String reason) {
        a.setStatus(Status.SUSPENDED);
        a.setStatusReason(reason);
        a.setEffectiveDate(LocalDate.now());
        a.setUpdatedAt(Instant.now());
        setTeamAccess(a, true, reason);
        audit.record(actor, "ACCESS_SUSPENDED", "ASSIGNMENT", a.getId(), a.getStateName(), a.getEntityName(), reason);
        notifier.entityDisabled(a, facilitator(a), reason, true);
    }

    @Transactional
    public void restoreBySystem(AppUser actor, EntityAssignment a, String reason) {
        doRestore(a);
        audit.record(actor, "ACCESS_RESTORED", "ASSIGNMENT", a.getId(), a.getStateName(), a.getEntityName(), reason);
        notifier.entityRestored(a, facilitator(a));
    }

    private void doRestore(EntityAssignment a) {
        a.setStatus(Status.ACTIVE);
        a.setStatusReason(null);
        a.setEffectiveDate(LocalDate.now());
        a.setUpdatedAt(Instant.now());
        setTeamAccess(a, false, null);
    }

    @Transactional
    public ActionResult replaceFacilitator(AppUser actor, Long id, ReplaceFacilitatorRequest r) {
        EntityAssignment a = loadForState(actor, id);
        if (a.getStatus() == Status.CLOSED) throw ApiException.badRequest("A closed assignment is read-only");
        AppUser old = facilitator(a);
        AppUser f = newFacilitator(actor, a, r.facilitator());
        String password = null;
        if (a.getStatus() == Status.ACTIVE || a.getStatus() == Status.SUSPENDED || a.getStatus() == Status.DISABLED) {
            password = temporaryPassword();
            f.setPasswordHash(encoder.encode(password));
            f.setActive(true);
            if (a.getStatus() != Status.ACTIVE) {
                f.setAccessSuspended(true);
                f.setAccessSuspendedReason(a.getStatusReason());
            }
        }
        if (old != null) {
            users.replaceFacilitator(old.getId(), f);
            packages.replaceEntityUser(old.getId(), f.getId());
            schedules.replaceEntityUser(old.getId(), f.getId());
            inspections.replaceFacilitator(old.getId(), f);
            old.setActive(false);
            old.setAccessSuspendedReason("Replaced as Portal Facilitator: " + r.reason().trim());
        }
        a.setFacilitatorUserId(f.getId());
        a.setUpdatedAt(Instant.now());
        audit.record(actor, "FACILITATOR_REPLACED", "ASSIGNMENT", id, a.getStateName(), a.getEntityName(),
                (old == null ? "" : old.getUsername() + " deactivated, ") + f.getUsername() + " added | reason: " + r.reason().trim());
        notifier.facilitatorReplaced(a, f, old, password);
        boolean emailed = messaging.emailEnabled() && f.getEmail() != null;
        return new ActionResult(view(a), f.getUsername(), emailed ? null : password, emailed,
                password == null ? "Portal Facilitator replaced. The login is enabled when the assignment is activated."
                        : emailed ? "Portal Facilitator replaced. Login details were sent by email and WhatsApp."
                                : "Portal Facilitator replaced. Email delivery is not configured - share these login details securely.");
    }

    @Transactional
    public AssignmentView extend(AppUser actor, Long id, ExtendRequest r) {
        EntityAssignment a = loadForState(actor, id);
        if (a.getStatus() == Status.CLOSED) throw ApiException.badRequest("A closed assignment is read-only");
        if (a.getEndDate() != null && !r.endDate().isAfter(a.getEndDate()))
            throw ApiException.badRequest("The new end date must be after the current end date (" + a.getEndDate() + ")");
        LocalDate old = a.getEndDate();
        a.setEndDate(r.endDate());
        a.setRemindersSent(null);
        a.setUpdatedAt(Instant.now());
        audit.record(actor, "CONTRACT_EXTENDED", "ASSIGNMENT", id, a.getStateName(), a.getEntityName(),
                old + " -> " + r.endDate() + " | reason: " + r.reason().trim());
        return view(a);
    }

    // ------------------------------------------------------------------ Stage 9: closure

    @Transactional
    public AssignmentView close(AppUser actor, Long id, CloseRequest r) {
        EntityAssignment a = loadForState(actor, id);
        if (a.getStatus() == Status.CLOSED) throw ApiException.badRequest("The assignment is already closed");
        List<MonitoringPackage> open = packagesOf(a).stream()
                .filter(p -> p.getStatus() != PackageStatus.CLOSED && p.getStatus() != PackageStatus.FINAL_APPROVED).toList();
        if (!open.isEmpty())
            throw ApiException.badRequest("Final reporting is not complete for " + open.size() + " package(s) - approve the final report first");
        for (MonitoringPackage p : packagesOf(a))
            if (p.getStatus() == PackageStatus.FINAL_APPROVED) {
                p.setStatus(PackageStatus.CLOSED);
                p.setClosedAt(Instant.now());
                p.setUpdatedAt(Instant.now());
            }
        a.setStatus(Status.CLOSED);
        a.setClosedAt(Instant.now());
        a.setRemarks(r == null ? null : r.remarks());
        a.setUpdatedAt(Instant.now());
        setTeamAccess(a, true, "Assignment closed");
        audit.record(actor, "ASSIGNMENT_CLOSED", "ASSIGNMENT", id, a.getStateName(), a.getEntityName(),
                r == null || r.remarks() == null ? "Closed after final reporting" : r.remarks());
        notifier.assignmentClosed(a, facilitator(a));
        return view(a);
    }

    // ------------------------------------------------------------------ contract expiry alerts

    @Scheduled(cron = "${app.assignments.expiry-cron:0 0 8 * * *}", zone = "Asia/Kolkata")
    @Transactional
    public void checkContractExpiry() {
        LocalDate today = LocalDate.now();
        for (EntityAssignment a : assignments.findByStatusIn(EnumSet.of(Status.ACTIVE, Status.SUSPENDED, Status.DISABLED))) {
            if (a.getEndDate() == null) continue;
            long days = ChronoUnit.DAYS.between(today, a.getEndDate());
            Set<String> sent = new TreeSet<>(csv(a.getRemindersSent()));
            try {
                if (days < 0) {
                    if (sent.add("EXPIRED")) {
                        notifier.contractExpired(a);
                        audit.record(null, "CONTRACT_EXPIRED", "ASSIGNMENT", a.getId(), a.getStateName(), a.getEntityName(),
                                "Contract " + a.getContractNo() + " expired on " + a.getEndDate());
                    }
                } else {
                    Integer due = null;
                    for (int t : REMINDER_DAYS) if (days <= t && !sent.contains(String.valueOf(t))) due = t;
                    if (due != null) {
                        for (int t : REMINDER_DAYS) if (t >= due) sent.add(String.valueOf(t));
                        notifier.contractExpiring(a, facilitator(a), days);
                        audit.record(null, "CONTRACT_EXPIRY_REMINDER", "ASSIGNMENT", a.getId(), a.getStateName(), a.getEntityName(),
                                days + " day(s) to expiry (" + a.getEndDate() + ")");
                    }
                }
            } catch (RuntimeException e) {
                log.warn("Contract expiry alert for assignment {} failed: {}", a.getId(), e.getMessage());
            }
            a.setRemindersSent(sent.isEmpty() ? null : String.join(",", sent));
        }
    }

    // ------------------------------------------------------------------ helpers

    public EntityAssignment load(Long id) {
        return assignments.findById(id).orElseThrow(() -> ApiException.notFound("Assignment"));
    }

    private EntityAssignment loadForState(AppUser actor, Long id) {
        EntityAssignment a = load(id);
        if (actor.getRole() != Role.STATE_REVIEWER || actor.getStateName() == null || !actor.getStateName().equalsIgnoreCase(a.getStateName()))
            throw ApiException.forbidden("Only the State/UT Authority of " + a.getStateName() + " can do this");
        return a;
    }

    private static void requireStateAuthority(AppUser actor) {
        if (actor.getRole() != Role.STATE_REVIEWER) throw ApiException.forbidden("Only the State/UT Authority records contracts");
        if (actor.getStateName() == null || actor.getStateName().isBlank())
            throw ApiException.badRequest("Your account has no State/UT - contact the National Authority");
    }

    private void requireView(AppUser actor, EntityAssignment a) {
        if (actor.getRole().isNational()) return;
        if (actor.getRole() == Role.STATE_REVIEWER && actor.getStateName() != null && actor.getStateName().equalsIgnoreCase(a.getStateName()))
            return;
        if (actor.getRole() == Role.FACILITATOR && actor.getId().equals(a.getFacilitatorUserId())) return;
        throw ApiException.forbidden("This assignment is not visible to you");
    }

    private void applyContract(EntityAssignment a, AssignmentRequest r, MonitoringEntity e) {
        a.setContactPerson(firstNonBlank(r.contactPerson(), e.getContactPerson()));
        a.setContactEmail(firstNonBlank(r.contactEmail(), e.getEmail()));
        a.setContactMobile(firstNonBlank(r.contactMobile(), e.getMobile()));
        a.setContactAddress(firstNonBlank(r.contactAddress(), e.getAddress()));
        a.setWorkOrderNo(r.workOrderNo().trim());
        a.setWorkOrderDate(r.workOrderDate());
        a.setWorkOrderFileId(r.workOrderFileId());
        a.setContractNo(r.contractNo().trim());
        a.setContractDate(r.contractDate());
        a.setContractFileId(r.contractFileId());
        a.setContractValue(r.contractValue());
        a.setStartDate(r.startDate());
        LocalDate end = r.endDate() != null ? r.endDate() : r.startDate().plusYears(EntityAssignment.DEFAULT_TENURE_YEARS).minusDays(1);
        if (!end.isAfter(r.startDate())) throw ApiException.badRequest("Contract end date must be after the start date");
        a.setEndDate(end);
        int pct = r.monitoringPercent() == null ? EntityAssignment.MIN_MONITORING_PERCENT : r.monitoringPercent();
        if (pct < EntityAssignment.MIN_MONITORING_PERCENT || pct > 100)
            throw ApiException.badRequest("Monitoring percentage must be between " + EntityAssignment.MIN_MONITORING_PERCENT + " and 100");
        a.setMonitoringPercent(pct);
        if (r.cycle() != null && !r.cycle().isBlank()) {
            if (!r.cycle().trim().matches("\\d{4}-\\d{4}")) throw ApiException.badRequest("Cycle must look like 2025-2026");
            a.setCycle(r.cycle().trim());
        }
        a.setRemarks(r.remarks());
    }

    private AppUser newFacilitator(AppUser actor, EntityAssignment a, FacilitatorRequest r) {
        if (r == null) throw ApiException.badRequest("Portal Facilitator details are required");
        String username = r.username().trim();
        if (users.findByUsernameIgnoreCase(username).isPresent()) throw ApiException.badRequest("Login ID " + username + " already exists");
        AppUser f = new AppUser();
        f.setUsername(username);
        f.setPasswordHash(encoder.encode(temporaryPassword()));
        f.setRole(Role.FACILITATOR);
        f.setOrganisation(a.getEntityName());
        f.setStateName(a.getStateName());
        f.setAssignmentId(a.getId());
        f.setCreatedBy(actor);
        f.setActive(false);
        applyFacilitator(f, r);
        return users.save(f);
    }

    private void applyFacilitator(AppUser f, FacilitatorRequest r) {
        f.setFullName(r.fullName().trim());
        f.setEmail(r.email().trim());
        f.setMobile(r.mobile().trim());
        f.setDesignation(r.designation() == null || r.designation().isBlank() ? "Portal Facilitator" : r.designation().trim());
        String username = r.username().trim();
        if (!username.equalsIgnoreCase(f.getUsername())) {
            if (users.findByUsernameIgnoreCase(username).isPresent()) throw ApiException.badRequest("Login ID " + username + " already exists");
            f.setUsername(username);
        }
    }

    /** Blocks or unblocks the logins of the Portal Facilitator and the whole team of the assignment. */
    private int setTeamAccess(EntityAssignment a, boolean suspended, String reason) {
        AppUser f = facilitator(a);
        if (f == null) return 0;
        List<AppUser> team = new ArrayList<>(users.findByFacilitatorId(f.getId()));
        team.add(f);
        for (AppUser u : team) {
            u.setAccessSuspended(suspended);
            u.setAccessSuspendedReason(suspended ? reason : null);
        }
        return team.size();
    }

    private AppUser facilitator(EntityAssignment a) {
        return a.getFacilitatorUserId() == null ? null : users.findById(a.getFacilitatorUserId()).orElse(null);
    }

    private List<MonitoringPackage> packagesOf(EntityAssignment a) {
        if (a.getFacilitatorUserId() == null) return List.of();
        return packages.findByEntityUserIdOrderByCycleDescStateNameAscPackageNoAsc(a.getFacilitatorUserId()).stream()
                .filter(p -> p.getStateName() != null && p.getStateName().equalsIgnoreCase(a.getStateName())).toList();
    }

    public static Set<Integer> packageNos(EntityAssignment a) {
        Set<Integer> out = new TreeSet<>();
        for (String s : csv(a.getPackageNos())) {
            try {
                out.add(Integer.valueOf(s));
            } catch (NumberFormatException ignored) {
                // Ignore malformed package numbers.
            }
        }
        return out;
    }

    private static List<String> csv(String s) {
        if (s == null || s.isBlank()) return List.of();
        return Arrays.stream(s.split(",")).map(String::trim).filter(x -> !x.isEmpty()).toList();
    }

    private String temporaryPassword() {
        String upper = "ABCDEFGHJKLMNPQRSTUVWXYZ", lower = "abcdefghijkmnopqrstuvwxyz", digits = "23456789", special = "@#$%&*";
        String all = upper + lower + digits;
        StringBuilder b = new StringBuilder();
        b.append(upper.charAt(random.nextInt(upper.length())));
        b.append(lower.charAt(random.nextInt(lower.length())));
        b.append(digits.charAt(random.nextInt(digits.length())));
        b.append(special.charAt(random.nextInt(special.length())));
        for (int i = 0; i < 8; i++) b.append(all.charAt(random.nextInt(all.length())));
        return b.toString();
    }

    private static String firstNonBlank(String a, String b) {
        return a != null && !a.isBlank() ? a.trim() : b;
    }

    AssignmentView view(EntityAssignment a) {
        AppUser f = facilitator(a);
        long tl = 0, fe = 0;
        if (f != null) {
            for (AppUser u : users.findByFacilitatorId(f.getId())) {
                if (u.getRole() == Role.TEAM_LEAD) tl++;
                else if (u.getRole() == Role.GROUND_WORKER) fe++;
            }
        }
        Long days = a.getEndDate() == null ? null : ChronoUnit.DAYS.between(LocalDate.now(), a.getEndDate());
        return new AssignmentView(a.getId(), PortalNotifier.assignmentRef(a), a.getStateId(), a.getStateName(), a.getEntityId(),
                a.getEntityName(), a.getContactPerson(), a.getContactEmail(), a.getContactMobile(), a.getContactAddress(), a.getWorkOrderNo(),
                a.getWorkOrderDate(), a.getWorkOrderFileId(), a.getContractNo(), a.getContractDate(), a.getContractFileId(),
                a.getContractValue(), a.getStartDate(), a.getEndDate(), days, a.getMonitoringPercent(), List.copyOf(packageNos(a)),
                a.getCycle(), a.getStatus(), a.getStatus().getLabel(), a.getStatusReason(), a.getEffectiveDate(), a.getRemarks(),
                f == null ? null : new FacilitatorView(f.getId(), f.getFullName(), f.getUsername(), f.getEmail(), f.getMobile(),
                        f.getDesignation(), f.isActive(), f.isAccessSuspended(), f.getLastLoginAt()),
                tl, fe, a.getCreatedByName(), a.getCreatedAt(), a.getSubmittedAt(), a.getActivatedAt(), a.getClosedAt(), a.getUpdatedAt());
    }
}
