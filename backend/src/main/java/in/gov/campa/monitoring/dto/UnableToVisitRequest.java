package in.gov.campa.monitoring.dto;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UnableToVisitRequest(@NotBlank @Size(min = 10, max = 1000) String reason, List<Long> evidenceIds) {
}
