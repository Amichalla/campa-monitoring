package in.gov.campa.monitoring.jpa;

import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "inspection")
@Getter
@Setter
public class Inspection {
    public enum Status { ASSIGNED, DRAFT, SUBMITTED, VERIFIED, APPROVED, RETURNED }

    /** Not yet approved: still owned by the TPM&E team. */
    public static final java.util.Set<Status> OPEN =
            java.util.EnumSet.of(Status.ASSIGNED, Status.DRAFT, Status.SUBMITTED, Status.VERIFIED, Status.RETURNED);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER)
    private Activity activity;

    @ManyToOne(fetch = FetchType.EAGER)
    private FormTemplate form;

    /** PARIVESH APO work being inspected (null for ad-hoc inspections). */
    @ManyToOne(fetch = FetchType.LAZY)
    private CampaWork work;

    /** Work weightage points used for person-wise scoring. */
    private Double workWeight;

    /** 1-based APO activity of the work this inspection covers (null = the whole work). */
    private Integer workActivitySeq;

    @Column(length = 400)
    private String workActivityName;

    /** CAMPA master activity (heading -> sub-activity -> work type -> activity) being monitored. */
    private Long campaActivityId;

    /** MANUAL, RANDOM (random sampling / random inspector) or TPME_PACKAGE (monitoring package). */
    @Column(length = 20)
    private String assignmentMode;

    /** Random seed used for the sampling draw, kept for audit. */
    private Long assignmentSeed;

    /** Average of the M&E log-frame indicators only (score holds the weighted composite for APO works). */
    private Double logframeScore;

    @Lob
    private String compositeJson;

    @Column(nullable = false)
    private String siteName;

    private String stateName;
    private String divisionName;
    private String finYear;
    private Double latitude;
    private Double longitude;

    @Enumerated(EnumType.STRING)
    @Column(length = 20, nullable = false)
    private Status status = Status.DRAFT;

    @Lob
    private String answersJson = "{}";

    private Double score;
    private String grade;

    @Lob
    private String scoreBreakdownJson;

    @Lob
    private String aiSummary;

    @Lob
    private String reviewComment;

    @ManyToOne(fetch = FetchType.LAZY)
    private AppUser inspector;

    @ManyToOne(fetch = FetchType.LAZY)
    private AppUser teamLead;

    @ManyToOne(fetch = FetchType.LAZY)
    private AppUser facilitator;

    @ManyToOne(fetch = FetchType.LAZY)
    private AppUser assignedBy;

    private LocalDate dueDate;
    private int photoCount;

    /** UUID of the device the form was last saved from (recorded on every save / submit). */
    @Column(length = 64)
    private String deviceUuid;

    /** UUID of the device the form was submitted from. */
    @Column(length = 64)
    private String submitDeviceUuid;

    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();
    private Instant submittedAt;
    private Instant verifiedAt;
    private Instant approvedAt;
}
