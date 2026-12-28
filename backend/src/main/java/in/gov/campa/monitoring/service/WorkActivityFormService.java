package in.gov.campa.monitoring.service;

import java.time.LocalDate;
import java.util.List;

import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.CampaWork;
import in.gov.campa.monitoring.jpa.Inspection;

/**
 * Opens a log-frame form for a single APO activity row of a work (e.g. "Watch and Ward"), so every activity of the
 * work is inspected on its own form and the work is complete only when all of them are.
 */
public interface WorkActivityFormService {

    /**
     * One APO activity row with its matched CAMPA activity, log frame and latest inspection.
     */
    record ActivityForm(int seq, String name, String description, Long campaActivityId, String logframeCode, String logframeName, boolean hasForm, Long inspectionId, String status, Double score, String inspector, Long inspectorId) {
    }

    List<ActivityForm> list(AppUser me, Long workId);

    List<ActivityForm> list(Long workId);

    /**
     * One inspection per APO activity of a work: returns the activity's inspection if it already exists (whoever holds
     * it), otherwise creates it on the log-frame form National built for the activity's CAMPA master entry. The form is
     * never chosen by the user, and an activity whose form has not been built yet cannot be inspected.
     */
    Inspection open(AppUser actor, Long workId, int seq, Long assigneeId, LocalDate dueDate);

    /**
     * Assigns every not-yet-inspected activity of the work to one inspector, skipping activities whose log-frame form
     * National has not built yet. Returns the inspections created.
     */
    List<Inspection> assignAll(AppUser actor, CampaWork w, AppUser inspector, LocalDate dueDate, String mode, Long seed);

    List<Inspection> assignAll(AppUser actor, Long workId, Long assigneeId, LocalDate dueDate);
}
