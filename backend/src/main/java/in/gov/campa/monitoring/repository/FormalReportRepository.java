package in.gov.campa.monitoring.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.constant.ReportEnums.ReportStatus;
import in.gov.campa.monitoring.constant.ReportEnums.ReportType;
import in.gov.campa.monitoring.jpa.FormalReport;

public interface FormalReportRepository extends JpaRepository<FormalReport, Long> {
    List<FormalReport> findByPackageIdOrderByTypeAscVersionDesc(Long packageId);

    List<FormalReport> findByPackageIdAndTypeOrderByVersionDesc(Long packageId, ReportType type);

    List<FormalReport> findByStatusAndPackageIdInOrderByReviewedAtDesc(ReportStatus status, Collection<Long> packageIds);

    List<FormalReport> findByStatusOrderByReviewedAtDesc(ReportStatus status);
}
