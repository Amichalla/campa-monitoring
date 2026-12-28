package in.gov.campa.monitoring.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.Inspection;

public interface InspectionRepository extends JpaRepository<Inspection, Long>, JpaSpecificationExecutor<Inspection> {

    @Query("select i.work.workId, i.id, i.status, i.score, i.inspector.fullName from Inspection i where i.work.workId in ?1 order by i.id")
    List<Object[]> byWorks(Collection<Long> workIds);

    @Query("select distinct i.work.workId from Inspection i where i.work is not null")
    List<Long> inspectedWorkIds();

    List<Inspection> findByWorkWorkIdOrderByIdDesc(Long workId);

    @Query("select i.inspector.id, count(i) from Inspection i where i.inspector.id in ?1 and i.status in ?2 group by i.inspector.id")
    List<Object[]> openLoad(Collection<Long> userIds, Collection<Inspection.Status> statuses);

    /** inspector id, status, count - per-member work summary. */
    @Query("select i.inspector.id, i.status, count(i) from Inspection i where i.inspector.id in ?1 group by i.inspector.id, i.status")
    List<Object[]> statusCounts(Collection<Long> userIds);

    /** id, status, inspector id, inspector role, team lead id, facilitator id - enough to resolve the approver. */
    @Query("select i.id, i.status, ins.id, ins.role, tl.id, f.id from Inspection i left join i.inspector ins"
            + " left join i.teamLead tl left join i.facilitator f where i.id in ?1")
    List<Object[]> approvalInfo(Collection<Long> ids);

    /** Open work of a ground worker follows their current team lead (who views and approves it). */
    @Modifying(flushAutomatically = true)
    @Query("update Inspection i set i.teamLead = ?2 where i.inspector.id = ?1 and i.status in ?3")
    int setTeamLead(Long inspectorId, AppUser teamLead, Collection<Inspection.Status> statuses);

    /** Moves the inspections of a replaced Portal Facilitator to the new one. */
    @Modifying(flushAutomatically = true)
    @Query("update Inspection i set i.facilitator = ?2 where i.facilitator.id = ?1")
    int replaceFacilitator(Long oldFacilitatorId, AppUser newFacilitator);
}