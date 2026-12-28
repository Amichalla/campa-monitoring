package in.gov.campa.monitoring.controller.apo;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.security.CurrentUser;
import in.gov.campa.monitoring.serviceImpl.apo.ApoStates;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Row-level access for state-scoped APO endpoints: national roles see all states, State/UT users only their own. */
@Component
@RequiredArgsConstructor
public class ApoAccess {
    private final CurrentUser current;

    public AppUser requireState(Integer stateId) {
        AppUser u = current.get();
        if (u.getRole() != null && u.getRole().isNational()) return u;
        if (u.getRole() == Role.STATE_REVIEWER && stateId != null && stateId.equals(ApoStates.idOf(u.getStateName()))) return u;
        throw ApiException.forbidden("No access to state " + stateId);
    }

    public Long userId() {
        return current.idOrNull();
    }
}
