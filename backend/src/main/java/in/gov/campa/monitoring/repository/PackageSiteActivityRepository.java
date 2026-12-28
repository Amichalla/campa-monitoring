package in.gov.campa.monitoring.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import in.gov.campa.monitoring.constant.SiteEnums.SiteStatus;
import in.gov.campa.monitoring.jpa.PackageSiteActivity;

public interface PackageSiteActivityRepository extends JpaRepository<PackageSiteActivity, Long> {
    List<PackageSiteActivity> findBySiteIdOrderBySeqAsc(Long siteId);

    List<PackageSiteActivity> findBySiteIdInOrderBySiteIdAscSeqAsc(Collection<Long> siteIds);

    List<PackageSiteActivity> findByPackageIdOrderBySiteIdAscSeqAsc(Long packageId);

    /** Re-points not-yet-completed package rows of these CAMPA activities to the log frame National just (un)mapped. */
    @Modifying(flushAutomatically = true)
    @Query("update PackageSiteActivity r set r.logframeId = :id, r.logframeCode = :code, r.logframeName = :name "
            + "where r.campaActivityId in :activityIds and r.status <> :done")
    int relinkLogframe(@Param("activityIds") Collection<Long> activityIds, @Param("id") Long logframeId, @Param("code") String code,
            @Param("name") String name, @Param("done") SiteStatus done);
}
