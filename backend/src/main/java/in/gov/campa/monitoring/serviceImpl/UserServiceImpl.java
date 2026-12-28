package in.gov.campa.monitoring.serviceImpl;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.repository.InspectionRepository;
import in.gov.campa.monitoring.repository.UserRepository;
import in.gov.campa.monitoring.service.NotificationService;
import in.gov.campa.monitoring.service.UserService;

@Service
public class UserServiceImpl implements UserService {
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final NotificationService notifications;
    private final InspectionRepository inspections;
    private final in.gov.campa.monitoring.service.AssignmentService assignments;
    private final in.gov.campa.monitoring.service.PortalNotifier notifier;
    private final in.gov.campa.monitoring.service.AuditService audit;

    public UserServiceImpl(UserRepository users, PasswordEncoder encoder, NotificationService notifications,
            InspectionRepository inspections, in.gov.campa.monitoring.service.AssignmentService assignments,
            in.gov.campa.monitoring.service.PortalNotifier notifier, in.gov.campa.monitoring.service.AuditService audit) {
        this.users = users;
        this.encoder = encoder;
        this.notifications = notifications;
        this.inspections = inspections;
        this.assignments = assignments;
        this.notifier = notifier;
        this.audit = audit;
    }

    /** A ground worker's not-yet-approved forms move to their current team lead for viewing and approval. */
    private void followTeamLead(AppUser gw) {
        if (gw.getId() != null) inspections.setTeamLead(gw.getId(), gw.getTeamLead(), Inspection.OPEN);
    }

    /** Repairs forms created while a ground worker had no (or another) team lead. */
    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    @Transactional
    public void syncTeamLeads() {
        users.findByRoleOrderByFullNameAsc(Role.GROUND_WORKER).forEach(this::followTeamLead);
    }

    @Override
    public AppUser get(Long id) {
        return users.findById(id).orElseThrow(() -> ApiException.notFound("User"));
    }

    @Override
    public Set<Role> creatableRoles(AppUser actor) {
        return switch (actor.getRole()) {
            case NATIONAL_ADMIN -> EnumSet.allOf(Role.class);
            case FACILITATOR -> EnumSet.of(Role.TEAM_LEAD, Role.GROUND_WORKER);
            case STATE_REVIEWER -> EnumSet.of(Role.DFO);
            default -> EnumSet.noneOf(Role.class);
        };
    }

    @Transactional(readOnly = true)
    @Override
    public List<AppUser> visibleUsers(AppUser actor) {
        return switch (actor.getRole()) {
            case NATIONAL_ADMIN, CEO -> users.findAll();
            case FACILITATOR -> users.findByFacilitatorIdOrderByRoleAscFullNameAsc(actor.getId());
            case TEAM_LEAD -> users.findByTeamLeadIdOrderByFullNameAsc(actor.getId());
            case STATE_REVIEWER -> users.findByRoleAndStateNameIgnoreCaseAndActiveTrue(Role.DFO,
                    nz(actor.getStateName()));
            default -> List.of(actor);
        };
    }

    @Transactional
    @Override
    public AppUser create(AppUser actor, CreateUserRequest r) {
        if (r.role() == null) throw ApiException.badRequest("Role is required");
        if (!creatableRoles(actor).contains(r.role()))
            throw ApiException.forbidden(actor.getRole().getLabel() + " cannot create " + r.role().getLabel());
        if (blank(r.username()) || blank(r.fullName())) throw ApiException.badRequest("Username and name are required");
        if (blank(r.password()) || r.password().length() < 8)
            throw ApiException.badRequest("Password must be at least 8 characters");
        if (users.findByUsernameIgnoreCase(r.username().trim()).isPresent())
            throw ApiException.badRequest("Username already exists");

        AppUser u = new AppUser();
        u.setUsername(r.username().trim());
        u.setPasswordHash(encoder.encode(r.password()));
        u.setFullName(r.fullName().trim());
        u.setEmail(r.email());
        u.setMobile(r.mobile());
        u.setDesignation(r.designation());
        u.setOrganisation(r.organisation());
        u.setRole(r.role());
        u.setStateName(r.stateName());
        u.setDivisionName(r.divisionName());
        u.setCreatedBy(actor);

        if (r.role() == Role.TEAM_LEAD || r.role() == Role.GROUND_WORKER) {
            AppUser facilitator = actor.getRole() == Role.FACILITATOR ? actor
                    : r.facilitatorId() == null ? null : get(r.facilitatorId());
            if (facilitator == null || facilitator.getRole() != Role.FACILITATOR)
                throw ApiException.badRequest("A facilitator must be selected for team members");
            // Every facilitator keeps its own Team Leads / Field Enumerators per State/UT.
            if (blank(r.stateName())) throw ApiException.badRequest("State / UT is required for Team Leads and Field Enumerators");
            u.setStateName(r.stateName().trim());
            u.setFacilitator(facilitator);
            if (u.getOrganisation() == null) u.setOrganisation(facilitator.getOrganisation());
            if (r.role() == Role.GROUND_WORKER && r.teamLeadId() != null) {
                u.setTeamLead(requireTeamLeadOf(facilitator, r.teamLeadId(), u.getStateName()));
            }
        }
        if (actor.getRole() == Role.STATE_REVIEWER) u.setStateName(actor.getStateName());
        if (actor.getRole() == Role.FACILITATOR && (r.role() == Role.TEAM_LEAD || r.role() == Role.GROUND_WORKER)) {
            // Stage 5: only an activated Monitoring Entity onboards its team; Aadhaar and photograph are mandatory.
            if (actor.getAssignmentId() != null && assignments.activeForFacilitator(actor.getId()) == null)
                throw ApiException.badRequest("Your Monitoring Entity assignment is not active - team members cannot be added");
            if (blank(r.email()) || blank(r.mobile()))
                throw ApiException.badRequest("Email and mobile number are required to send the login details");
            if (r.photoId() == null) throw ApiException.badRequest("Photograph is required for Team Leads and Field Enumerators");
            if (blank(r.aadhaar())) throw ApiException.badRequest("Aadhaar number is required for Team Leads and Field Enumerators");
            u.setAssignmentId(actor.getAssignmentId());
        }
        if (!blank(r.aadhaar())) setAadhaar(u, r.aadhaar());
        u.setPhotoId(r.photoId());
        AppUser saved = users.save(u);
        notifier.accountCreated(saved, actor, r.password());
        audit.record(actor, "USER_CREATED", "USER", saved.getId(), saved.getStateName(), saved.getOrganisation(),
                saved.getRole().getLabel() + " " + saved.getUsername() + " (" + saved.getFullName() + ")");
        return saved;
    }

    /** Validates a 12-digit Aadhaar (Verhoeff checksum), keeps only a masked copy and a hash for duplicate checks. */
    private void setAadhaar(AppUser u, String raw) {
        String digits = raw.replaceAll("[\\s-]", "");
        if (!digits.matches("[2-9]\\d{11}") || !verhoeff(digits)) throw ApiException.badRequest("Enter a valid 12-digit Aadhaar number");
        String hash = sha256(digits);
        users.findFirstByAadhaarHash(hash).filter(x -> !x.getId().equals(u.getId())).ifPresent(x -> {
            throw ApiException.badRequest("This Aadhaar number is already registered with another account");
        });
        u.setAadhaarHash(hash);
        u.setAadhaarMasked("XXXX-XXXX-" + digits.substring(8));
    }

    private static final int[][] VERHOEFF_D = { { 0, 1, 2, 3, 4, 5, 6, 7, 8, 9 }, { 1, 2, 3, 4, 0, 6, 7, 8, 9, 5 },
            { 2, 3, 4, 0, 1, 7, 8, 9, 5, 6 }, { 3, 4, 0, 1, 2, 8, 9, 5, 6, 7 }, { 4, 0, 1, 2, 3, 9, 5, 6, 7, 8 },
            { 5, 9, 8, 7, 6, 0, 4, 3, 2, 1 }, { 6, 5, 9, 8, 7, 1, 0, 4, 3, 2 }, { 7, 6, 5, 9, 8, 2, 1, 0, 4, 3 },
            { 8, 7, 6, 5, 9, 3, 2, 1, 0, 4 }, { 9, 8, 7, 6, 5, 4, 3, 2, 1, 0 } };
    private static final int[][] VERHOEFF_P = { { 0, 1, 2, 3, 4, 5, 6, 7, 8, 9 }, { 1, 5, 7, 6, 2, 8, 3, 0, 9, 4 },
            { 5, 8, 0, 3, 7, 9, 6, 1, 4, 2 }, { 8, 9, 1, 6, 0, 4, 3, 5, 2, 7 }, { 9, 4, 5, 3, 1, 2, 6, 8, 7, 0 },
            { 4, 2, 8, 6, 5, 7, 3, 9, 0, 1 }, { 2, 7, 9, 3, 8, 0, 6, 4, 1, 5 }, { 7, 0, 4, 6, 9, 1, 3, 2, 5, 8 } };

    static boolean verhoeff(String num) {
        int c = 0;
        for (int i = 0; i < num.length(); i++) {
            int digit = num.charAt(num.length() - 1 - i) - '0';
            c = VERHOEFF_D[c][VERHOEFF_P[i % 8][digit]];
        }
        return c == 0;
    }

    private static String sha256(String s) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Transactional
    @Override
    public void delete(AppUser actor, Long id) {
        AppUser u = get(id);
        if (u.getId().equals(actor.getId())) throw ApiException.badRequest("You cannot delete your own account");
        requireManage(actor, u);
        if (actor.getRole() != Role.NATIONAL_ADMIN && u.getRole() != Role.TEAM_LEAD && u.getRole() != Role.GROUND_WORKER
                && u.getRole() != Role.DFO)
            throw ApiException.forbidden("Only team accounts can be deleted");
        if (u.getRole() == Role.TEAM_LEAD) for (AppUser gw : users.findByTeamLeadIdOrderByFullNameAsc(u.getId())) {
            gw.setTeamLead(null);
            followTeamLead(gw);
        }
        try {
            users.delete(u);
            users.flush();
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            throw ApiException.badRequest(u.getFullName() + " already has monitoring records - deactivate the account instead");
        }
        audit.record(actor, "USER_DELETED", "USER", id, u.getStateName(), u.getOrganisation(),
                u.getRole().getLabel() + " " + u.getUsername() + " (" + u.getFullName() + ")");
    }

    @Transactional
    @Override
    public AppUser update(AppUser actor, Long id, UpdateUserRequest r) {
        AppUser u = get(id);
        requireManage(actor, u);
        if (r.fullName() != null) u.setFullName(r.fullName());
        if (r.email() != null) u.setEmail(r.email());
        if (r.mobile() != null) u.setMobile(r.mobile());
        if (r.designation() != null) u.setDesignation(r.designation());
        if (r.organisation() != null) u.setOrganisation(r.organisation());
        boolean managesMember = actor.getRole() == Role.FACILITATOR && !u.getId().equals(actor.getId());
        if (r.stateName() != null && (actor.getRole() == Role.NATIONAL_ADMIN || managesMember)
                && !r.stateName().equalsIgnoreCase(nz(u.getStateName()))) {
            if ((u.getRole() == Role.TEAM_LEAD || u.getRole() == Role.GROUND_WORKER) && blank(r.stateName()))
                throw ApiException.badRequest("State / UT is required for Team Leads and Field Enumerators");
            u.setStateName(blank(r.stateName()) ? null : r.stateName().trim());
            // Keep teams within one State/UT.
            if (u.getTeamLead() != null && !sameState(u.getTeamLead(), u.getStateName())) {
                u.setTeamLead(null);
                followTeamLead(u);
            }
            if (u.getRole() == Role.TEAM_LEAD)
                for (AppUser gw : users.findByTeamLeadIdOrderByFullNameAsc(u.getId()))
                    if (!sameState(gw, u.getStateName())) {
                        gw.setTeamLead(null);
                        followTeamLead(gw);
                    }
        }
        if (r.divisionName() != null) u.setDivisionName(r.divisionName());
        if (r.active() != null && !u.getId().equals(actor.getId()) && r.active() != u.isActive()) {
            u.setActive(r.active());
            audit.record(actor, r.active() ? "USER_ACTIVATED" : "USER_DEACTIVATED", "USER", u.getId(), u.getStateName(),
                    u.getOrganisation(), u.getRole().getLabel() + " " + u.getUsername());
        }
        if (!blank(r.aadhaar())) setAadhaar(u, r.aadhaar());
        if (r.photoId() != null) u.setPhotoId(r.photoId());
        if (!blank(r.password())) {
            if (r.password().length() < 8) throw ApiException.badRequest("Password must be at least 8 characters");
            u.setPasswordHash(encoder.encode(r.password()));
        }
        return u;
    }

    @Transactional
    @Override
    public AppUser changeRole(AppUser actor, Long id, Role newRole) {
        AppUser u = get(id);
        if (actor.getRole() == Role.NATIONAL_ADMIN) {
            u.setRole(newRole);
            if (newRole != Role.GROUND_WORKER) u.setTeamLead(null);
            return u;
        }
        requireManage(actor, u);
        if (!EnumSet.of(Role.TEAM_LEAD, Role.GROUND_WORKER).contains(newRole)
                || !EnumSet.of(Role.TEAM_LEAD, Role.GROUND_WORKER).contains(u.getRole()))
            throw ApiException.forbidden("Facilitators can only switch members between Team Lead and Field Enumerator");
        if (u.getRole() == Role.TEAM_LEAD && newRole == Role.GROUND_WORKER) {
            for (AppUser gw : users.findByTeamLeadIdOrderByFullNameAsc(u.getId())) {
                gw.setTeamLead(null);
                followTeamLead(gw);
            }
        }
        if (newRole == Role.TEAM_LEAD) u.setTeamLead(null);
        u.setRole(newRole);
        notifications.notifyUser(u, "Role updated", "You are now " + newRole.getLabel(), "/dashboard");
        return u;
    }

    @Transactional
    @Override
    public AppUser assignTeamLead(AppUser actor, Long groundWorkerId, Long teamLeadId) {
        AppUser gw = get(groundWorkerId);
        requireManage(actor, gw);
        if (gw.getRole() != Role.GROUND_WORKER) throw ApiException.badRequest("Only field enumerators can be assigned");
        if (teamLeadId == null) {
            gw.setTeamLead(null);
        } else {
            if (gw.getFacilitator() == null) throw ApiException.badRequest("Field enumerator has no facilitator");
            AppUser tl = get(teamLeadId);
            // Legacy members without a State/UT take the team lead's State/UT.
            if (blank(gw.getStateName())) gw.setStateName(tl.getStateName());
            tl = requireTeamLeadOf(gw.getFacilitator(), teamLeadId, gw.getStateName());
            gw.setTeamLead(tl);
            notifications.notifyUser(tl, "New team member", gw.getFullName() + " was added to your team", "/team");
        }
        followTeamLead(gw);
        return gw;
    }

    private AppUser requireTeamLeadOf(AppUser facilitator, Long teamLeadId, String stateName) {
        AppUser tl = get(teamLeadId);
        if (tl.getRole() != Role.TEAM_LEAD || tl.getFacilitator() == null
                || !tl.getFacilitator().getId().equals(facilitator.getId()))
            throw ApiException.badRequest("Team lead must belong to the same facilitator");
        if (!sameState(tl, stateName))
            throw ApiException.badRequest("Team lead must be from the same State / UT ("
                    + (blank(stateName) ? "not set" : stateName) + ")");
        return tl;
    }

    private static boolean sameState(AppUser u, String stateName) {
        return !blank(stateName) && stateName.trim().equalsIgnoreCase(nz(u.getStateName()).trim());
    }

    private void requireManage(AppUser actor, AppUser target) {
        if (actor.getRole() == Role.NATIONAL_ADMIN || actor.getId().equals(target.getId())) return;
        if (actor.getRole() == Role.FACILITATOR && target.getFacilitator() != null
                && target.getFacilitator().getId().equals(actor.getId())) return;
        if (actor.getRole() == Role.STATE_REVIEWER && target.getRole() == Role.DFO
                && nz(actor.getStateName()).equalsIgnoreCase(nz(target.getStateName()))) return;
        throw ApiException.forbidden("You cannot manage this user");
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
