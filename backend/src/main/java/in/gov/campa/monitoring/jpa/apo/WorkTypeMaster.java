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

/**
 * Classification level 3 ("Work Type"): PARIVESH {@code work_type / work_type_name}. Standard ids are 1 Pre-plantation,
 * 4 Plantation, 2 Post-plantation, 3 Spillover, 5 Other; Rule 5(2)/5(3)/CAT/IWMP works carry a sub-work-type id
 * (e.g. 16 "Fencing of forest areas", 106 "Forest road"). Id 0 is the PARIVESH "all work types" placement sentinel.
 */
@Entity
@Table(name = "work_type_master")
@Getter
@Setter
public class WorkTypeMaster {
    public static final int ANY = 0;

    @Id
    private Integer id;

    @Column(nullable = false, length = 300)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private MasterSource source = MasterSource.TREE;

    private boolean active = true;
    private Instant createdAt = Instant.now();
}
