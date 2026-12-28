package in.gov.campa.monitoring.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import in.gov.campa.monitoring.jpa.CampaActivity;

public interface CampaActivityRepository extends JpaRepository<CampaActivity, Long> {
    List<CampaActivity> findBySubActivityIdAndWorkTypeIdAndActiveTrueOrderBySortOrderAscIdAsc(Long subActivityId, Integer workTypeId);

    List<CampaActivity> findBySubActivityIdAndActiveTrueOrderByWorkTypeIdAscSortOrderAsc(Long subActivityId);

    List<CampaActivity> findByHeadingIdAndActiveTrueOrderBySubActivityIdAscWorkTypeIdAscSortOrderAsc(Long headingId);

    List<CampaActivity> findByActiveTrueOrderByHeadingIdAscSubActivityIdAscWorkTypeIdAscSortOrderAsc();

    List<CampaActivity> findByLogframeIdOrderBySubActivityIdAscWorkTypeIdAscSortOrderAsc(Long logframeId);

    Optional<CampaActivity> findBySubActivityIdAndWorkTypeIdAndActivityId(Long subActivityId, Integer workTypeId, Long activityId);

    List<CampaActivity> findByIdIn(Collection<Long> ids);

    long countByLogframeId(Long logframeId);

    @Query("select distinct a.workTypeId from CampaActivity a where a.subActivityId = ?1 and a.active = true")
    List<Integer> workTypeIds(Long subActivityId);

    @Query("select a.logframeId, count(a) from CampaActivity a where a.logframeId is not null group by a.logframeId")
    List<Object[]> countByLogframe();
}
