package in.gov.campa.monitoring.dto.apo;

import java.time.Instant;
import java.util.List;

import in.gov.campa.monitoring.constant.ApoEnums.JobStatus;
import in.gov.campa.monitoring.constant.ApoEnums.PackageStatus;
import in.gov.campa.monitoring.constant.ApoEnums.PackageType;
import in.gov.campa.monitoring.constant.ApoEnums.ResolutionStatus;
import in.gov.campa.monitoring.constant.ApoEnums.RuleChangeType;
import in.gov.campa.monitoring.constant.ApoEnums.WorkCategory;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Request / response contracts of the APO rule, synchronisation and package engine. */
public final class ApoDtos {
    private ApoDtos() {}

    // ------------------------------------------------------------------ classification masters

    public record Option(Integer id, String name) {}

    public record SubActivityOption(Integer id, Integer activityId, String name) {}

    /** Work type valid for the listed sub-activities. */
    public record WorkTypeOption(Integer id, String name, List<Integer> subActivityIds) {}

    /** Activity type with where it is valid: (sub-activity, work type) pairs; work type 0 = any. */
    public record ActivityTypeOption(Long id, String name, List<Placement> placements) {}

    public record Placement(Integer subActivityId, Integer workTypeId) {}

    // ------------------------------------------------------------------ rules

    public record CombinationInput(
            @NotNull Integer activityId,
            @NotNull Integer subActivityId,
            @NotNull Integer workTypeId,
            @NotNull Long activityTypeId,
            @NotNull WorkCategory workCategory) {}

    public record RuleGroupRequest(
            @NotBlank @Size(max = 200) String ruleGroupName,
            @Size(max = 1000) String description,
            @Size(max = 1000) String reason,
            @NotEmpty @Size(max = 5000) List<@Valid @NotNull CombinationInput> combinations) {}

    /** Rule-builder selections; the preview returns only structurally valid combinations, never a blind product. */
    public record PreviewRequest(
            @NotEmpty List<Integer> activityIds,
            @NotEmpty List<Integer> subActivityIds,
            @NotEmpty List<Integer> workTypeIds,
            @NotEmpty List<Long> activityTypeIds,
            WorkCategory workCategory,
            Long ruleGroupId) {}

    public enum PreviewStatus { VALID, ALREADY_IN_GROUP, DUPLICATE_IN_OTHER_GROUP, EXCLUDED }

    public record PreviewRow(Integer activityId, String activityName, Integer subActivityId, String subActivityName,
            Integer workTypeId, String workTypeName, Long activityTypeId, String activityTypeName, WorkCategory workCategory,
            PreviewStatus status, Long conflictRuleGroupId, String conflictRuleGroupName, Long exclusionId) {}

    public record PreviewResponse(List<PreviewRow> rows, long selectedProduct, int structurallyInvalidSkipped) {}

    public record CombinationView(Long id, Integer activityId, String activityName, Integer subActivityId,
            String subActivityName, Integer workTypeId, String workTypeName, Long activityTypeId, String activityTypeName,
            WorkCategory workCategory, boolean active, Long ruleVersionId, Long retiredInVersionId, Instant createdAt,
            Instant retiredAt) {}

    public record RuleGroupSummary(Long id, String name, String description, boolean active, String referenceCode,
            long activeCombinations, Instant createdAt, Instant updatedAt) {}

    public record RuleGroupView(Long id, String name, String description, boolean active, String referenceCode,
            Instant createdAt, Instant updatedAt, List<CombinationView> combinations) {}

    public record RuleChangeResult(RuleGroupView group, Long ruleVersionId, boolean requiresResync, int combinationsAdded,
            int combinationsRetired, int statesMarkedForResync, int statesQueued) {}

    public record RuleVersionView(Long id, RuleChangeType changeType, Long ruleGroupId, String reason, boolean requiresResync,
            int combinationsAdded, int combinationsRetired, String detail, Long createdBy, Instant createdAt) {}

    public record ReferenceMappingView(String referenceCode, String section, String title, String workCategory,
            ResolutionStatus status, String reason, String resolvedCombinations, Long ruleGroupId, Instant updatedAt) {}

    // ------------------------------------------------------------------ exclusions

    public record ExclusionRequest(Integer activityId, Integer subActivityId, Integer workTypeId, Long activityTypeId,
            @NotBlank @Size(max = 1000) String reason,
            @NotBlank @Size(max = 200) String approvalReference) {}

    public record ExclusionRetireRequest(@NotBlank @Size(max = 1000) String reason,
            @NotBlank @Size(max = 200) String approvalReference) {}

    public record ExclusionView(Long id, Integer activityId, String activityName, Integer subActivityId,
            String subActivityName, Integer workTypeId, String workTypeName, Long activityTypeId, String activityTypeName,
            String reason, String approvalReference, boolean protectedRule, boolean active, Long createdInVersionId,
            Long retiredInVersionId, String retiredApprovalReference, String retiredReason, Long createdBy, Instant createdAt,
            Long retiredBy, Instant retiredAt) {}

    // ------------------------------------------------------------------ package policies

    public record PolicyRange(@NotNull WorkCategory workCategory, @NotNull PackageType packageType,
            @NotNull @Min(1) Integer ageFrom, Integer ageTo) {}

    public record PolicyRequest(@Size(max = 1000) String description,
            @NotEmpty @Size(max = 100) List<@Valid @NotNull PolicyRange> ranges) {}

    public record PolicyView(Long policyVersionId, String description, Long createdBy, Instant createdAt,
            List<PolicyRange> ranges) {}

    // ------------------------------------------------------------------ synchronisation

    public record SyncRunView(Long id, Integer stateId, Long ruleVersionId, String status, String triggerType, long worksRead,
            long recordsRead, long excludedByMarker, long excludedByRule, long notMatched, long matched, long inserted,
            long updated, long unchanged, long skippedMissingId, long skippedInvalid, long markedStale, long batches,
            String error, Instant startedAt, Instant finishedAt) {}

    public record SyncStatusView(Integer stateId, String stateName, JobStatus status, String triggerType, boolean resyncRequired,
            boolean fresh, int attempts, Instant nextAttemptAt, Instant lastSuccessAt, Long lastSuccessRuleVersionId,
            Long currentRuleVersionId, String lastError, long localRecordCount, SyncRunView lastRun) {}

    public record SyncRequestResult(Integer stateId, JobStatus status, boolean queued, boolean alreadyQueued, String message) {}

    // ------------------------------------------------------------------ package generation

    public record GenerateRequest(@NotNull Integer stateId,
            @NotBlank @Pattern(regexp = "\\d{4}-\\d{4}", message = "must look like 2026-2027") String referenceFinancialYear,
            @jakarta.validation.constraints.Min(1) @jakarta.validation.constraints.Max(100) Integer samplePercent) {
        public GenerateRequest(Integer stateId, String referenceFinancialYear) {
            this(stateId, referenceFinancialYear, null);
        }
    }

    public record PackageView(Long id, String packageName, PackageType packageType, Integer stateId, String stateName,
            String referenceFinancialYear, Long ruleVersionId, Long policyVersionId, Long generationJobId, PackageStatus status,
            long activityCount, long plantationCount, long civilOtherCount, long eligibleCount, int samplePercent,
            Instant createdAt, Instant completedAt) {}

    public record JobView(Long id, Integer stateId, String stateName, String referenceFinancialYear, JobStatus status, String phase,
            int attempts, Long ruleVersionId, Long policyVersionId, Long dataWatermarkRunId, boolean staleData,
            long package1Count, long package2Count, Long checkpointProgressId, Long maxProgressId, String error,
            Instant createdAt, Instant startedAt, Instant finishedAt, boolean deduplicated, List<PackageView> packages) {}

    public record PackageActivityRow(Long progressActivityId, Long externalProgressId, Long workId, String workCode,
            String divisionName, Integer activityId, String activityName, Integer subActivityId, String subActivityName,
            Integer workTypeId, String workTypeName, Long activityTypeId, String activityTypeName,
            String originalFinancialYear, int activityAge, String workCategory, Integer progressRowVersion,
            java.math.BigDecimal quantity, java.math.BigDecimal costing, java.math.BigDecimal utilisedFund) {}

    public record AuditView(Long id, Long jobId, Long packageId, String event, String detail, Long actorUserId, Instant createdAt) {}

    public record PageView<T>(List<T> content, int page, int size, long totalElements) {}
}
