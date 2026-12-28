package in.gov.campa.monitoring.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import in.gov.campa.monitoring.jpa.EntityAssignment;
import in.gov.campa.monitoring.jpa.MonitoringEntity;

/** Requests and views for the Monitoring Entity master and State/UT assignments. */
public final class AssignmentDtos {
    private AssignmentDtos() {
    }

    // ------------------------------------------------------------------ Monitoring Entity master

    public record EntityRequest(@NotBlank @Size(max = 200) String name, String entityType, String registrationNo, String panNo,
            String gstNo, String address, String contactPerson, String email, String mobile, String website) {}

    public record EntityStatusRequest(@NotNull MonitoringEntity.Status status, @NotBlank @Size(min = 5, max = 1000) String reason,
            Long approvalLetterId, List<Long> documentIds) {}

    public record EntityView(Long id, String name, String entityType, String registrationNo, String panNo, String gstNo,
            String address, String contactPerson, String email, String mobile, String website, MonitoringEntity.Status status,
            String statusReason, Long approvalLetterId, List<Long> documentIds, Instant statusChangedAt, String statusChangedByName,
            long activeAssignments, long totalAssignments, String createdByName, Instant createdAt, String createdByStateName) {}

    // ------------------------------------------------------------------ State/UT assignment (contract)

    public record FacilitatorRequest(@NotBlank String fullName, @NotBlank String username, @NotBlank String email,
            @NotBlank String mobile, String designation) {}

    public record AssignmentRequest(@NotNull Long entityId, Integer stateId, String stateName, String contactPerson,
            String contactEmail, String contactMobile, String contactAddress, @NotBlank String workOrderNo,
            @NotNull LocalDate workOrderDate, Long workOrderFileId, @NotBlank String contractNo, @NotNull LocalDate contractDate,
            Long contractFileId, Double contractValue, @NotNull LocalDate startDate, LocalDate endDate,
            @Min(EntityAssignment.MIN_MONITORING_PERCENT) @Max(100) Integer monitoringPercent, String cycle,
            FacilitatorRequest facilitator, @Size(max = 1000) String remarks) {}

    public record PackageAllocationRequest(@NotNull List<Integer> packageNos, String cycle) {}

    public record ActivationRequest(boolean activate, @Size(max = 1000) String remarks) {}

    public record DisableRequest(@NotBlank String mode, @NotBlank @Size(min = 5, max = 1000) String reason, LocalDate effectiveDate) {}

    public record RestoreRequest(@NotBlank @Size(min = 5, max = 1000) String reason, @Size(max = 200) String approvalReference) {}

    public record ReplaceFacilitatorRequest(@NotNull FacilitatorRequest facilitator, @NotBlank @Size(min = 5, max = 1000) String reason) {}

    public record ExtendRequest(@NotNull LocalDate endDate, @NotBlank @Size(min = 5, max = 1000) String reason) {}

    public record CloseRequest(@Size(max = 1000) String remarks) {}

    public record FacilitatorView(Long id, String fullName, String username, String email, String mobile, String designation,
            boolean active, boolean accessSuspended, Instant lastLoginAt) {}

    public record AssignmentView(Long id, String reference, Integer stateId, String stateName, Long entityId, String entityName,
            String contactPerson, String contactEmail, String contactMobile, String contactAddress, String workOrderNo,
            LocalDate workOrderDate, Long workOrderFileId, String contractNo, LocalDate contractDate, Long contractFileId,
            Double contractValue, LocalDate startDate, LocalDate endDate, Long daysToExpiry, int monitoringPercent,
            List<Integer> packageNos, String cycle, EntityAssignment.Status status, String statusLabel, String statusReason,
            LocalDate effectiveDate, String remarks, FacilitatorView facilitator, long teamLeads, long fieldEnumerators,
            String createdByName, Instant createdAt, Instant submittedAt, Instant activatedAt, Instant closedAt,
            Instant updatedAt) {}

    /** Credentials shown once to the State/UT when no email gateway is configured to deliver them. */
    public record ActionResult(AssignmentView assignment, String loginId, String temporaryPassword, boolean emailDelivered,
            String message) {}
}
