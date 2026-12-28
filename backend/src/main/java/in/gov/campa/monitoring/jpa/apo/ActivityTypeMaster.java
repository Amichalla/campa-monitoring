package in.gov.campa.monitoring.jpa.apo;

import java.time.Instant;

import in.gov.campa.monitoring.constant.ApoEnums.MasterSource;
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
 * Classification level 4 ("Activity Type / Detail"): PARIVESH {@code activity_list[].activity_name}. One row per
 * normalised name (so "Fencing" is a single id reused under CA / ACA / PCA); where it may appear is held in
 * {@link ActivityTypePlacement}.
 */
@Entity
@Table(name = "activity_type_master",
        uniqueConstraints = @UniqueConstraint(name = "uq_activity_type_normalized", columnNames = "normalized_name"))
@Getter
@Setter
public class ActivityTypeMaster {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Display name as first received from PARIVESH. */
    @Column(nullable = false, length = 500)
    private String name;

    /** NFKC + lower case + collapsed whitespace; the exact-match key used by the rule engine. */
    @Column(nullable = false, length = 500)
    private String normalizedName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private MasterSource source = MasterSource.TREE;

    private boolean active = true;
    private Instant createdAt = Instant.now();
}
