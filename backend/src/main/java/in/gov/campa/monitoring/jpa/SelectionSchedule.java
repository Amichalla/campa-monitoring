package in.gov.campa.monitoring.jpa;

import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

/**
 * Random-selection date configured by the National Authority per State/UT + package + cycle (BRD §4.1).
 * Changing the date needs a reason; every change is kept in {@link SelectionScheduleRevision}.
 */
@Entity
@Table(name = "selection_schedule", uniqueConstraints = @UniqueConstraint(name = "uk_schedule_scope",
        columnNames = { "stateId", "packageNo", "cycle" }))
@Getter
@Setter
public class SelectionSchedule {
    public enum Status { SCHEDULED, EXECUTED, FAILED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Integer stateId;

    private String stateName;

    /** 1 = Package I, 2 = Package II. */
    @Column(nullable = false)
    private Integer packageNo;

    /** Monitoring cycle = APO financial year, e.g. 2024-2025. */
    @Column(nullable = false, length = 12)
    private String cycle;

    @Column(nullable = false)
    private LocalDate selectionDate;

    /** Date set at creation (original) - the current one may be revised. */
    private LocalDate originalDate;

    /** TPM&E entity (FACILITATOR account) mapped to this State/UT + package. */
    private Long entityUserId;

    /** Comma separated log-frame codes in scope (empty = all activities). */
    @Column(length = 400)
    private String logframeCodes;

    /** Share of each activity's works to sample (%). Not used when the works come from an APO package. */
    private int samplePercent = 10;

    /** Generated APO package (Package 1 / Package 2) whose sampled activities form the selection pool. */
    private Long apoPackageId;

    @Column(length = 200)
    private String apoPackageName;

    @Enumerated(EnumType.STRING)
    @Column(length = 12)
    private Status status = Status.SCHEDULED;

    private Long packageId;
    private Long seed;
    private Instant executedAt;

    @Column(length = 600)
    private String lastMessage;

    private int revisionCount;
    private String createdByName;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();
}
