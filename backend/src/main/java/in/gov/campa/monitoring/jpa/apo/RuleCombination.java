package in.gov.campa.monitoring.jpa.apo;

import java.time.Instant;

import in.gov.campa.monitoring.constant.ApoEnums.WorkCategory;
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
 * One explicit valid four-field combination with its work category. Rows are immutable apart from retirement: valid
 * for rule versions {@code ruleVersionId <= v < retiredInVersionId}. {@code activeMarker} is 1 while active and NULL once
 * retired, so the unique key permits one active row per combination across all groups and any number of retired rows.
 */
@Entity
@Table(name = "rule_combinations",
        uniqueConstraints = @UniqueConstraint(name = "uq_rule_combination_active",
                columnNames = { "activity_id", "sub_activity_id", "work_type_id", "activity_type_id", "active_marker" }),
        indexes = { @Index(name = "ix_rule_combination_group", columnList = "rule_group_id, is_active"),
                @Index(name = "ix_rule_combination_match",
                        columnList = "subActivityId, workTypeId, activityTypeId, activityId, ruleVersionId") })
@Getter
@Setter
public class RuleCombination {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long ruleGroupId;

    /** Version that introduced the row. */
    @Column(nullable = false)
    private Long ruleVersionId;

    /** Version that retired the row (exclusive upper bound); null while active. */
    private Long retiredInVersionId;

    @Column(nullable = false)
    private Integer activityId;

    @Column(nullable = false)
    private Integer subActivityId;

    @Column(nullable = false)
    private Integer workTypeId;

    @Column(nullable = false)
    private Long activityTypeId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private WorkCategory workCategory;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    private Byte activeMarker = 1;

    private Instant createdAt = Instant.now();
    private Instant retiredAt;
}
