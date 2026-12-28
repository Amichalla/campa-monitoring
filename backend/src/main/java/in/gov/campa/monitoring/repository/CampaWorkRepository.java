package in.gov.campa.monitoring.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import in.gov.campa.monitoring.jpa.CampaWork;

public interface CampaWorkRepository extends JpaRepository<CampaWork, Long>, JpaSpecificationExecutor<CampaWork> {

    @Query("select w.stateId, w.stateName, count(w) from CampaWork w group by w.stateId, w.stateName order by w.stateName")
    List<Object[]> stateCounts();

    @Query("select distinct w.divId, w.divisionName from CampaWork w where w.stateId = ?1 order by w.divisionName")
    List<Object[]> divisions(Integer stateId);

    @Query("select distinct w.finYear from CampaWork w order by w.finYear desc")
    List<String> finYears();

    @Query("select distinct w.mainName from CampaWork w order by w.mainName")
    List<String> mainNames();

    @Query("select distinct w.majorheadName from CampaWork w order by w.majorheadName")
    List<String> majorheads();

    @Query("select distinct w.workTypeName from CampaWork w where w.workTypeName is not null order by w.workTypeName")
    List<String> workTypes();

    long countByStateId(Integer stateId);

    List<CampaWork> findByStateIdAndFinYear(Integer stateId, String finYear);

    List<CampaWork> findByStateNameIgnoreCase(String stateName);

    /** stateId, stateName, works, total cost, utilised, national fund. */
    @Query("select w.stateId, w.stateName, count(w), coalesce(sum(w.totalCosting),0), coalesce(sum(w.utilisedFund),0), "
            + "coalesce(sum(w.fundNational),0) from CampaWork w group by w.stateId, w.stateName order by w.stateName")
    List<Object[]> stateFinance();

    /**
     * stateId, treated area (ha) for block plantation units. Achievement is capped at the approved physical target per
     * work, so data-entry outliers in "activity carried out" (e.g. 22,65,000 ha against 304 ha approved) don't inflate it.
     */
    @Query("select w.stateId, coalesce(sum(case when coalesce(w.carriedOut,0) < coalesce(w.approvedPhysical,0) "
            + "then coalesce(w.carriedOut,0) else coalesce(w.approvedPhysical,0) end),0) "
            + "from CampaWork w where lower(w.unitHeading) like '%(ha%' and coalesce(w.approvedPhysical,0) <= "
            + CampaWork.MAX_PLAUSIBLE_HA + " group by w.stateId")
    List<Object[]> areaByState();

    long countBySource(String source);
}
