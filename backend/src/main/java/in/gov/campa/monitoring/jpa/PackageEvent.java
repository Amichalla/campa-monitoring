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

/** Audit trail for every monitoring workflow event (BRD §7: who, what, when). */
@Entity
@Table(name = "package_event", indexes = @Index(name = "ix_event_pkg", columnList = "packageId"))
@Getter
@Setter
public class PackageEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long packageId;
    private Long scheduleId;

    @Column(nullable = false, length = 40)
    private String action;

    @Column(length = 2000)
    private String detail;

    private Long actorId;
    private String actorName;

    @Column(length = 30)
    private String actorRole;

    private Instant at = Instant.now();
}
