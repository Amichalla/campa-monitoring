package in.gov.campa.monitoring.jpa;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** APO work type (1 Pre-plantation, 4 Plantation, 2 Post-plantation, 3 Spillover, 5 Other). */
@Entity
@Table(name = "campa_work_type")
@Getter
@Setter
public class CampaWorkType {
    @Id
    private Integer id;

    @Column(nullable = false, length = 60)
    private String name;

    private int orderSeq;
}
