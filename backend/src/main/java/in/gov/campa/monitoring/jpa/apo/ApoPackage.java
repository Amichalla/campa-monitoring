package in.gov.campa.monitoring.jpa.apo;

import java.time.Instant;

import in.gov.campa.monitoring.constant.ApoEnums.PackageStatus;
import in.gov.campa.monitoring.constant.ApoEnums.PackageType;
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
 * Generated Package 1 / Package 2 of a state for a reference financial year, pinned to the rule and policy versions it
 * was built with. (Named ApoPackage because {@code Package} clashes with {@link java.lang.Package}.)
 */
@Entity
@Table(name = "packages",
        uniqueConstraints = @UniqueConstraint(name = "uq_package_job_type", columnNames = { "generation_job_id", "package_type" }),
        indexes = @Index(name = "ix_package_state_fy", columnList = "stateId, referenceFinancialYear, packageType"))
@Getter
@Setter
public class ApoPackage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String packageName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private PackageType packageType;

    @Column(nullable = false)
    private Integer stateId;

    @Column(nullable = false, length = 9)
    private String referenceFinancialYear;

    @Column(nullable = false)
    private Long ruleVersionId;

    @Column(nullable = false)
    private Long policyVersionId;

    @Column(nullable = false)
    private Long generationJobId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private PackageStatus status = PackageStatus.GENERATING;

    /** Activities in the package (the per-activity-type sample). */
    private long activityCount;
    private long plantationCount;
    private long civilOtherCount;

    /** All records eligible by rule and year policy, before sampling. */
    @Column(columnDefinition = "bigint default 0 not null")
    private long eligibleCount;

    /** Share of each activity type kept; with the package id it reproduces the draw. */
    @Column(columnDefinition = "integer default 100 not null")
    private int samplePercent = 100;

    private Instant createdAt;
    private Instant completedAt;
}
