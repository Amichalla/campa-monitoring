package in.gov.campa.monitoring.controller;

import org.springframework.http.ResponseEntity;
import in.gov.campa.monitoring.dto.ApiResponse;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.Notification;
import in.gov.campa.monitoring.jpa.PushSubscriptionEntity;
import in.gov.campa.monitoring.repository.NotificationRepository;
import in.gov.campa.monitoring.repository.PushSubscriptionRepository;
import in.gov.campa.monitoring.security.CurrentUser;
import in.gov.campa.monitoring.service.NotificationService;
import in.gov.campa.monitoring.serviceImpl.WebPushSender;

/** REST controller for Push operations. */
@RestController
@RequestMapping("/api")
public class PushController {
    private final WebPushSender sender;
    private final PushSubscriptionRepository subscriptions;
    private final NotificationRepository notifications;
    private final NotificationService notificationService;
    private final CurrentUser current;
    /** Creates the Push controller and initializes its dependencies. */

    public PushController(WebPushSender sender, PushSubscriptionRepository subscriptions,
            NotificationRepository notifications, NotificationService notificationService, CurrentUser current) {
        this.sender = sender;
        this.subscriptions = subscriptions;
        this.notifications = notifications;
        this.notificationService = notificationService;
        this.current = current;
    }

    /** Handles the public key operation. */
    @GetMapping("/push/public-key")
    public ResponseEntity<ApiResponse<Map<String, String>>> publicKey() {
        try {
            return ApiResponse.ok(Map.of("publicKey", sender.publicKey()));
        } catch (Exception ex) {
            return ApiResponse.fail("PushController.publicKey", ex);
        }
    }

    public record Keys(String p256dh, String auth) {}

    public record SubscriptionRequest(String endpoint, Keys keys) {}

    /** Handles the subscribe operation. */
    @PostMapping("/push/subscribe")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> subscribe(@RequestBody SubscriptionRequest req,
            @RequestHeader(value = "User-Agent", required = false) String ua) {
        try {
            if (req.endpoint() == null || req.keys() == null) throw ApiException.badRequest("Invalid subscription");
            PushSubscriptionEntity s = subscriptions.findByEndpoint(req.endpoint()).orElseGet(PushSubscriptionEntity::new);
            s.setEndpoint(req.endpoint());
            s.setP256dh(req.keys().p256dh());
            s.setAuth(req.keys().auth());
            s.setUserId(current.idOrNull());
            s.setUserAgent(ua == null ? null : ua.substring(0, Math.min(250, ua.length())));
            subscriptions.save(s);
            return ApiResponse.ok(Map.of("subscribed", true));
        } catch (Exception ex) {
            return ApiResponse.fail("PushController.subscribe", ex);
        }
    }

    /** Handles the unsubscribe operation. */
    @PostMapping("/push/unsubscribe")
    public ResponseEntity<ApiResponse<Void>> unsubscribe(@RequestBody SubscriptionRequest req) {
        try {
            if (req.endpoint() != null) subscriptions.deleteByEndpoint(req.endpoint());
            return ApiResponse.ok(null);
        } catch (Exception ex) {
            return ApiResponse.fail("PushController.unsubscribe", ex);
        }
    }

    /** Handles the test operation. */
    @PostMapping("/push/test")
    public ResponseEntity<ApiResponse<Map<String, Object>>> test() {
        try {
            var me = current.get();
            notificationService.notifyUser(me, "Test notification", "Push notifications are working on this device.",
                    "/dashboard");
            return ApiResponse.ok(Map.of("sent", true));
        } catch (Exception ex) {
            return ApiResponse.fail("PushController.test", ex);
        }
    }

    public record BroadcastRequest(String title, String body, String url) {}

    /** Handles the broadcast operation. */
    @PostMapping("/push/broadcast")
    public ResponseEntity<ApiResponse<Map<String, Object>>> broadcast(@RequestBody BroadcastRequest req) {
        try {
            var me = current.get();
            if (!me.getRole().isNational()) throw ApiException.forbidden("Only National users can broadcast");
            notificationService.broadcast(req.title(), req.body(), req.url());
            return ApiResponse.ok(Map.of("sent", true));
        } catch (Exception ex) {
            return ApiResponse.fail("PushController.broadcast", ex);
        }
    }

    /** Handles the list operation. */
    @GetMapping("/notifications")
    public ResponseEntity<ApiResponse<Map<String, Object>>> list() {
        try {
            Long id = current.get().getId();
            List<Notification> items = notifications.forUser(id, PageRequest.of(0, 50));
            return ApiResponse.ok(Map.of("items", items, "unread", notifications.unread(id)));
        } catch (Exception ex) {
            return ApiResponse.fail("PushController.list", ex);
        }
    }

    /** Handles the read operation. */
    @PostMapping("/notifications/{id}/read")
    @Transactional
    public ResponseEntity<ApiResponse<Void>> read(@PathVariable Long id) {
        try {
            Long me = current.get().getId();
            notifications.findById(id).filter(n -> me.equals(n.getUserId())).ifPresent(n -> n.setRead(true));
            return ApiResponse.ok(null);
        } catch (Exception ex) {
            return ApiResponse.fail("PushController.read", ex);
        }
    }

    /** Handles the read all operation. */
    @PostMapping("/notifications/read-all")
    @Transactional
    public ResponseEntity<ApiResponse<Void>> readAll() {
        try {
            notifications.markAllRead(current.get().getId());
            return ApiResponse.ok(null);
        } catch (Exception ex) {
            return ApiResponse.fail("PushController.readAll", ex);
        }
    }

    /** Handles the delete operation. */
    @DeleteMapping("/notifications/{id}")
    @Transactional
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        try {
            var me = current.get();
            notifications.findById(id)
                    .filter(n -> me.getId().equals(n.getUserId()) || me.getRole() == Role.NATIONAL_ADMIN)
                    .ifPresent(notifications::delete);
            return ApiResponse.ok(null);
        } catch (Exception ex) {
            return ApiResponse.fail("PushController.delete", ex);
        }
    }
}
