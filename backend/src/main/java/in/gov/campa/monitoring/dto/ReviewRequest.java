package in.gov.campa.monitoring.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** State review of a formal report: APPROVE (needs confirmed=true) or RETURN (remarks mandatory). */
public record ReviewRequest(@NotBlank String action, @Size(max = 2000) String remarks, Boolean confirmed) {
}
