package in.gov.campa.monitoring.jpa;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** Every email / WhatsApp message the portal sends, with its delivery result. */
@Entity
@Table(name = "outbound_message", indexes = @Index(name = "ix_outbound_at", columnList = "createdAt"))
@Getter
@Setter
public class OutboundMessage {
    public enum Channel { EMAIL, WHATSAPP }

    public enum Status { SENT, LOGGED, FAILED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Channel channel;

    @Column(length = 60)
    private String template;

    private Long recipientUserId;

    @Column(length = 150)
    private String recipient;

    @Column(length = 300)
    private String subject;

    @Lob
    @Column(columnDefinition = "TEXT")
    private String body;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private Status status;

    @Column(length = 500)
    private String error;

    private Instant createdAt = Instant.now();
}
