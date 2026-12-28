package in.gov.campa.monitoring.security;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.repository.UserRepository;

@Component
public class CurrentUser {
    private final UserRepository users;

    public CurrentUser(UserRepository users) {
        this.users = users;
    }

    public Long idOrNull() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        return a != null && a.getPrincipal() instanceof Long id ? id : null;
    }

    public AppUser get() {
        Long id = idOrNull();
        if (id == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "Login required");
        AppUser u = users.findById(id).orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Login required"));
        requireAccess(u);
        return u;
    }

    /** Rejects disabled accounts and accounts whose Monitoring Entity access is disabled or suspended. */
    public static void requireAccess(AppUser u) {
        if (!u.isActive()) {
            if (u.getRole() == in.gov.campa.monitoring.constant.Role.FACILITATOR && u.getAssignmentId() != null
                    && u.getLastLoginAt() == null && u.getAccessSuspendedReason() == null)
                throw new ApiException(HttpStatus.UNAUTHORIZED,
                        "Your Monitoring Entity assignment is not activated yet by the State/UT Authority");
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Account is disabled");
        }
        if (u.isAccessSuspended())
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Monitoring Entity access is disabled"
                    + (u.getAccessSuspendedReason() == null ? "" : ": " + u.getAccessSuspendedReason()));
    }

    public AppUser getOrNull() {
        Long id = idOrNull();
        return id == null ? null : users.findById(id).orElse(null);
    }
}
