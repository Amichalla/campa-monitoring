package in.gov.campa.monitoring.jpa;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import in.gov.campa.monitoring.constant.SiteEnums.SiteStatus;

/**
 * One APO activity of a selected site (e.g. work FC/CP/W/393280 -> "Fencing"). Each activity is monitored with the form of
 * the log frame linked to its CAMPA activity; the site is complete once every activity's inspection is submitted.
 */
@Entity
@Table(name = "package_site_activity", indexes = { @Index(name = "ix_psa_site", columnList = "siteId"),
        @Index(name = "ix_psa_pkg", columnList = "packageId") })
@Getter
@Setter
public class PackageSiteActivity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long packageId;

    @Column(nullable = false)
    private Long siteId;

    /** 1-based position in the work's APO activity list (matches the wa{n}_ verification keys). */
    private int seq;

    /** PARIVESH activity_list row id. */
    private Long workActivityRef;

    @Column(nullable = false, length = 400)
    private String activityName;

    @Column(length = 1000)
    private String description;

    /** Resolved CAMPA master activity (null when the APO name could not be matched). */
    private Long campaActivityId;

    private Long logframeId;

    @Column(length = 20)
    private String logframeCode;

    @Column(length = 200)
    private String logframeName;

    private Long inspectionId;

    @Enumerated(EnumType.STRING)
    @Column(length = 20, nullable = false)
    private SiteStatus status = SiteStatus.NOT_STARTED;

    private Double score;
    private Instant completedAt;
    private String updatedByName;
    private Instant updatedAt = Instant.now();
}
