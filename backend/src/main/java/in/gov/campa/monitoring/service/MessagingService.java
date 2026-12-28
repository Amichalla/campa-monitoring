package in.gov.campa.monitoring.service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.fasterxml.jackson.databind.ObjectMapper;

import in.gov.campa.monitoring.jpa.OutboundMessage;
import in.gov.campa.monitoring.repository.OutboundMessageRepository;
import jakarta.annotation.PreDestroy;

/**
 * Email and WhatsApp delivery. Every message is stored in {@code outbound_message}; delivery runs after the business
 * transaction commits so a slow gateway never blocks or rolls back the portal action.
 * <ul>
 * <li>Email uses Spring Mail when {@code spring.mail.host} is configured.</li>
 * <li>WhatsApp posts {@code {"to": mobile, "message": text}} to {@code app.whatsapp.api-url} with a bearer token.</li>
 * </ul>
 * Without a gateway the message is only logged (status LOGGED) so the flow can be tested locally.
 */
@Service
public class MessagingService {
    private static final Logger log = LoggerFactory.getLogger(MessagingService.class);

    private final OutboundMessageRepository messages;
    private final ObjectProvider<JavaMailSender> mail;
    private final ObjectMapper json;
    private final String mailFrom;
    private final String whatsappUrl;
    private final String whatsappToken;
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public MessagingService(OutboundMessageRepository messages, ObjectProvider<JavaMailSender> mail, ObjectMapper json,
            @Value("${app.mail.from:no-reply@campa.gov.in}") String mailFrom,
            @Value("${app.whatsapp.api-url:}") String whatsappUrl,
            @Value("${app.whatsapp.token:}") String whatsappToken) {
        this.messages = messages;
        this.mail = mail;
        this.json = json;
        this.mailFrom = mailFrom;
        this.whatsappUrl = whatsappUrl;
        this.whatsappToken = whatsappToken;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }

    public boolean emailEnabled() {
        return mail.getIfAvailable() != null;
    }

    public boolean whatsappEnabled() {
        return whatsappUrl != null && !whatsappUrl.isBlank();
    }

    /**
     * Sends an email. {@code storedBody} is what is kept in the message log (pass a masked copy when the body holds a
     * password); null stores {@code body} as is.
     */
    public void email(Long userId, String to, String template, String subject, String body, String storedBody) {
        if (to == null || to.isBlank()) return;
        OutboundMessage m = save(OutboundMessage.Channel.EMAIL, userId, to.trim(), template, subject,
                storedBody == null ? body : storedBody);
        afterCommit(() -> deliverEmail(m.getId(), to.trim(), subject, body));
    }

    /** Sends a short WhatsApp message. Never pass passwords, Aadhaar or other sensitive data. */
    public void whatsapp(Long userId, String mobile, String template, String text) {
        String to = normaliseMobile(mobile);
        if (to == null) return;
        OutboundMessage m = save(OutboundMessage.Channel.WHATSAPP, userId, to, template, null, text);
        afterCommit(() -> deliverWhatsapp(m.getId(), to, text));
    }

    private OutboundMessage save(OutboundMessage.Channel channel, Long userId, String to, String template, String subject,
            String body) {
        OutboundMessage m = new OutboundMessage();
        m.setChannel(channel);
        m.setRecipientUserId(userId);
        m.setRecipient(to);
        m.setTemplate(template);
        m.setSubject(subject);
        m.setBody(body);
        m.setStatus(OutboundMessage.Status.LOGGED);
        return messages.save(m);
    }

    private void afterCommit(Runnable task) {
        Runnable async = () -> executor.submit(() -> {
            try {
                task.run();
            } catch (RuntimeException e) {
                log.warn("Message delivery failed: {}", e.getMessage());
            }
        });
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    async.run();
                }
            });
        } else {
            async.run();
        }
    }

    private void deliverEmail(Long id, String to, String subject, String body) {
        JavaMailSender sender = mail.getIfAvailable();
        if (sender == null) {
            log.info("[email not configured] to={} subject={}", to, subject);
            return;
        }
        try {
            SimpleMailMessage msg = new SimpleMailMessage();
            msg.setFrom(mailFrom);
            msg.setTo(to);
            msg.setSubject(subject);
            msg.setText(body);
            sender.send(msg);
            mark(id, OutboundMessage.Status.SENT, null);
        } catch (RuntimeException e) {
            mark(id, OutboundMessage.Status.FAILED, e.getMessage());
        }
    }

    private void deliverWhatsapp(Long id, String to, String text) {
        if (!whatsappEnabled()) {
            log.info("[whatsapp not configured] to={} text={}", to, text);
            return;
        }
        try {
            HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(whatsappUrl)).timeout(Duration.ofSeconds(20))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("to", to, "message", text))));
            if (whatsappToken != null && !whatsappToken.isBlank()) req.header("Authorization", "Bearer " + whatsappToken);
            HttpResponse<String> res = http.send(req.build(), HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 == 2) mark(id, OutboundMessage.Status.SENT, null);
            else mark(id, OutboundMessage.Status.FAILED, "HTTP " + res.statusCode() + ": " + res.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            mark(id, OutboundMessage.Status.FAILED, "Interrupted");
        } catch (Exception e) {
            mark(id, OutboundMessage.Status.FAILED, e.getMessage());
        }
    }

    private void mark(Long id, OutboundMessage.Status status, String error) {
        messages.findById(id).ifPresent(m -> {
            m.setStatus(status);
            m.setError(error == null ? null : error.length() > 490 ? error.substring(0, 490) : error);
            messages.save(m);
        });
    }

    /** Indian mobile numbers become 91XXXXXXXXXX; anything that is not a phone number is ignored. */
    static String normaliseMobile(String mobile) {
        if (mobile == null) return null;
        String digits = mobile.replaceAll("\\D", "");
        if (digits.length() == 10) return "91" + digits;
        if (digits.length() == 12 && digits.startsWith("91")) return digits;
        return digits.length() >= 10 ? digits : null;
    }
}
