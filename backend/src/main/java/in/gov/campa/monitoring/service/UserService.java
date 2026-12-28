package in.gov.campa.monitoring.service;

import java.util.List;
import java.util.Set;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.jpa.AppUser;

public interface UserService {

    /**
     * {@code aadhaar} (12 digits) and {@code photoId} are mandatory for Team Leads and Field Enumerators added by the
     * Portal Facilitator.
     */
    record CreateUserRequest(String username, String password, String fullName, String email, String mobile, String designation, String organisation, Role role, String stateName, String divisionName, Long facilitatorId, Long teamLeadId, String aadhaar, Long photoId) {
    }

    record UpdateUserRequest(String fullName, String email, String mobile, String designation, String organisation, String stateName, String divisionName, Boolean active, String password, String aadhaar, Long photoId) {
    }

    AppUser get(Long id);

    /**
     * Roles the actor is allowed to create.
     */
    Set<Role> creatableRoles(AppUser actor);

    List<AppUser> visibleUsers(AppUser actor);

    AppUser create(AppUser actor, CreateUserRequest r);

    AppUser update(AppUser actor, Long id, UpdateUserRequest r);

    /**
     * Facilitator promotes a ground worker to team lead (or demotes a team lead back).
     */
    AppUser changeRole(AppUser actor, Long id, Role newRole);

    AppUser assignTeamLead(AppUser actor, Long groundWorkerId, Long teamLeadId);

    /** Removes a team account that has no monitoring records; otherwise the account must be deactivated. */
    void delete(AppUser actor, Long id);
}
