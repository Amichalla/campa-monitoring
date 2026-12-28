package in.gov.campa.monitoring.jpa.apo;

import java.time.Instant;

import in.gov.campa.monitoring.constant.ApoEnums.ResolutionStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

/**
 * Explicit mapping layer between an approved reference classification row (screenshot) and PARIVESH ids. Rows that
 * could not be mapped unambiguously stay PARTIAL / UNRESOLVED / NEEDS_CATEGORY with the reason, for an administrator to
 * resolve in the rule builder; they never become active rules automatically.
 */
@Entity
@Table(name = "reference_classification_mappings",
        uniqueConstraints = @UniqueConstraint(name = "uq_reference_code", columnNames = "reference_code"))
@Getter
@Setter
public class ReferenceClassificationMapping {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 40)
    private String referenceCode;

    @Column(nullable = false, length = 300)
    private String section;

    @Column(nullable = false, length = 500)
    private String title;

    @Column(length = 20)
    private String workCategory;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ResolutionStatus status;

    @Column(length = 2000)
    private String reason;

    /** JSON array of resolved four-field id combinations. */
    @Lob
    @Column(columnDefinition = "TEXT")
    private String resolvedCombinations;

    /** JSON of the reference entry as approved. */
    @Lob
    @Column(columnDefinition = "TEXT")
    private String referencePayload;

    private Long ruleGroupId;
    private Instant updatedAt = Instant.now();
}
