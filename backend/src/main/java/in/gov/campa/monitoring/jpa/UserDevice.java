package in.gov.campa.monitoring.jpa;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

import in.gov.campa.monitoring.constant.Role;

/**
 * A device (browser / installed PWA, identified by its persistent UUID) registered against the user who saved an
 * inspection form from it, together with that user's facilitator, team lead and State/UT at the time of the save.
 */
@Entity
@Table(name = "user_device", uniqueConstraints = @UniqueConstraint(columnNames = { "device_uuid", "user_id" }))
@Getter
@Setter
public class UserDevice {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "device_uuid", nullable = false, length = 64)
    private String deviceUuid;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private AppUser user;

    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private Role role;

    @ManyToOne(fetch = FetchType.LAZY)
    private AppUser facilitator;

    @ManyToOne(fetch = FetchType.LAZY)
    private AppUser teamLead;

    private String stateName;

    @Column(length = 400)
    private String userAgent;

    private int saveCount;
    private int submitCount;
    private Long lastInspectionId;

    private Instant firstSeenAt = Instant.now();
    private Instant lastSeenAt = Instant.now();
}
