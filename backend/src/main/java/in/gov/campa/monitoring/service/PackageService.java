package in.gov.campa.monitoring.service;

import java.util.List;
import java.util.Map;

import in.gov.campa.monitoring.dto.CompletenessDto;
import in.gov.campa.monitoring.dto.EvidenceRequest;
import in.gov.campa.monitoring.dto.OtpSentDto;
import in.gov.campa.monitoring.dto.PackageDetailDto;
import in.gov.campa.monitoring.dto.PackageDto;
import in.gov.campa.monitoring.dto.SiteDto;
import in.gov.campa.monitoring.dto.UnableToVisitRequest;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.FormalReport;
import in.gov.campa.monitoring.jpa.MonitoringPackage;
import in.gov.campa.monitoring.jpa.PackageSite;
import in.gov.campa.monitoring.jpa.PackageSiteActivity;

/**
 * Package lifecycle: initiation, field status, completeness check and OTP-confirmed online submission (BRD §4.2-4.6).
 */
public interface PackageService {

    List<PackageDto> list(AppUser u);

    PackageDetailDto detail(AppUser u, Long id);

    /**
     * Irreversible: reveals the package's locations to the TPM&E entity and State (BRD §4.2).
     */
    PackageDto initiate(AppUser u, Long id, boolean confirmed);

    /** Distributes not-yet-assigned works/sites to the entity's ground workers (also done automatically on initiation). */
    PackageDto distribute(AppUser u, Long id);

    /**
     * Opens (or creates) the logbook inspection for one APO activity of the site, using the form of the log frame linked
     * to that CAMPA activity. Legacy sites (whole-work inspection) keep their single form.
     */
    Map<String, Object> openForm(AppUser u, Long siteId, Long siteActivityId);

    SiteDto unableToVisit(AppUser u, Long siteId, UnableToVisitRequest r);

    SiteDto evidence(AppUser u, Long siteId, EvidenceRequest r);

    CompletenessDto completeness(AppUser u, Long id);

    CompletenessDto completeness(List<PackageSite> ps, boolean withSites);

    OtpSentDto requestOtp(AppUser u, Long id);

    /**
     * Final online submission (verified OTP). OTP verification commits separately so failed attempts are counted.
     */
    PackageDto submit(AppUser u, Long id, String code);

    /**
     * Pulls inspection status into the site (activity-wise or whole-work) and flags evidence captured outside the boundary.
     */
    void refresh(MonitoringPackage p, List<PackageSite> ps);

    void refresh(MonitoringPackage p, List<PackageSite> ps, Map<Long, List<PackageSiteActivity>> bySite);

    List<FormalReport> visibleReports(AppUser u, MonitoringPackage p);

    /**
     * UI hints: which workflow buttons the viewer may use right now.
     */
    List<String> actions(AppUser u, MonitoringPackage p);

    MonitoringPackage load(Long id);
}
