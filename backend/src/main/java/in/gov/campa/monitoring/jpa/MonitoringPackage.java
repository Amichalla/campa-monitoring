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

import in.gov.campa.monitoring.constant.PackageStatus;

/** A State/UT + package + cycle assignment produced by the random selection and handed to a TPM&E entity. */
@Entity
@Table(name = "monitoring_package", indexes = {
        @Index(name = "ix_pkg_state", columnList = "stateName"),
        @Index(name = "ix_pkg_entity", columnList = "entityUserId") })
@Getter
@Setter
public class MonitoringPackage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version
    private long rowVersion;

    private Long scheduleId;
    private Integer stateId;
    private String stateName;
    private Integer packageNo;

    @Column(length = 12)
    private String cycle;

    private Long entityUserId;
    private String entityName;

    @Enumerated(EnumType.STRING)
    @Column(length = 24, nullable = false)
    private PackageStatus status = PackageStatus.ASSIGNED;

    private int siteCount;
    private int divisionCount;

    @Column(length = 400)
    private String logframeCodes;

    private LocalDate selectionDate;
    private Instant selectedAt;
    private Instant initiatedAt;
    private String initiatedByName;
    private Instant submittedAt;
    private String submittedByName;
    private Instant closedAt;
    private Instant updatedAt = Instant.now();
}
