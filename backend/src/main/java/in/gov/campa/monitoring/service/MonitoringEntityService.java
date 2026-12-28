package in.gov.campa.monitoring.service;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.dto.AssignmentDtos.EntityRequest;
import in.gov.campa.monitoring.dto.AssignmentDtos.EntityStatusRequest;
import in.gov.campa.monitoring.dto.AssignmentDtos.EntityView;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.EntityAssignment;
import in.gov.campa.monitoring.jpa.MonitoringEntity;
import in.gov.campa.monitoring.repository.EntityAssignmentRepository;
import in.gov.campa.monitoring.repository.MonitoringEntityRepository;

/**
 * Monitoring Entity master list. The State/UT Authority adds and edits its entities and selects one for a contract;
 * the National Authority has oversight (view all, enable/disable).
 * Disabling an entity suspends all of its active assignments in every State/UT; enabling it again
 * restores the assignments that were suspended by that national action.
 */
@Service
public class MonitoringEntityService {
    /** Prefix of the status reason of assignments suspended because the National Authority disabled the entity. */
    public static final String NATIONAL_SUSPENSION = "[National Authority] ";

    private final MonitoringEntityRepository entities;
    private final EntityAssignmentRepository assignments;
    private final AuditService audit;
    private final AssignmentService assignmentService;

    public MonitoringEntityService(MonitoringEntityRepository entities, EntityAssignmentRepository assignments, AuditService audit,
            AssignmentService assignmentService) {
        this.entities = entities;
        this.assignments = assignments;
        this.audit = audit;
        this.assignmentService = assignmentService;
    }

    @Transactional(readOnly = true)
    public List<EntityView> list(AppUser actor) {
        requireReader(actor);
        List<EntityAssignment> all = assignments.findAll();
        return entities.findAllByOrderByNameAsc().stream()
                .filter(e -> actor.getRole().isNational() || e.getStatus() == MonitoringEntity.Status.ENABLED || ownState(actor, e)
                        || all.stream().anyMatch(a -> a.getEntityId().equals(e.getId()) && sameState(actor, a)))
                .map(e -> view(e, all)).toList();
    }

    @Transactional(readOnly = true)
    public EntityView get(AppUser actor, Long id) {
        requireReader(actor);
        return view(load(id), assignments.findByEntityIdOrderByUpdatedAtDesc(id));
    }

    @Transactional
    public EntityView create(AppUser actor, EntityRequest r) {
        requireStateOrNational(actor);
        entities.findByNameIgnoreCase(r.name().trim()).ifPresent(x -> {
            throw ApiException.badRequest("A Monitoring Entity with this name already exists");
        });
        MonitoringEntity e = new MonitoringEntity();
        apply(e, r);
        e.setCreatedByName(actor.getFullName());
        if (actor.getRole() == Role.STATE_REVIEWER) e.setCreatedByStateName(actor.getStateName().trim());
        e = entities.save(e);
        audit.record(actor, "ENTITY_CREATED", "MONITORING_ENTITY", e.getId(), null, e.getName(), "Added to the master list");
        return view(e, List.of());
    }

    @Transactional
    public EntityView update(AppUser actor, Long id, EntityRequest r) {
        requireStateOrNational(actor);
        MonitoringEntity e = load(id);
        if (!actor.getRole().isNational() && !ownState(actor, e))
            throw ApiException.forbidden("Only the State/UT that added this Monitoring Entity can edit it");
        entities.findByNameIgnoreCase(r.name().trim()).filter(x -> !x.getId().equals(id)).ifPresent(x -> {
            throw ApiException.badRequest("A Monitoring Entity with this name already exists");
        });
        String oldName = e.getName();
        apply(e, r);
        e.setUpdatedAt(Instant.now());
        if (!oldName.equals(e.getName()))
            assignments.findByEntityIdOrderByUpdatedAtDesc(id).forEach(a -> a.setEntityName(e.getName()));
        audit.record(actor, "ENTITY_UPDATED", "MONITORING_ENTITY", id, null, e.getName(), "Master details updated");
        return view(e, assignments.findByEntityIdOrderByUpdatedAtDesc(id));
    }

    /** National oversight: disable / enable with reason, approval letter and supporting documents. */
    @Transactional
    public EntityView changeStatus(AppUser actor, Long id, EntityStatusRequest r) {
        requireNational(actor);
        MonitoringEntity e = load(id);
        if (r.approvalLetterId() == null)
            throw ApiException.badRequest("Attach the approval letter of the National Authority");
        if (e.getStatus() == r.status())
            throw ApiException.badRequest("The entity is already " + r.status().name().toLowerCase());
        e.setStatus(r.status());
        e.setStatusReason(r.reason().trim());
        e.setApprovalLetterId(r.approvalLetterId());
        e.setDocumentIds(r.documentIds() == null ? null
                : String.join(",", r.documentIds().stream().filter(Objects::nonNull).map(String::valueOf).toList()));
        e.setStatusChangedAt(Instant.now());
        e.setStatusChangedByName(actor.getFullName());
        e.setUpdatedAt(Instant.now());
        List<EntityAssignment> list = assignments.findByEntityIdOrderByUpdatedAtDesc(id);
        int affected = 0;
        for (EntityAssignment a : list) {
            if (r.status() == MonitoringEntity.Status.DISABLED && a.getStatus() == EntityAssignment.Status.ACTIVE) {
                assignmentService.suspendBySystem(actor, a, NATIONAL_SUSPENSION + r.reason().trim());
                affected++;
            } else if (r.status() == MonitoringEntity.Status.ENABLED && a.getStatus() == EntityAssignment.Status.SUSPENDED
                    && a.getStatusReason() != null && a.getStatusReason().startsWith(NATIONAL_SUSPENSION)) {
                assignmentService.restoreBySystem(actor, a, "Entity enabled by the National Authority: " + r.reason().trim());
                affected++;
            }
        }
        audit.record(actor, r.status() == MonitoringEntity.Status.DISABLED ? "ENTITY_DISABLED" : "ENTITY_ENABLED",
                "MONITORING_ENTITY", id, null, e.getName(),
                "Reason: " + r.reason().trim() + " | approval letter #" + r.approvalLetterId()
                        + (e.getDocumentIds() == null || e.getDocumentIds().isBlank() ? "" : " | documents " + e.getDocumentIds())
                        + " | assignments affected: " + affected);
        return view(e, list);
    }

    public MonitoringEntity load(Long id) {
        return entities.findById(id).orElseThrow(() -> ApiException.notFound("Monitoring Entity"));
    }

    private static void apply(MonitoringEntity e, EntityRequest r) {
        e.setName(r.name().trim());
        e.setEntityType(trim(r.entityType()));
        e.setRegistrationNo(trim(r.registrationNo()));
        e.setPanNo(r.panNo() == null ? null : r.panNo().trim().toUpperCase());
        e.setGstNo(r.gstNo() == null ? null : r.gstNo().trim().toUpperCase());
        e.setAddress(trim(r.address()));
        e.setContactPerson(trim(r.contactPerson()));
        e.setEmail(trim(r.email()));
        e.setMobile(trim(r.mobile()));
        e.setWebsite(trim(r.website()));
    }

    private EntityView view(MonitoringEntity e, List<EntityAssignment> all) {
        List<EntityAssignment> mine = all.stream().filter(a -> a.getEntityId().equals(e.getId())).toList();
        return new EntityView(e.getId(), e.getName(), e.getEntityType(), e.getRegistrationNo(), e.getPanNo(), e.getGstNo(),
                e.getAddress(), e.getContactPerson(), e.getEmail(), e.getMobile(), e.getWebsite(), e.getStatus(), e.getStatusReason(),
                e.getApprovalLetterId(), ids(e.getDocumentIds()), e.getStatusChangedAt(), e.getStatusChangedByName(),
                mine.stream().filter(a -> a.getStatus() == EntityAssignment.Status.ACTIVE).count(), mine.size(),
                e.getCreatedByName(), e.getCreatedAt(), e.getCreatedByStateName());
    }

    private static List<Long> ids(String csv) {
        if (csv == null || csv.isBlank()) return List.of();
        return Arrays.stream(csv.split(",")).map(String::trim).filter(s -> !s.isEmpty()).map(Long::valueOf).toList();
    }

    private static void requireNational(AppUser u) {
        if (!u.getRole().isNational()) throw ApiException.forbidden("Only the National Authority maintains the Monitoring Entity master");
    }

    private static void requireReader(AppUser u) {
        if (!u.getRole().isNational() && u.getRole() != Role.STATE_REVIEWER)
            throw ApiException.forbidden("Only National and State/UT Authorities can view the Monitoring Entity master");
    }

    /** The State/UT Authority adds Monitoring Entities; the National Authority keeps oversight. */
    private static void requireStateOrNational(AppUser u) {
        if (u.getRole().isNational()) return;
        if (u.getRole() != Role.STATE_REVIEWER) throw ApiException.forbidden("Only the State/UT Authority can add Monitoring Entities");
        if (u.getStateName() == null || u.getStateName().isBlank())
            throw ApiException.badRequest("Your State/UT is not set on your profile");
    }

    private static boolean ownState(AppUser u, MonitoringEntity e) {
        return u.getStateName() != null && u.getStateName().equalsIgnoreCase(e.getCreatedByStateName());
    }

    private static boolean sameState(AppUser u, EntityAssignment a) {
        return u.getStateName() != null && u.getStateName().equalsIgnoreCase(a.getStateName());
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
