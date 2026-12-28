package in.gov.campa.monitoring.dto;

import java.time.Instant;

import com.fasterxml.jackson.databind.JsonNode;

import in.gov.campa.monitoring.jpa.CampaWork;
import in.gov.campa.monitoring.serviceImpl.WorkInspectionSupport;

public record WorkDto(
        Long workId,
        String workCode,
        Integer stateId,
        String stateName,
        Long divId,
        String divisionName,
        String mainName,
        String majorheadName,
        String finYear,
        Integer workType,
        String workTypeName,
        String unitHeading,
        Double quantity,
        Double approvedPhysical,
        Double carriedOut,
        Double fundNational,
        Double totalCosting,
        Double utilisedFund,
        Double latitude,
        Double longitude,
        boolean dataAvailable,
        int activityCount,
        int kmlCount,
        String logframeCode,
        String source,
        Instant syncedAt,
        Double physicalPct,
        Double financialPct,
        Double weight,
        Long inspectionId,
        String inspectionStatus,
        Double inspectionScore,
        String inspectorName,
        int inspectionCount,
        JsonNode activities) {

    public record InspectionRef(Long id, String status, Double score, String inspector, int count) {}

    private static final java.util.List<String> PROGRESS_KEYS = java.util.List.of("quantity", "carriedOut", "costing",
            "fundNational", "utilisedFund");

    /**
     * TPM&E field view (Facilitator / Team Lead / Ground Worker): only the activity name, description and physical
     * target are shared, so inspectors verify on the ground without seeing reported progress or any amounts.
     */
    public WorkDto targetsOnly() {
        JsonNode acts = activities;
        if (acts != null && acts.isArray()) {
            acts = acts.deepCopy();
            for (JsonNode a : acts) {
                if (!(a instanceof com.fasterxml.jackson.databind.node.ObjectNode o)) continue;
                if (o.path("approvedPhysical").isMissingNode() || o.path("approvedPhysical").isNull()) {
                    if (o.hasNonNull("quantity")) o.set("approvedPhysical", o.get("quantity"));
                }
                o.remove(PROGRESS_KEYS);
            }
        }
        Double target = approvedPhysical != null ? approvedPhysical : quantity;
        return new WorkDto(workId, workCode, stateId, stateName, divId, divisionName, mainName, majorheadName, finYear,
                workType, workTypeName, unitHeading, null, target, null, null, null, null, latitude, longitude,
                dataAvailable, activityCount, kmlCount, logframeCode, source, syncedAt, null, null, weight, inspectionId,
                inspectionStatus, inspectionScore, inspectorName, inspectionCount, acts);
    }

    public WorkDto forRole(in.gov.campa.monitoring.constant.Role role) {
        return role != null && role.isTpme() ? targetsOnly() : this;
    }

    public static WorkDto of(CampaWork w, InspectionRef ref, JsonNode activities) {
        return new WorkDto(w.getWorkId(), w.getWorkCode(), w.getStateId(), w.getStateName(), w.getDivId(),
                w.getDivisionName(), w.getMainName(), w.getMajorheadName(), w.getFinYear(), w.getWorkType(),
                w.getWorkTypeName(), w.getUnitHeading(), w.getQuantity(), w.getApprovedPhysical(), w.getCarriedOut(),
                w.getFundNational(), w.getTotalCosting(), w.getUtilisedFund(), w.getLatitude(), w.getLongitude(),
                w.isDataAvailable(), w.getActivityCount(), w.getKmlCount(), w.getLogframeCode(), w.getSource(),
                w.getSyncedAt(), WorkInspectionSupport.pct(w.getCarriedOut(), w.getApprovedPhysical()),
                WorkInspectionSupport.pct(w.getUtilisedFund(), w.getFundNational()), WorkInspectionSupport.weight(w),
                ref == null ? null : ref.id(), ref == null ? null : ref.status(), ref == null ? null : ref.score(),
                ref == null ? null : ref.inspector(), ref == null ? 0 : ref.count(), activities);
    }
}
