package in.gov.campa.monitoring.serviceImpl;

import java.util.Collection;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.Notification;
import in.gov.campa.monitoring.repository.NotificationRepository;
import in.gov.campa.monitoring.service.NotificationService;

@Service
public class NotificationServiceImpl implements NotificationService {
    private final NotificationRepository notifications;
    private final WebPushSender sender;

    public NotificationServiceImpl(NotificationRepository notifications, WebPushSender sender) {
        this.notifications = notifications;
        this.sender = sender;
    }

    @Transactional
    @Override
    public void notifyUser(AppUser user, String title, String body, String url) {
        if (user == null) return;
        notifyUsers(List.of(user), title, body, url);
    }

    @Transactional
    @Override
    public void notifyUsers(Collection<AppUser> users, String title, String body, String url) {
        notifyEvent(users, null, title, body, url, null, null);
    }

    @Transactional
    @Override
    public void notifyEvent(Collection<AppUser> users, String eventType, String title, String body, String url,
            String stateName, String entityName) {
        java.util.Map<Long, AppUser> byId = new java.util.LinkedHashMap<>();
        users.stream().filter(u -> u != null && u.getId() != null).forEach(u -> byId.putIfAbsent(u.getId(), u));
        List<Long> ids = List.copyOf(byId.keySet());
        for (AppUser u : byId.values()) {
            Notification n = new Notification();
            n.setUserId(u.getId());
            n.setRecipientName(u.getFullName() + (u.getRole() == null ? "" : " (" + u.getRole().getLabel() + ")"));
            n.setTitle(title);
            n.setBody(trim(body));
            n.setUrl(url);
            n.setEventType(eventType);
            n.setStateName(stateName != null ? stateName : u.getStateName());
            n.setEntityName(entityName);
            notifications.save(n);
        }
        if (!ids.isEmpty()) sender.sendToUsers(ids, title, body, url);
    }

    @Transactional
    @Override
    public void broadcast(String title, String body, String url) {
        Notification n = new Notification();
        n.setTitle(title);
        n.setBody(trim(body));
        n.setUrl(url);
        notifications.save(n);
        sender.sendToUsers(null, title, body, url);
    }

    private static String trim(String s) {
        return s == null ? null : s.length() > 990 ? s.substring(0, 990) + "…" : s;
    }
}
