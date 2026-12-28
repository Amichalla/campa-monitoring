package in.gov.campa.monitoring.jpa;

import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** Immutable history row for each change of a selection date. */
@Entity
@Table(name = "selection_schedule_revision", indexes = @Index(name = "ix_rev_schedule", columnList = "scheduleId"))
@Getter
@Setter
public class SelectionScheduleRevision {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long scheduleId;

    private LocalDate previousDate;
    private LocalDate revisedDate;

    @Column(length = 1000, nullable = false)
    private String reason;

    private String changedByName;
    private Instant changedAt = Instant.now();
}
