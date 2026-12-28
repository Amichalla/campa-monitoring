package in.gov.campa.monitoring.jpa.apo;

import java.time.Instant;

import in.gov.campa.monitoring.constant.ApoEnums.JobStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * One row per state: synchronisation status, queue entry and state-level lock in one. A sync is claimed by an atomic
 * conditional UPDATE (PENDING and due, or RUNNING with an expired lease), so at most one sync per state runs
 * cluster-wide while different states run in parallel.
 */
@Entity
@Table(name = "progress_sync_status", indexes = @Index(name = "ix_sync_status_claim", columnList = "status, nextAttemptAt"))
@Getter
@Setter
public class ProgressSyncStatus {
    @Id
    private Integer stateId;

    /** Null = never requested. */
    @Enumerated(EnumType.STRING)
    @Column(length = 12)
    private JobStatus status;

    @Column(length = 30)
    private String triggerType;

    @Column(length = 120)
    private String leaseOwner;
    private Instant leaseUntil;

    private int attempts;
    private Instant nextAttemptAt;

    /** Set when a rule version added coverage after this state's last successful sync. */
    private boolean resyncRequired;

    private Long requestedBy;
    private Instant requestedAt;

    private Instant lastSuccessAt;
    private Long lastSuccessRuleVersionId;
    private Long lastSuccessRunId;
    private Long lastRunId;

    @Column(length = 2000)
    private String lastError;

    private Instant updatedAt;
}
