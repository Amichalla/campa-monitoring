package in.gov.campa.monitoring.dto;

import java.time.LocalDate;
import java.util.List;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Create / revise a random-selection date. {@code reason} is mandatory when the date of an existing schedule changes.
 * With {@code apoPackageId} the package number and financial year are taken from the generated APO package and its
 * sampled activities form the pool; {@code packageNo} / {@code cycle} / {@code samplePercent} are only for legacy schedules.
 */
public record ScheduleRequest(
        @NotNull Integer stateId,
        String stateName,
        @Min(1) @Max(2) Integer packageNo,
        @Pattern(regexp = "\\d{4}-\\d{4}", message = "Cycle must look like 2024-2025") String cycle,
        @NotNull LocalDate selectionDate,
        Long entityUserId,
        List<String> logframeCodes,
        @Min(1) @Max(100) Integer samplePercent,
        @Size(max = 1000) String reason,
        Long apoPackageId) {
}
