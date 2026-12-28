package in.gov.campa.monitoring.jpa.apo;

import java.time.Instant;

import in.gov.campa.monitoring.constant.ApoEnums.MasterSource;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** Classification level 1 ("Activity"): PARIVESH {@code major_id / main_name}, e.g. 11 = Section 6(a), 12 = Rule 5(2). */
@Entity
@Table(name = "activity_master")
@Getter
@Setter
public class ActivityMaster {
    @Id
    private Integer id;

    @Column(nullable = false, length = 200)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private MasterSource source = MasterSource.TREE;

    private boolean active = true;
    private Instant createdAt = Instant.now();
}
