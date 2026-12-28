package in.gov.campa.monitoring.service;

import java.util.List;

import in.gov.campa.monitoring.dto.ScheduleDto;
import in.gov.campa.monitoring.dto.ScheduleRequest;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.SelectionSchedule;

/**
 * National configuration of random-selection dates with full revision history (BRD §4.1).
 */
public interface ScheduleService {

    List<ScheduleDto> list(AppUser actor);

    ScheduleDto get(AppUser actor, Long id);

    ScheduleDto create(AppUser actor, ScheduleRequest r);

    /**
     * Revision: date changes require a reason and are stored as history; executed schedules are locked.
     */
    ScheduleDto revise(AppUser actor, Long id, ScheduleRequest r);

    void delete(AppUser actor, Long id);

    SelectionSchedule load(Long id);
}
