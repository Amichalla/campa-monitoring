package in.gov.campa.monitoring.service;

import java.util.List;

import in.gov.campa.monitoring.constant.PackageStatus;
import in.gov.campa.monitoring.dto.ReportDto;
import in.gov.campa.monitoring.dto.ReportUploadRequest;
import in.gov.campa.monitoring.dto.ReviewRequest;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.MonitoringPackage;

/**
 * Formal reports (scanned PDFs): Mid-term/Half-yearly after online submission, Final after Mid-term approval.
 * Each upload is a new version reviewed by the State; approval makes it visible to National and Final approval closes
 * the package automatically (BRD §4.7-4.8).
 */
public interface ReportService {

    ReportDto upload(AppUser u, Long packageId, ReportUploadRequest r);

    ReportDto review(AppUser u, Long reportId, ReviewRequest r);

    /**
     * National: State-approved reports only (view/download). State: approved reports of own State.
     */
    List<ReportDto> approved(AppUser u);

    /**
     * Mid-term and Final reports follow independent workflows; the package status shows the most advanced one
     * (Final before Mid-term), falling back to Online Data Submitted.
     */
    PackageStatus deriveStatus(Long packageId);

    /**
     * Report types the viewer can act on now: uploadable (entity) or reviewable (State).
     */
    List<String> reportActions(AppUser u, MonitoringPackage p);
}
