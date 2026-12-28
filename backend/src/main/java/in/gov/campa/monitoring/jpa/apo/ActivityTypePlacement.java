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
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

/**
 * Where an activity type is valid: (Sub-Activity, Work Type) with {@code workTypeId = 0} meaning "any work type of the
 * sub-activity" (PARIVESH tree convention for Rule 5(2) / 5(3) activities).
 */
@Entity
@Table(name = "activity_type_placements",
        uniqueConstraints = @UniqueConstraint(name = "uq_activity_type_placement",
                columnNames = { "activity_type_id", "sub_activity_id", "work_type_id" }),
        indexes = @Index(name = "ix_placement_sub_wt", columnList = "subActivityId, workTypeId"))
@Getter
@Setter
public class ActivityTypePlacement {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long activityTypeId;

    @Column(nullable = false)
    private Integer subActivityId;

    @Column(nullable = false)
    private Integer workTypeId;

    /** PARIVESH activity-tree id (differs per sub-activity, e.g. Fencing = 11002 CA / 11022 ACA); null when discovered. */
    private Long pariveshActivityId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private MasterSource source = MasterSource.TREE;

    private Instant createdAt = Instant.now();
}
