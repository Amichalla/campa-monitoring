package in.gov.campa.monitoring.jpa;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Lob;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.domain.Persistable;

/**
 * One APO work from PARIVESH CAMPA "getProgresStateDetail" (consApoWorkList -> main head -> major head -> works).
 * The primary key is the PARIVESH work_id so re-syncs update rows in place.
 */
@Entity
@Table(name = "campa_work", indexes = {
        @Index(name = "ix_work_state", columnList = "stateId"),
        @Index(name = "ix_work_div", columnList = "divId"),
        @Index(name = "ix_work_fy", columnList = "finYear"),
        // default order of the APO works list, so the first page doesn't sort every work
        @Index(name = "ix_work_sort", columnList = "divisionName, majorheadName, workCode") })
@Getter
@Setter
public class CampaWork implements Persistable<Long> {
    /** A single APO work above this many hectares is a PARIVESH data-entry error (rupees typed as area). */
    public static final int MAX_PLAUSIBLE_HA = 10000;

    @Id
    private Long workId;

    @Column(length = 60)
    private String workCode;

    private Integer stateId;
    private String stateName;
    private Long divId;
    private String divisionName;

    @Column(length = 400)
    private String mainName;

    private Integer majorId;
    private Integer majorheadId;

    @Column(length = 400)
    private String majorheadName;

    @Column(length = 12)
    private String finYear;

    private Integer workType;

    @Column(length = 200)
    private String workTypeName;

    private Integer unitId;
    private String unitHeading;

    private Double quantity;
    private Double approvedPhysical;
    private Double carriedOut;
    private Double fundNational;
    private Double totalCosting;
    private Double utilisedFund;
    private Double latitude;
    private Double longitude;
    private Integer maintenanceYear;
    private boolean dataAvailable;

    /** Normalised activity_list array (activity name, description, physical & financial figures, KML docs). */
    @Lob
    private String activitiesJson = "[]";

    private int activityCount;
    private int kmlCount;

    /** Activity (log frame) the work is mapped to, e.g. CA / CAT / IWMP. */
    @Column(length = 20)
    private String logframeCode;

    /** LIVE (PARIVESH API) or SAMPLE (bundled fallback). */
    @Column(length = 10)
    private String source;

    private Instant syncedAt = Instant.now();

    @Transient
    @JsonIgnore
    private boolean fresh = true;

    @Override
    @JsonIgnore
    public Long getId() {
        return workId;
    }

    @Override
    @JsonIgnore
    public boolean isNew() {
        return fresh;
    }

    @PostLoad
    @PostPersist
    public void markStored() {
        fresh = false;
    }
}
