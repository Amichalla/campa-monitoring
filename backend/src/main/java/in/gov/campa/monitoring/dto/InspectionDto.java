package in.gov.campa.monitoring.dto;

import java.time.Instant;
import java.time.LocalDate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.serviceImpl.InspectionServiceImpl;

public record InspectionDto(
        Long id,
        String code,
        Long activityId,
        String activityName,
        String activityCategory,
        Long formId,
        String formName,
        int formVersion,
        String siteName,
        String stateName,
        String divisionName,
        String finYear,
        Double latitude,
        Double longitude,
        Inspection.Status status,
        Double score,
        String grade,
        Long inspectorId,
        String inspectorName,
        Long teamLeadId,
        String teamLeadName,
        Long facilitatorId,
        String facilitatorName,
        String assignedByName,
        LocalDate dueDate,
        int photoCount,
        Instant createdAt,
        Instant updatedAt,
        Instant submittedAt,
        Instant approvedAt,
        String reviewComment,
        String aiSummary,
        JsonNode answers,
        JsonNode scoreBreakdown,
        Long workId,
        String workCode,
        String majorheadName,
        Double workWeight,
        Double logframeScore,
        String assignmentMode,
        JsonNode composite,
        WorkDto work,
        Integer workActivitySeq,
        String workActivityName,
        Long campaActivityId,
        String activityHead,
        String workTypeName,
        Long approverId,
        String approverName,
        String approverRole,
        String deviceUuid,
        String submitDeviceUuid) {

    public static String codeOf(Inspection i) {
        return "INSP-" + (i.getFinYear() == null ? "" : i.getFinYear().replace("-", "") + "-") + String.format("%05d", i.getId());
    }

    public static InspectionDto of(Inspection i, ObjectMapper mapper, boolean full) {
        return of(i, mapper, full, null);
    }

    /** {@code viewer} = role of the requesting user; TPM&E users get the physical-target-only view of the APO work. */
    public static InspectionDto of(Inspection i, ObjectMapper mapper, boolean full, in.gov.campa.monitoring.constant.Role viewer) {
        JsonNode answers = null;
        JsonNode breakdown = null;
        JsonNode composite = null;
        WorkDto work = null;
        var w = i.getWork();
        if (full) {
            try {
                answers = mapper.readTree(i.getAnswersJson() == null ? "{}" : i.getAnswersJson());
                breakdown = i.getScoreBreakdownJson() == null ? null : mapper.readTree(i.getScoreBreakdownJson());
                composite = i.getCompositeJson() == null ? null : mapper.readTree(i.getCompositeJson());
                if (w != null) work = WorkDto.of(w, null, mapper.readTree(w.getActivitiesJson() == null ? "[]" : w.getActivitiesJson()));
            } catch (Exception ignored) {
                // keep nulls
            }
            if (viewer != null && viewer.isTpme() && work != null) work = work.targetsOnly();
        }
        return new InspectionDto(i.getId(), codeOf(i),
                i.getActivity() == null ? null : i.getActivity().getId(),
                i.getActivity() == null ? null : i.getActivity().getName(),
                i.getActivity() == null ? null : i.getActivity().getCategory(),
                i.getForm() == null ? null : i.getForm().getId(),
                i.getForm() == null ? null : i.getForm().getName(),
                i.getForm() == null ? 0 : i.getForm().getVersion(),
                i.getSiteName(), i.getStateName(), i.getDivisionName(), i.getFinYear(), i.getLatitude(),
                i.getLongitude(), i.getStatus(), i.getScore(), i.getGrade(),
                id(i.getInspector()), name(i.getInspector()), id(i.getTeamLead()), name(i.getTeamLead()),
                id(i.getFacilitator()), name(i.getFacilitator()), name(i.getAssignedBy()), i.getDueDate(),
                i.getPhotoCount(), i.getCreatedAt(), i.getUpdatedAt(), i.getSubmittedAt(), i.getApprovedAt(),
                i.getReviewComment(), full ? i.getAiSummary() : null, answers, breakdown,
                w == null ? null : w.getWorkId(), w == null ? null : w.getWorkCode(), w == null ? null : w.getMajorheadName(),
                i.getWorkWeight(), i.getLogframeScore(), i.getAssignmentMode(), composite, work,
                i.getWorkActivitySeq(), i.getWorkActivityName(), i.getCampaActivityId(),
                w == null ? null : w.getMainName(), w == null ? null : w.getWorkTypeName(),
                id(InspectionServiceImpl.approver(i)), name(InspectionServiceImpl.approver(i)),
                InspectionServiceImpl.approver(i) == null ? null : InspectionServiceImpl.approver(i).getRole().getLabel(),
                i.getDeviceUuid(), i.getSubmitDeviceUuid());
    }

    private static Long id(AppUser u) {
        return u == null ? null : u.getId();
    }

    private static String name(AppUser u) {
        return u == null ? null : u.getFullName();
    }
}
