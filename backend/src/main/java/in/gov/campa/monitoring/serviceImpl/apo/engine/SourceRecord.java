package in.gov.campa.monitoring.serviceImpl.apo.engine;

import java.math.BigDecimal;

/**
 * One PARIVESH progress activity line flattened with its work context. Only fields present in the PARIVESH
 * getProgresStateDetail response are carried. Lives only for the duration of one parse step.
 *
 * @param externalId        activity_list[].id (authoritative progress record id)
 * @param activityId        work.major_id      (classification level 1)
 * @param subActivityId     work.majorhead_id  (classification level 2)
 * @param workTypeId        work.work_type     (classification level 3)
 * @param activityTypeName  activity_list[].activity_name (classification level 4, resolved to an id by name)
 * @param notCoveredMarker  a configured "Not covered in APO" marker was found in the work or line fields
 */
public record SourceRecord(Long externalId, Long workId, String workCode, Integer stateId, Integer divId, String divisionName,
        Integer activityId, String activityName, Integer subActivityId, String subActivityName, Integer workTypeId,
        String workTypeName, String activityTypeName, String financialYear, BigDecimal quantity, BigDecimal costing,
        BigDecimal fundNationalCampa, BigDecimal utilisedFund, BigDecimal approvedPhysicalHa,
        BigDecimal activityCarriedOutHa, boolean notCoveredMarker) {}
