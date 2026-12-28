package in.gov.campa.monitoring.jpa.apo;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

/**
 * Membership of a reused master progress activity in one package. The unique key guarantees that a record matching
 * several rules / policy ranges, or a retried chunk, produces exactly one mapping.
 */
@Entity
@Table(name = "package_activities",
        uniqueConstraints = @UniqueConstraint(name = "uq_package_activity", columnNames = { "package_id", "progress_activity_id" }),
        indexes = @Index(name = "ix_package_activity_progress", columnList = "progressActivityId"))
@Getter
@Setter
public class PackageActivity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long packageId;

    @Column(nullable = false)
    private Long progressActivityId;

    @Column(nullable = false)
    private Integer activityAgeAtGeneration;

    @Column(nullable = false, length = 20)
    private String workCategory;

    private Long ruleCombinationId;

    /** progress_activities.row_version the mapping was built from (see progress_activity_versions). */
    private Integer progressRowVersion;

    /** False when the eligible record was not drawn in the per-activity-type sample (kept for audit). */
    @Column(columnDefinition = "boolean default true not null")
    private boolean inSample = true;

    private Instant createdAt;
}
