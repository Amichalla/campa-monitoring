package in.gov.campa.monitoring.serviceImpl;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.MonitoringPackage;
import in.gov.campa.monitoring.jpa.PackageEvent;
import in.gov.campa.monitoring.repository.PackageEventRepository;
import in.gov.campa.monitoring.repository.UserRepository;
import in.gov.campa.monitoring.service.NotificationService;
import in.gov.campa.monitoring.service.PackageEventService;

/** Audit trail + notifications. Notifications go to the TPM&E entity and the State only - never National (BRD §7). */
@Service
public class PackageEventServiceImpl implements PackageEventService {
    private final PackageEventRepository events;
    private final NotificationService notifications;
    private final UserRepository users;

    public PackageEventServiceImpl(PackageEventRepository events, NotificationService notifications, UserRepository users) {
        this.events = events;
        this.notifications = notifications;
        this.users = users;
    }

    @Transactional
    @Override
    public PackageEvent record(Long packageId, Long scheduleId, String action, String detail, AppUser actor) {
        PackageEvent e = new PackageEvent();
        e.setPackageId(packageId);
        e.setScheduleId(scheduleId);
        e.setAction(action);
        e.setDetail(detail != null && detail.length() > 1990 ? detail.substring(0, 1990) : detail);
        if (actor != null) {
            e.setActorId(actor.getId());
            e.setActorName(actor.getFullName());
            e.setActorRole(actor.getRole().name());
        } else {
            e.setActorName("System");
            e.setActorRole("SYSTEM");
        }
        return events.save(e);
    }

    @Transactional
    @Override
    public void notifyParties(MonitoringPackage p, boolean entity, boolean state, String title, String body) {
        List<AppUser> to = new ArrayList<>();
        if (entity && p.getEntityUserId() != null) users.findById(p.getEntityUserId()).ifPresent(to::add);
        if (state && p.getStateName() != null)
            to.addAll(users.findByRoleAndStateNameIgnoreCaseAndActiveTrue(Role.STATE_REVIEWER, p.getStateName()));
        notifications.notifyUsers(to, title, body, "/packages/" + p.getId());
    }
}
