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

/** Valid (Sub-Activity, Work Type) pairs observed in PARIVESH; drives the cascading rule-builder selects. */
@Entity
@Table(name = "sub_activity_work_types",
        uniqueConstraints = @UniqueConstraint(name = "uq_sub_activity_work_type", columnNames = { "sub_activity_id", "work_type_id" }))
@Getter
@Setter
public class SubActivityWorkType {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Integer subActivityId;

    @Column(nullable = false)
    private Integer workTypeId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private MasterSource source = MasterSource.TREE;

    private Instant createdAt = Instant.now();
}
