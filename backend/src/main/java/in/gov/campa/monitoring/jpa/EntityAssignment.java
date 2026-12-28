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
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.Setter;

/**
 * State/UT contract with a Monitoring Entity and the resulting assignment (Stages 2 to 4 and 10).
 * Holds the work order and contract details, the monitoring percentage, the packages allocated to the entity, the
 * Portal Facilitator account and the access status (Draft, Active, Suspended, Disabled, Closed).
 */
@Entity
@Table(name = "entity_assignment", indexes = {
        @Index(name = "ix_assignment_state", columnList = "stateName"),
        @Index(name = "ix_assignment_entity", columnList = "entityId"),
        @Index(name = "ix_assignment_facilitator", columnList = "facilitatorUserId") })
@Getter
@Setter
public class EntityAssignment {
    public enum Status {
        DRAFT("Draft"), ACTIVE("Active"), SUSPENDED("Suspended"), DISABLED("Disabled"), CLOSED("Closed");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    /** Minimum share of works that must be monitored; States/UTs may only increase it. */
    public static final int MIN_MONITORING_PERCENT = 50;
    /** Contract tenure used when the State does not enter an end date. */
    public static final int DEFAULT_TENURE_YEARS = 3;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version
    private long rowVersion;

    private Integer stateId;

    @Column(nullable = false, length = 120)
    private String stateName;

    @Column(nullable = false)
    private Long entityId;

    @Column(length = 200)
    private String entityName;

    /** Entity details recorded by the State for this engagement. */
    @Column(length = 150)
    private String contactPerson;
    @Column(length = 150)
    private String contactEmail;
    @Column(length = 20)
    private String contactMobile;
    @Column(length = 500)
    private String contactAddress;

    @Column(length = 80)
    private String workOrderNo;
    private LocalDate workOrderDate;
    private Long workOrderFileId;

    @Column(length = 80)
    private String contractNo;
    private LocalDate contractDate;
    private Long contractFileId;
    private Double contractValue;

    private LocalDate startDate;
    private LocalDate endDate;

    private int monitoringPercent = MIN_MONITORING_PERCENT;

    /** Packages allocated to the entity: "1", "2" or "1,2". */
    @Column(length = 10)
    private String packageNos;

    /** Monitoring cycle (financial year) of the allocation, e.g. 2025-2026. */
    @Column(length = 12)
    private String cycle;

    private Long facilitatorUserId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Status status = Status.DRAFT;

    @Column(length = 1000)
    private String statusReason;
    private LocalDate effectiveDate;

    /** Contract expiry alerts already sent: e.g. "30,15,5,EXPIRED". */
    @Column(length = 40)
    private String remindersSent;

    @Column(length = 1000)
    private String remarks;

    private Long createdById;
    private String createdByName;
    private Instant createdAt = Instant.now();
    private Instant submittedAt;
    private Instant activatedAt;
    private Instant closedAt;
    private Instant updatedAt = Instant.now();
}
