package in.gov.campa.monitoring.service;

import java.util.List;

import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.jpa.UserDevice;

public interface DeviceService {

    /**
     * Records the device on the inspection and registers / refreshes it against the saving user's hierarchy.
     */
    UserDevice record(AppUser user, Inspection i, String deviceUuid, String userAgent, boolean submit);

    /**
     * Devices visible to the actor, following the TPM&E hierarchy.
     */
    List<UserDevice> visible(AppUser actor);
}
