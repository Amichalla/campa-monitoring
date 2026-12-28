package in.gov.campa.monitoring.jpa;

import java.time.Instant;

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
 * Monitoring Entity master list maintained by the National Authority (Stage 1). States/UTs pick an approved entity
 * from this list when they record a contract (Stage 2). National can disable / enable an entity with a reason, an
 * approval letter and supporting documents (National oversight).
 */
@Entity
@Table(name = "monitoring_entity", uniqueConstraints = @UniqueConstraint(name = "uk_monitoring_entity_name", columnNames = "name"))
@Getter
@Setter
public class MonitoringEntity {
    public enum Status { ENABLED, DISABLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String name;

    /** e.g. Government institution, University, Private agency, NGO. */
    @Column(length = 80)
    private String entityType;

    @Column(length = 80)
    private String registrationNo;

    @Column(length = 20)
    private String panNo;

    @Column(length = 20)
    private String gstNo;

    @Column(length = 500)
    private String address;

    @Column(length = 150)
    private String contactPerson;

    @Column(length = 150)
    private String email;

    @Column(length = 20)
    private String mobile;

    @Column(length = 200)
    private String website;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Status status = Status.ENABLED;

    @Column(length = 1000)
    private String statusReason;

    /** Approval letter from the National Authority for the latest enable / disable action. */
    private Long approvalLetterId;

    /** Comma separated attachment ids of supporting documents for the latest enable / disable action. */
    @Column(length = 500)
    private String documentIds;

    private Instant statusChangedAt;
    private String statusChangedByName;

    private String createdByName;

    /** State/UT whose authority added the entity; null for entities added by the National Authority. */
    @Column(length = 120)
    private String createdByStateName;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();
}
