package in.gov.campa.monitoring.jpa.apo;

import java.math.BigDecimal;
import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

/**
 * Snapshot of a progress activity taken just before a source change overwrote it. Together with
 * {@code package_activities.progress_row_version} it reproduces the exact data a historical package was built from.
 */
@Entity
@Table(name = "progress_activity_versions", uniqueConstraints = @UniqueConstraint(name = "uq_progress_version",
        columnNames = { "progress_activity_id", "row_version" }))
@Getter
@Setter
public class ProgressActivityVersion {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long progressActivityId;

    @Column(nullable = false)
    private Integer rowVersion;

    private Integer activityId;
    private Integer subActivityId;
    private Integer workTypeId;
    private Long activityTypeId;

    @Column(length = 9)
    private String originalFinancialYear;

    @Column(length = 20)
    private String workCategory;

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

    @Column(length = 64)
    private String contentHash;

    private Long replacedByRunId;
    private Instant archivedAt;
}
