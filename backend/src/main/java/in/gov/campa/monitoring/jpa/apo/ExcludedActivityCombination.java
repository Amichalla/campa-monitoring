package in.gov.campa.monitoring.jpa.apo;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * "Not covered in APO" exclusion. A NULL level is a wildcard, so the full four-field combination (or a deliberately
 * wider prefix, e.g. a whole sub-activity) is excluded. Exclusions take precedence over every inclusion rule, are
 * versioned on the same rule-version log, and protected rows can only be retired by a NATIONAL_ADMIN with an approval
 * reference.
 */
@Entity
@Table(name = "excluded_activity_combinations")
@Getter
@Setter
public class ExcludedActivityCombination {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Integer activityId;
    private Integer subActivityId;
    private Integer workTypeId;
    private Long activityTypeId;

    @Column(nullable = false, length = 1000)
    private String reason;

    /** Approval / office-order reference authorising the exclusion. */
    @Column(nullable = false, length = 200)
    private String approvalReference;

    @Column(name = "is_protected", nullable = false)
    private boolean protectedRule = true;

    @Column(nullable = false)
    private Long createdInVersionId;

    /** Exclusive upper bound of validity; null while in force. */
    private Long retiredInVersionId;

    @Column(length = 200)
    private String retiredApprovalReference;

    @Column(length = 1000)
    private String retiredReason;

    private boolean active = true;

    private Long createdBy;
    private Long retiredBy;
    private Instant createdAt = Instant.now();
    private Instant retiredAt;
}
