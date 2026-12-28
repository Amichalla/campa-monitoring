package in.gov.campa.monitoring.service;

import in.gov.campa.monitoring.dto.ScheduleDto;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.SelectionSchedule;

/**
 * Runs the random selection on the configured date, locks the result and auto-assigns it to the mapped TPM&E entity.
 * Runs hourly (and on start-up) for every due schedule; National can also trigger a due schedule manually.
 */
public interface SelectionService {

    ScheduleDto runNow(AppUser actor, Long scheduleId);

    void execute(SelectionSchedule s, AppUser actor);
}
