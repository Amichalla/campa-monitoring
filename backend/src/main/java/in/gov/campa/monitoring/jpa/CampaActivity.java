package in.gov.campa.monitoring.jpa;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

/**
 * Leaf APO activity (e.g. CA -> Pre-plantation -> Fencing). PARIVESH reuses some activity ids under several work types
 * ("Any other relevant activity"), so a row is unique per (sub-activity, work type, activity). Each row can be bound to
 * exactly one designer log frame, whose published form is opened when that activity is monitored.
 */
@Entity
@Table(name = "campa_activity", indexes = { @Index(name = "ix_cact_sub", columnList = "subActivityId,workTypeId"),
        @Index(name = "ix_cact_lf", columnList = "logframeId") },
        uniqueConstraints = @UniqueConstraint(name = "uq_cact", columnNames = { "subActivityId", "workTypeId", "activityId" }))
@Getter
@Setter
public class CampaActivity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** PARIVESH heading id of the activity (category 5 / 100). */
    @Column(nullable = false)
    private Long activityId;

    @Column(nullable = false)
    private Long headingId;

    @Column(nullable = false)
    private Long subActivityId;

    @Column(nullable = false)
    private Integer workTypeId;

    @Column(nullable = false, length = 400)
    private String name;

    private Integer category;
    private Long unitParentId;

    @Column(length = 60)
    private String unitName;

    private int sortOrder;

    /** Designer log frame whose form is used to monitor this activity (null = use the work's default log frame). */
    private Long logframeId;

    private boolean active = true;
    private Instant syncedAt = Instant.now();
}
