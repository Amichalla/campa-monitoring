package in.gov.campa.monitoring.serviceImpl;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Component;

import in.gov.campa.monitoring.constant.ReportEnums.ReportType;
import in.gov.campa.monitoring.constant.SiteEnums.SiteStatus;
import in.gov.campa.monitoring.dto.EventDto;
import in.gov.campa.monitoring.dto.PackageDto;
import in.gov.campa.monitoring.dto.ReportDto;
import in.gov.campa.monitoring.dto.RevisionDto;
import in.gov.campa.monitoring.dto.ScheduleDto;
import in.gov.campa.monitoring.dto.SiteActivityDto;
import in.gov.campa.monitoring.dto.SiteDto;
import in.gov.campa.monitoring.jpa.FormalReport;
import in.gov.campa.monitoring.jpa.MonitoringPackage;
import in.gov.campa.monitoring.jpa.PackageEvent;
import in.gov.campa.monitoring.jpa.PackageSite;
import in.gov.campa.monitoring.jpa.PackageSiteActivity;
import in.gov.campa.monitoring.jpa.SelectionSchedule;
import in.gov.campa.monitoring.jpa.SelectionScheduleRevision;

/** Entity -> DTO mapping for the monitoring module (keeps controllers free of JPA entities). */
@Component
public class MonitoringMapper {

    public static String packageLabel(Integer no) {
        return no == null ? "Package" : no == 1 ? "Package I" : no == 2 ? "Package II" : "Package " + no;
    }

    public static List<String> codes(String csv) {
        return csv == null || csv.isBlank() ? List.of()
                : Arrays.stream(csv.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    public ScheduleDto schedule(SelectionSchedule s, String entityName, List<SelectionScheduleRevision> revisions) {
        return new ScheduleDto(s.getId(), s.getStateId(), s.getStateName(), s.getPackageNo(), s.getCycle(), s.getSelectionDate(),
                s.getOriginalDate(), s.getEntityUserId(), entityName, codes(s.getLogframeCodes()), s.getSamplePercent(),
                s.getStatus().name(), s.getPackageId(), s.getExecutedAt(), s.getLastMessage(), s.getRevisionCount(),
                revisions == null ? List.of() : revisions.stream().map(this::revision).toList(), s.getApoPackageId(), s.getApoPackageName());
    }

    public RevisionDto revision(SelectionScheduleRevision r) {
        return new RevisionDto(r.getId(), r.getPreviousDate(), r.getRevisedDate(), r.getReason(), r.getChangedByName(), r.getChangedAt());
    }

    public PackageDto pkg(MonitoringPackage p, List<PackageSite> sites, List<FormalReport> reports, List<String> actions) {
        long completed = sites.stream().filter(s -> s.getStatus() == SiteStatus.COMPLETED).count();
        long unable = sites.stream().filter(s -> s.getStatus() == SiteStatus.UNABLE_TO_VISIT).count();
        return new PackageDto(p.getId(), p.getStateId(), p.getStateName(), p.getPackageNo(), packageLabel(p.getPackageNo()),
                p.getCycle(), p.getStatus().name(), p.getStatus().getLabel(), p.getEntityUserId(), p.getEntityName(),
                p.getSiteCount(), p.getDivisionCount(), completed, unable, p.getSiteCount() - completed - unable,
                p.getStatus().locationsRevealed(), p.getStatus().readOnly(), p.getSelectionDate(), p.getSelectedAt(),
                p.getInitiatedAt(), p.getInitiatedByName(), p.getSubmittedAt(), p.getClosedAt(),
                latest(reports, ReportType.MID_TERM, p), latest(reports, ReportType.FINAL, p), actions);
    }

    private ReportDto latest(List<FormalReport> reports, ReportType type, MonitoringPackage p) {
        return reports.stream().filter(r -> r.getType() == type).max(Comparator.comparingInt(FormalReport::getVersion))
                .map(r -> report(r, p)).orElse(null);
    }

    public SiteDto site(PackageSite s) {
        return site(s, List.of());
    }

    public SiteDto site(PackageSite s, List<SiteActivityDto> activities) {
        return new SiteDto(s.getId(), s.getWorkId(), s.getWorkCode(), s.getDivisionName(), s.getLogframeCode(), s.getActivityName(),
                s.getWorkTypeName(), s.getLatitude(), s.getLongitude(), name(s.getStratum()), name(s.getStatus()),
                name(s.getSyncStatus()), name(s.getEvidenceStatus()), s.getEvidenceReason(), s.getUnableReason(),
                s.getInspectionId(), s.getCompletedAt(), s.getUpdatedByName(), activities, s.getAssignedToId(), s.getAssignedToName());
    }

    public SiteActivityDto siteActivity(PackageSiteActivity a, String campaPath, String inspectionStatus, Long approverId) {
        return new SiteActivityDto(a.getId(), a.getSeq(), a.getActivityName(), a.getDescription(), a.getCampaActivityId(), campaPath,
                a.getLogframeId(), a.getLogframeCode(), a.getLogframeName(), a.getInspectionId(), name(a.getStatus()), a.getScore(),
                a.getCompletedAt(), inspectionStatus, approverId);
    }

    public ReportDto report(FormalReport r, MonitoringPackage p) {
        return new ReportDto(r.getId(), r.getPackageId(), r.getType().name(), r.getType().getLabel(), r.getVersion(),
                r.getAttachmentId(), r.getFileName(), r.getSizeBytes(), r.getStatus().name(), r.getUploadedByName(),
                r.getUploadedAt(), r.getReviewedByName(), r.getReviewedAt(), r.getRemarks(),
                p == null ? null : p.getStateName(), p == null ? null : p.getPackageNo(), p == null ? null : p.getCycle());
    }

    public EventDto event(PackageEvent e) {
        return new EventDto(e.getId(), e.getAction(), e.getDetail(), e.getActorName(), e.getActorRole(), e.getAt());
    }

    private static String name(Enum<?> e) {
        return e == null ? null : e.name();
    }
}
