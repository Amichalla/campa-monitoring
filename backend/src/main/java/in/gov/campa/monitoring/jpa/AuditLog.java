package in.gov.campa.monitoring.jpa;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** Portal-wide audit trail of user and system activities (Stage 10). */
@Entity
@Table(name = "audit_log", indexes = {
        @Index(name = "ix_audit_at", columnList = "at"),
        @Index(name = "ix_audit_state", columnList = "stateName"),
        @Index(name = "ix_audit_object", columnList = "objectType,objectId") })
@Getter
@Setter
public class AuditLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Instant at = Instant.now();

    private Long actorId;
    @Column(length = 150)
    private String actorName;
    @Column(length = 30)
    private String actorRole;

    @Column(nullable = false, length = 60)
    private String action;

    @Column(length = 40)
    private String objectType;
    private Long objectId;

    @Column(length = 120)
    private String stateName;
    @Column(length = 200)
    private String entityName;

    @Column(length = 2000)
    private String details;
}
