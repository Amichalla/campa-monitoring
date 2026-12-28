package in.gov.campa.monitoring.jpa;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * CAMPA activity heading from PARIVESH getCampaSubHeadings: level HEADING (category 1, e.g. "Section 6(a) of CAF Act")
 * or SUB_ACTIVITY (e.g. Compensatory Afforestation, parent = heading). Primary key = PARIVESH heading id.
 */
@Entity
@Table(name = "campa_heading", indexes = @Index(name = "ix_heading_parent", columnList = "parentId"))
@Getter
@Setter
public class CampaHeading {
    public enum Level { HEADING, SUB_ACTIVITY }

    @Id
    private Long id;

    private Long parentId;

    @Enumerated(EnumType.STRING)
    @Column(length = 15, nullable = false)
    private Level level;

    private Integer category;

    @Column(nullable = false, length = 400)
    private String name;

    private boolean kmlFlag;
    private boolean speciesFlag;
    private boolean areaFlag;
    private boolean caSiteFlag;
    private boolean descriptionSiteFlag;
    private int sortOrder;
    private boolean active = true;
    private Instant syncedAt = Instant.now();
}
