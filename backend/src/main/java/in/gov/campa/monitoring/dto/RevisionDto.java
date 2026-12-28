package in.gov.campa.monitoring.dto;

import java.time.Instant;
import java.time.LocalDate;

public record RevisionDto(Long id, LocalDate previousDate, LocalDate revisedDate, String reason, String changedByName,
        Instant changedAt) {
}
