package in.gov.campa.monitoring.jpa;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** A Field Enumerator's field day, opened with Session Start and closed with Session End (Stage 7). */
@Entity
@Table(name = "field_session", indexes = @Index(name = "ix_field_session_user", columnList = "userId,startedAt"))
@Getter
@Setter
public class FieldSession {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long userId;

    @Column(length = 150)
    private String userName;

    @Column(length = 120)
    private String stateName;

    private Long packageId;

    private Instant startedAt;
    private Double startLatitude;
    private Double startLongitude;
    private Double startAccuracy;

    private Instant endedAt;
    private Double endLatitude;
    private Double endLongitude;
    private Double endAccuracy;

    /** Forms submitted while the session was open. */
    private int formsSubmitted;

    @Column(length = 1000)
    private String notes;
}
