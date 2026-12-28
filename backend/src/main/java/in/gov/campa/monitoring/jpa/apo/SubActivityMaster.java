package in.gov.campa.monitoring.jpa.apo;

import java.time.Instant;

import in.gov.campa.monitoring.constant.ApoEnums.MasterSource;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** Classification level 2 ("Sub-Activity"): PARIVESH {@code majorhead_id / majorhead_name}, e.g. 16 = CA, 17 = ACA, 22 = PCA. */
@Entity
@Table(name = "sub_activity_master", indexes = @Index(name = "ix_sub_activity_parent", columnList = "activityId"))
@Getter
@Setter
public class SubActivityMaster {
    @Id
    private Integer id;

    @Column(nullable = false)
    private Integer activityId;

    @Column(nullable = false, length = 300)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private MasterSource source = MasterSource.TREE;

    private boolean active = true;
    private Instant createdAt = Instant.now();
}
