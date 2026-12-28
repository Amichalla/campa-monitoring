package in.gov.campa.monitoring.service;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;

import in.gov.campa.monitoring.dto.CircleDto;
import in.gov.campa.monitoring.dto.DivisionDto;
import in.gov.campa.monitoring.dto.StateDto;
import in.gov.campa.monitoring.dto.SyncResultDto;

/**
 * State -> Circle -> Division hierarchy. Served from the database (seeded from the bundled PARIVESH snapshot);
 * a state / circle without rows is fetched live from PARIVESH on first use, and National can refresh on demand.
 */
public interface LocationService {

    List<StateDto> states();

    List<CircleDto> circles(Integer stateId);

    /**
     * Divisions of a circle, or of the whole state when {@code circleId} is null.
     */
    List<DivisionDto> divisions(Integer stateId, Long circleId);

    /**
     * div_id -> division (with its circle) for joining APO works to the hierarchy.
     */
    Map<Long, DivisionDto> divisionsById(Collection<Long> divIds);

    /**
     * Re-fetches circles and divisions from PARIVESH for one state, or all states when {@code stateId} is null.
     */
    SyncResultDto sync(Integer stateId);

    /**
     * Loads the bundled snapshot ([{id, code, name, abbr, censusCode, region, type, circles[{id, name, officeType, divisions[]}]}]).
     */
    int seed(JsonNode snapshot);

    long stateCount();
}
