package in.gov.campa.monitoring.jpa;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonIgnore;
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
import lombok.Getter;
import lombok.Setter;

import in.gov.campa.monitoring.constant.Role;

@Entity
@Table(name = "app_user")
@Getter
@Setter
public class AppUser {
    public enum Source { LOCAL, PARIVESH }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 150)
    private String username;

    @JsonIgnore
    private String passwordHash;

    @Column(nullable = false)
    private String fullName;

    private String email;
    private String mobile;
    private String designation;
    private String organisation;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Role role;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private Source source = Source.LOCAL;

    private String stateName;
    private String divisionName;

    /** For TEAM_LEAD / GROUND_WORKER: the facilitator who owns them. */
    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    private AppUser facilitator;

    /** For GROUND_WORKER: the team lead they report to. */
    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    private AppUser teamLead;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    private AppUser createdBy;

    /** Aadhaar kept masked (only the last 4 digits are readable); the full number is never stored. */
    @Column(length = 20)
    private String aadhaarMasked;

    /** SHA-256 of the full Aadhaar number, used only to detect duplicate registrations. */
    @JsonIgnore
    @Column(length = 64)
    private String aadhaarHash;

    /** Attachment id of the user's photograph (Team Leads and Field Enumerators). */
    private Long photoId;

    /** Monitoring Entity assignment this user works under (Portal Facilitator and the team). */
    private Long assignmentId;

    /** Set when the State/UT disables or suspends the Monitoring Entity's access; blocks login. */
    private boolean accessSuspended;

    @Column(length = 500)
    private String accessSuspendedReason;

    /** Set when the Portal Facilitator blocks a field enumerator; the reason stays on record after re-enabling. */
    @Column(length = 500)
    private String blockedReason;

    private Instant blockedAt;

    @Column(length = 200)
    private String blockedByName;

    private boolean active = true;
    private Instant createdAt = Instant.now();
    private Instant lastLoginAt;
}
