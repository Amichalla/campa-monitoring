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

/** Audit row of one state synchronisation run with its filtering funnel counts. */
@Entity
@Table(name = "progress_sync_runs", indexes = @Index(name = "ix_sync_run_state", columnList = "stateId, id"))
@Getter
@Setter
public class ProgressSyncRun {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Integer stateId;

    @Column(nullable = false)
    private Long ruleVersionId;

    /** RUNNING, COMPLETED, FAILED. */
    @Column(nullable = false, length = 12)
    private String status;

    @Column(length = 30)
    private String triggerType;

    @Column(length = 120)
    private String workerId;

    private long worksRead;
    private long recordsRead;
    private long excludedByMarker;
    private long excludedByRule;
    private long notMatched;
    private long matched;
    private long inserted;
    private long updated;
    private long unchanged;
    private long skippedMissingId;
    private long skippedInvalid;
    private long markedMissing;
    private long batches;

    @Column(length = 2000)
    private String error;

    private Instant startedAt;
    private Instant finishedAt;
}
