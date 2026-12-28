package in.gov.campa.monitoring.jpa.apo;

import java.math.BigDecimal;
import java.time.Instant;

import in.gov.campa.monitoring.constant.ApoEnums.SourceStatus;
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
 * Master record of one PARIVESH progress activity line ({@code activity_list[]} of an APO work) that matched an active
 * rule. Identity is the authoritative PARIVESH activity-line id; it is stored once and reused by every package of every
 * reference financial year. Package membership is never stored here. Written only through the bulk upsert DAO.
 */
@Entity
@Table(name = "progress_activities",
        uniqueConstraints = @UniqueConstraint(name = "uq_progress_external_id", columnNames = "external_progress_id"),
        indexes = {
                @Index(name = "ix_progress_classification",
                        columnList = "stateId, subActivityId, workTypeId, activityTypeId, activityId, originalFyStart"),
                @Index(name = "ix_progress_state_id", columnList = "stateId, id"),
                @Index(name = "ix_progress_state_seen", columnList = "stateId, lastSeenRunId") })
@Getter
@Setter
public class ProgressActivity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** PARIVESH activity_list[].id. */
    @Column(nullable = false)
    private Long externalProgressId;

    @Column(nullable = false)
    private Long workId;

    @Column(length = 60)
    private String workCode;

    @Column(nullable = false)
    private Integer stateId;

    private Integer divId;

    @Column(length = 200)
    private String divisionName;

    @Column(nullable = false)
    private Integer activityId;

    @Column(nullable = false)
    private Integer subActivityId;

    @Column(nullable = false)
    private Integer workTypeId;

    @Column(nullable = false)
    private Long activityTypeId;

    @Column(length = 500)
    private String activityName;

    /** PARIVESH financial_year of the work, e.g. "2025-2026" (YEAR 0). */
    @Column(nullable = false, length = 9)
    private String originalFinancialYear;

    /** Start year of {@link #originalFinancialYear}; used for age arithmetic in SQL. */
    @Column(nullable = false)
    private Integer originalFyStart;

    /** Category of the rule matched at the last sync (informational; generation re-derives it from the rule version). */
    @Column(nullable = false, length = 20)
    private String workCategory;

    private Long matchedRuleCombinationId;

    @Column(precision = 20, scale = 4)
    private BigDecimal quantity;
    @Column(precision = 20, scale = 2)
    private BigDecimal costing;
    @Column(precision = 20, scale = 2)
    private BigDecimal fundNationalCampa;
    @Column(precision = 20, scale = 2)
    private BigDecimal utilisedFund;
    @Column(precision = 20, scale = 4)
    private BigDecimal approvedPhysicalHa;
    @Column(precision = 20, scale = 4)
    private BigDecimal activityCarriedOutHa;

    /** SHA-256 of the source fields; unchanged records are detected without column-by-column comparison. */
    @Column(nullable = false, length = 64)
    private String contentHash;

    /** Incremented on every source change; package mappings record the version they were built from. */
    @Column(nullable = false)
    private Integer rowVersion = 1;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SourceStatus sourceStatus = SourceStatus.ACTIVE;

    private Long lastSeenRunId;

    /** PARIVESH does not expose a modification timestamp; kept for sources that do. */
    private Instant sourceUpdatedAt;

    private Instant lastSyncedAt;
    private Instant createdAt;
    private Instant updatedAt;
}
