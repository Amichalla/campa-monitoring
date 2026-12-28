package in.gov.campa.monitoring.jpa;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** One OTP sent to both the registered mobile and email before final online submission (BRD §4.6). */
@Entity
@Table(name = "otp_challenge")
@Getter
@Setter
public class OtpChallenge {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 40)
    private String purpose;

    @Column(nullable = false)
    private Long refId;

    @Column(nullable = false)
    private Long userId;

    @Column(nullable = false, length = 100)
    private String codeHash;

    private Instant expiresAt;
    private int attempts;
    private boolean consumed;

    @Column(length = 300)
    private String sentTo;

    private Instant createdAt = Instant.now();
}
