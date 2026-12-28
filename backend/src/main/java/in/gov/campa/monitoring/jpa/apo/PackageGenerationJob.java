package in.gov.campa.monitoring.jpa.apo;

import java.time.Instant;

import in.gov.campa.monitoring.constant.ApoEnums.JobStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

/**
 * Database-backed package generation job. {@code idempotencyKey} = hash(state, reference FY, rule version, policy
 * version, data watermark) makes equivalent requests resolve to one job; {@code clientRequestKey} makes retried HTTP
 * requests (Idempotency-Key header) return the original job.
 */
@Entity
@Table(name = "package_generation_jobs",
        uniqueConstraints = { @UniqueConstraint(name = "uq_generation_idempotency", columnNames = "idempotency_key"),
                @UniqueConstraint(name = "uq_generation_client_key", columnNames = "client_request_key") },
        indexes = { @Index(name = "ix_generation_claim", columnList = "status, nextAttemptAt"),
                @Index(name = "ix_generation_state", columnList = "stateId, referenceFinancialYear, id") })
@Getter
@Setter
public class PackageGenerationJob {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String idempotencyKey;

    @Column(length = 100)
    private String clientRequestKey;

    @Column(nullable = false)
    private Integer stateId;

    @Column(nullable = false, length = 9)
    private String referenceFinancialYear;

    /** Rule version the packages are built with (pinned when generation starts). */
    private Long ruleVersionId;
    private Long policyVersionId;
    /** Last successful sync run of the state the request was keyed on. */
    private Long dataWatermarkRunId;
    /** Share of each activity type kept in the packages (fixed when the job is requested). */
    @Column(columnDefinition = "integer default 100 not null")
    private int samplePercent = 100;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private JobStatus status = JobStatus.PENDING;

    /** Current step: QUEUED, WAITING_FOR_SYNC, GENERATING, DONE. */
    @Column(length = 40)
    private String phase;

    private int attempts;
    private Instant nextAttemptAt;

    @Column(length = 120)
    private String leaseOwner;
    private Instant leaseUntil;

    /** Highest progress_activities.id already mapped; a restarted job resumes after it. */
    private Long checkpointProgressId;
    private Long maxProgressId;

    private long package1Count;
    private long package2Count;

    /** Generated from local data older than the freshness policy because the re-sync failed. */
    private boolean staleData;

    @Column(length = 2000)
    private String error;

    private Long requestedBy;
    private Instant createdAt;
    private Instant startedAt;
    private Instant finishedAt;
    private Instant updatedAt;
}
