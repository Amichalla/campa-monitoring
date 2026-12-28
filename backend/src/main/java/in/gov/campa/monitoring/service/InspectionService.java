package in.gov.campa.monitoring.service;

import java.time.LocalDate;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.data.jpa.domain.Specification;

import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.CampaWork;
import in.gov.campa.monitoring.jpa.Inspection.Status;
import in.gov.campa.monitoring.jpa.Inspection;

public interface InspectionService {

    record CreateRequest(Long activityId, Long formId, String siteName, String stateName, String divisionName, String finYear, Long assigneeId, LocalDate dueDate, Long workId) {
    }

    record Filter(Status status, Long activityId, String stateName, String q) {
    }

    /**
     * APO activity an inspection is limited to: its 1-based position, name and CAMPA master activity.
     */
    record ActivityTarget(int seq, String name, Long campaActivityId) {
    }

    /**
     * Row-level visibility according to the TPM&E hierarchy. Reporting roles (National, CEO, State/UT, DFO) only see
     * an activity inspection once its approver (team lead / facilitator) has approved it.
     */
    Specification<Inspection> scope(AppUser u, Filter f);

    List<Inspection> list(AppUser u, Filter f);

    Inspection getVisible(AppUser u, Long id);

    Inspection create(AppUser actor, CreateRequest r);

    /**
     * Checks the actor may assign work to the given user (own team only). Null assignee = the actor.
     */
    AppUser resolveInspector(AppUser actor, Long assigneeId);

    /**
     * Creates a logbook inspection for a PARIVESH APO work, choosing the log frame from its major head.
     */
    Inspection createForWork(AppUser actor, CampaWork w, AppUser inspector, Long formId, LocalDate dueDate, String mode, Long seed);

    Inspection createForWork(AppUser actor, CampaWork w, AppUser inspector, Long formId, LocalDate dueDate, String mode, Long seed, ActivityTarget target);

    JsonNode schemaOf(Inspection i);

    Inspection saveAnswers(AppUser actor, Long id, JsonNode answers, String deviceUuid, String userAgent);

    Inspection submit(AppUser actor, Long id, JsonNode answers, String deviceUuid, String userAgent);

    Inspection review(AppUser actor, Long id, String action, String comment);

    Inspection regenerateSummary(AppUser actor, Long id);
}
