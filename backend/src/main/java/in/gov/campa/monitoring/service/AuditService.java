package in.gov.campa.monitoring.service;

import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.AuditLog;
import in.gov.campa.monitoring.repository.AuditLogRepository;

/** Writes and reads the portal audit trail (logs of user and system activities). */
@Service
public class AuditService {
    private final AuditLogRepository logs;

    public AuditService(AuditLogRepository logs) {
        this.logs = logs;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public AuditLog record(AppUser actor, String action, String objectType, Long objectId, String stateName,
            String entityName, String details) {
        AuditLog a = new AuditLog();
        if (actor != null) {
            a.setActorId(actor.getId());
            a.setActorName(actor.getFullName());
            a.setActorRole(actor.getRole() == null ? null : actor.getRole().name());
        } else {
            a.setActorName("System");
            a.setActorRole("SYSTEM");
        }
        a.setAction(action);
        a.setObjectType(objectType);
        a.setObjectId(objectId);
        a.setStateName(stateName);
        a.setEntityName(cut(entityName, 200));
        a.setDetails(cut(details, 2000));
        return logs.save(a);
    }

    @Transactional(readOnly = true)
    public List<AuditLog> search(String stateName, String objectType, Long objectId, String q, int limit) {
        return logs.search(blank(stateName) ? null : stateName.trim(), blank(objectType) ? null : objectType.trim(), objectId,
                blank(q) ? null : q.trim(), PageRequest.of(0, Math.min(Math.max(limit, 1), 1000)));
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
