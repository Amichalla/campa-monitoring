package in.gov.campa.monitoring.serviceImpl;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Security;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import nl.martijndwars.webpush.PushService;
import nl.martijndwars.webpush.Utils;
import org.bouncycastle.jce.ECNamedCurveTable;
import org.bouncycastle.jce.interfaces.ECPrivateKey;
import org.bouncycastle.jce.interfaces.ECPublicKey;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import in.gov.campa.monitoring.config.AppProperties;
import in.gov.campa.monitoring.jpa.AppSetting;
import in.gov.campa.monitoring.jpa.PushSubscriptionEntity;
import in.gov.campa.monitoring.repository.AppSettingRepository;
import in.gov.campa.monitoring.repository.PushSubscriptionRepository;

/**
 * Sends Web Push (VAPID) messages. Works with Chrome/Edge/Firefox/Android and iOS/iPadOS 16.4+
 * when the PWA is installed to the Home Screen. VAPID keys are generated on first start and
 * persisted unless provided through VAPID_PUBLIC_KEY / VAPID_PRIVATE_KEY.
 */
@Component
public class WebPushSender {
    private static final Logger log = LoggerFactory.getLogger(WebPushSender.class);

    private final PushSubscriptionRepository subscriptions;
    private final ObjectMapper mapper;
    private final String publicKey;
    private final PushService push;

    public WebPushSender(AppProperties props, AppSettingRepository settings, PushSubscriptionRepository subscriptions,
            ObjectMapper mapper) throws Exception {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
        this.subscriptions = subscriptions;
        this.mapper = mapper;
        String pub = props.push().publicKey();
        String priv = props.push().privateKey();
        if (pub == null || pub.isBlank() || priv == null || priv.isBlank()) {
            var storedPub = settings.findById("vapid.public").map(AppSetting::getValue).orElse(null);
            var storedPriv = settings.findById("vapid.private").map(AppSetting::getValue).orElse(null);
            if (storedPub == null || storedPriv == null) {
                KeyPairGenerator g = KeyPairGenerator.getInstance("ECDH", BouncyCastleProvider.PROVIDER_NAME);
                g.initialize(ECNamedCurveTable.getParameterSpec("prime256v1"));
                KeyPair kp = g.generateKeyPair();
                Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
                storedPub = b64.encodeToString(Utils.encode((ECPublicKey) kp.getPublic()));
                storedPriv = b64.encodeToString(Utils.encode((ECPrivateKey) kp.getPrivate()));
                settings.save(new AppSetting("vapid.public", storedPub));
                settings.save(new AppSetting("vapid.private", storedPriv));
                log.info("Generated new VAPID key pair for Web Push");
            }
            pub = storedPub;
            priv = storedPriv;
        }
        this.publicKey = pub;
        this.push = new PushService(pub, priv, props.push().subject());
    }

    public String publicKey() {
        return publicKey;
    }

    @Async
    public void sendToUsers(List<Long> userIds, String title, String body, String url) {
        List<PushSubscriptionEntity> targets = userIds == null ? subscriptions.findAll()
                : userIds.stream().flatMap(id -> subscriptions.findByUserId(id).stream()).toList();
        String payload;
        try {
            payload = mapper.writeValueAsString(Map.of("notification", Map.of(
                    "title", title,
                    "body", body == null ? "" : body,
                    "icon", "icons/icon-192x192.png",
                    "badge", "icons/icon-72x72.png",
                    "data", Map.of("url", url == null ? "/" : url,
                            "onActionClick", Map.of("default", Map.of("operation", "navigateLastFocusedOrOpen",
                                    "url", url == null ? "/" : url))))));
        } catch (Exception e) {
            return;
        }
        for (PushSubscriptionEntity s : targets) {
            try {
                var n = new nl.martijndwars.webpush.Notification(s.getEndpoint(), s.getP256dh(), s.getAuth(), payload);
                var res = push.send(n);
                int code = res.getStatusLine().getStatusCode();
                if (code == 404 || code == 410) subscriptions.deleteByEndpoint(s.getEndpoint());
            } catch (Exception e) {
                log.debug("Push failed for {}: {}", s.getEndpoint(), e.getMessage());
            }
        }
    }
}
