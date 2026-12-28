package in.gov.campa.monitoring.jpa.apo;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.Setter;

/** Administrator-facing container of explicit classification combinations (e.g. "Mandatory Fencing Activities"). */
@Entity
@Table(name = "rule_groups", uniqueConstraints = @UniqueConstraint(name = "uq_rule_group_name", columnNames = "name"))
@Getter
@Setter
public class RuleGroup {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 1000)
    private String description;

    /** Seed reference this group was created from (null for administrator-created groups). */
    @Column(length = 40)
    private String referenceCode;

    private boolean active = true;

    /** Version that deactivated the group: re-activation restores exactly the combinations retired by it. */
    private Long deactivatedInVersionId;

    private Long createdBy;
    private Long updatedBy;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();

    @Version
    private Long version;
}
