package in.gov.campa.monitoring.serviceImpl.apo;

import java.util.Map;

import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.serviceImpl.CampaWorkServiceImpl;

/**
 * States as identified by PARIVESH ({@code state_id}). The engine reuses the existing PARIVESH state register of the
 * CAMPA works module instead of introducing a parallel states table.
 */
public final class ApoStates {
    private ApoStates() {}

    public static Map<Integer, String> all() {
        return CampaWorkServiceImpl.STATES;
    }

    public static String name(Integer stateId) {
        return stateId == null ? null : CampaWorkServiceImpl.STATES.get(stateId);
    }

    public static int require(Integer stateId) {
        if (stateId == null || !CampaWorkServiceImpl.STATES.containsKey(stateId)) {
            throw ApiException.badRequest("Unknown PARIVESH state id " + stateId);
        }
        return stateId;
    }

    /** PARIVESH id of a state name (case-insensitive), or null. */
    public static Integer idOf(String stateName) {
        if (stateName == null) return null;
        return CampaWorkServiceImpl.STATES.entrySet().stream().filter(e -> e.getValue().equalsIgnoreCase(stateName.trim()))
                .map(Map.Entry::getKey).findFirst().orElse(null);
    }
}
