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

import in.gov.campa.monitoring.constant.SiteEnums.EvidenceStatus;
import in.gov.campa.monitoring.constant.SiteEnums.SiteStatus;
import in.gov.campa.monitoring.constant.SiteEnums.Stratum;
import in.gov.campa.monitoring.constant.SiteEnums.SyncStatus;

/** One randomly selected monitoring location (APO work) inside a package. Locked once selected. */
@Entity
@Table(name = "package_site", indexes = @Index(name = "ix_site_pkg", columnList = "packageId"))
@Getter
@Setter
public class PackageSite {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long packageId;

    @Column(nullable = false)
    private Long workId;

    @Column(length = 60)
    private String workCode;

    private Long divId;
    private String divisionName;

    @Column(length = 20)
    private String logframeCode;

    @Column(length = 400)
    private String activityName;

    @Column(length = 200)
    private String workTypeName;

    private Double latitude;
    private Double longitude;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private Stratum stratum;

    @Enumerated(EnumType.STRING)
    @Column(length = 20, nullable = false)
    private SiteStatus status = SiteStatus.NOT_STARTED;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private SyncStatus syncStatus = SyncStatus.SYNCED;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private EvidenceStatus evidenceStatus;

    @Column(length = 1000)
    private String evidenceReason;

    @Column(length = 1000)
    private String unableReason;

    /** Comma separated attachment ids supporting "Unable to visit". */
    @Column(length = 400)
    private String unableEvidenceIds;

    private Long inspectionId;

    /**
     * Comma separated PARIVESH activity-line ids (activity_list[].id) sampled into the APO package for this work. When set,
     * only these activities of the work are monitored; null for legacy (whole-work) selections.
     */
    @Column(length = 4000)
    private String apoActivityRefs;

    /** Ground worker the site was distributed to on initiation; all its activity forms are assigned to this user. */
    private Long assignedToId;

    @Column(length = 200)
    private String assignedToName;

    private Instant completedAt;
    private String updatedByName;
    private Instant updatedAt = Instant.now();
}
