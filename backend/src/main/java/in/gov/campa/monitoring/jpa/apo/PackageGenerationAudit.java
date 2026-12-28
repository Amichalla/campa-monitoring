package in.gov.campa.monitoring.jpa.apo;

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

/** Append-only audit trail of package generation (request, dedup hit, sync wait, chunks, completion, failure). */
@Entity
@Table(name = "package_generation_audit", indexes = @Index(name = "ix_generation_audit_job", columnList = "jobId, id"))
@Getter
@Setter
public class PackageGenerationAudit {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long jobId;
    private Long packageId;

    @Column(nullable = false, length = 40)
    private String event;

    @Column(length = 2000)
    private String detail;

    private Long actorUserId;
    private Instant createdAt = Instant.now();
}
