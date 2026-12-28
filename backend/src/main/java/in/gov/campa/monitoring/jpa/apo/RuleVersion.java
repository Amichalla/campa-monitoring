package in.gov.campa.monitoring.jpa.apo;

import java.time.Instant;

import in.gov.campa.monitoring.constant.ApoEnums.RuleChangeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Global, append-only rule-set version. Every change to rule combinations or exclusions creates exactly one version;
 * combination / exclusion rows carry validity intervals over these ids, so the rule set active at any version can be
 * reconstructed (historical package reproducibility).
 */
@Entity
@Table(name = "rule_versions")
@Getter
@Setter
public class RuleVersion {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RuleChangeType changeType;

    private Long ruleGroupId;

    @Column(length = 1000)
    private String reason;

    /** Coverage was added (or an exclusion retired): records previously skipped may now match, so states must re-fetch. */
    private boolean requiresResync;

    private int combinationsAdded;
    private int combinationsRetired;

    /** JSON diff of the change (added / retired keys) for the audit trail. */
    @Lob
    @Column(columnDefinition = "TEXT")
    private String detail;

    private Long createdBy;
    private Instant createdAt = Instant.now();
}
