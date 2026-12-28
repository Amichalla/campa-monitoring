package in.gov.campa.monitoring.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.FieldSession;
import in.gov.campa.monitoring.repository.FieldSessionRepository;
import in.gov.campa.monitoring.repository.UserRepository;

/** Field-day sessions of Field Enumerators (Session Start / Session End). */
@Service
public class FieldSessionService {
    public record GeoPoint(Double latitude, Double longitude, Double accuracy, Long packageId, String notes) {}

    private final FieldSessionRepository sessions;
    private final UserRepository users;
    private final AuditService audit;

    public FieldSessionService(FieldSessionRepository sessions, UserRepository users, AuditService audit) {
        this.sessions = sessions;
        this.users = users;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public FieldSession current(AppUser actor) {
        return sessions.findFirstByUserIdAndEndedAtIsNullOrderByStartedAtDesc(actor.getId()).orElse(null);
    }

    @Transactional
    public FieldSession start(AppUser actor, GeoPoint p) {
        requireFieldUser(actor);
        if (current(actor) != null) throw ApiException.badRequest("A field-day session is already running - end it first");
        FieldSession s = new FieldSession();
        s.setUserId(actor.getId());
        s.setUserName(actor.getFullName());
        s.setStateName(actor.getStateName());
        s.setStartedAt(Instant.now());
        if (p != null) {
            s.setStartLatitude(p.latitude());
            s.setStartLongitude(p.longitude());
            s.setStartAccuracy(p.accuracy());
            s.setPackageId(p.packageId());
        }
        s = sessions.save(s);
        audit.record(actor, "SESSION_START", "FIELD_SESSION", s.getId(), actor.getStateName(), actor.getOrganisation(), gps(p));
        return s;
    }

    @Transactional
    public FieldSession end(AppUser actor, GeoPoint p) {
        requireFieldUser(actor);
        FieldSession s = current(actor);
        if (s == null) throw ApiException.badRequest("No field-day session is running");
        s.setEndedAt(Instant.now());
        if (p != null) {
            s.setEndLatitude(p.latitude());
            s.setEndLongitude(p.longitude());
            s.setEndAccuracy(p.accuracy());
            s.setNotes(p.notes());
        }
        audit.record(actor, "SESSION_END", "FIELD_SESSION", s.getId(), actor.getStateName(), actor.getOrganisation(), gps(p));
        return s;
    }

    /** Called when a form is submitted so the session shows its output. */
    @Transactional
    public void countSubmission(AppUser actor) {
        if (actor == null) return;
        sessions.findFirstByUserIdAndEndedAtIsNullOrderByStartedAtDesc(actor.getId())
                .ifPresent(s -> s.setFormsSubmitted(s.getFormsSubmitted() + 1));
    }

    /** Own sessions; Team Leads see their team, Portal Facilitators their whole entity. */
    @Transactional(readOnly = true)
    public List<FieldSession> list(AppUser actor, int limit) {
        PageRequest page = PageRequest.of(0, Math.min(Math.max(limit, 1), 500));
        List<Long> ids = new ArrayList<>();
        ids.add(actor.getId());
        if (actor.getRole() == Role.TEAM_LEAD) users.findByTeamLeadIdOrderByFullNameAsc(actor.getId()).forEach(u -> ids.add(u.getId()));
        else if (actor.getRole() == Role.FACILITATOR) users.findByFacilitatorId(actor.getId()).forEach(u -> ids.add(u.getId()));
        else if (actor.getRole() != Role.GROUND_WORKER) throw ApiException.forbidden("Field sessions are visible to the Monitoring Entity team only");
        return sessions.findByUserIdInOrderByStartedAtDesc(ids, page);
    }

    private static void requireFieldUser(AppUser actor) {
        if (actor.getRole() != Role.GROUND_WORKER && actor.getRole() != Role.TEAM_LEAD)
            throw ApiException.forbidden("Only Field Enumerators (and Team Leads in the field) start field-day sessions");
    }

    private static String gps(GeoPoint p) {
        return p == null || p.latitude() == null ? "GPS not available"
                : String.format("GPS %.6f, %.6f%s", p.latitude(), p.longitude(), p.accuracy() == null ? "" : String.format(" (+/-%.0f m)", p.accuracy()));
    }
}
