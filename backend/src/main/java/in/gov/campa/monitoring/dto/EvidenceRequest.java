package in.gov.campa.monitoring.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Marks geo-tag validation of the site evidence. OUTSIDE_BOUNDARY and REJECTED need a reason. */
public record EvidenceRequest(@NotBlank String status, @Size(max = 1000) String reason) {
}
