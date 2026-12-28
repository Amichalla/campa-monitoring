package in.gov.campa.monitoring.dto;

import java.time.Instant;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.jpa.AppUser;

public record UserDto(
        Long id,
        String username,
        String fullName,
        String email,
        String mobile,
        String designation,
        String organisation,
        Role role,
        String roleLabel,
        String source,
        String stateName,
        String divisionName,
        Long facilitatorId,
        String facilitatorName,
        Long teamLeadId,
        String teamLeadName,
        boolean active,
        Instant createdAt,
        Instant lastLoginAt,
        String aadhaarMasked,
        Long photoId,
        Long assignmentId,
        boolean accessSuspended,
        String accessSuspendedReason,
        String blockedReason,
        Instant blockedAt,
        String blockedByName) {
    public static UserDto of(AppUser u) {
        AppUser f = u.getFacilitator();
        AppUser t = u.getTeamLead();
        return new UserDto(u.getId(), u.getUsername(), u.getFullName(), u.getEmail(), u.getMobile(),
                u.getDesignation(), u.getOrganisation(), u.getRole(), u.getRole().getLabel(),
                u.getSource() == null ? "LOCAL" : u.getSource().name(), u.getStateName(), u.getDivisionName(),
                f == null ? null : f.getId(), f == null ? null : f.getFullName(),
                t == null ? null : t.getId(), t == null ? null : t.getFullName(),
                u.isActive(), u.getCreatedAt(), u.getLastLoginAt(), u.getAadhaarMasked(), u.getPhotoId(),
                u.getAssignmentId(), u.isAccessSuspended(), u.getAccessSuspendedReason(),
                u.getBlockedReason(), u.getBlockedAt(), u.getBlockedByName());
    }
}
