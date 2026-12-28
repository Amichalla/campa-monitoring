package in.gov.campa.monitoring.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.CampaHeading;

public interface CampaHeadingRepository extends JpaRepository<CampaHeading, Long> {
    List<CampaHeading> findByLevelAndActiveTrueOrderBySortOrderAscIdAsc(CampaHeading.Level level);

    List<CampaHeading> findByParentIdAndActiveTrueOrderBySortOrderAscIdAsc(Long parentId);
}
