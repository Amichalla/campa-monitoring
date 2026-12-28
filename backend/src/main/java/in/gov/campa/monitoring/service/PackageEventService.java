package in.gov.campa.monitoring.service;

import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.MonitoringPackage;
import in.gov.campa.monitoring.jpa.PackageEvent;

/**
 * Audit trail + notifications. Notifications go to the TPM&E entity and the State only - never National (BRD §7).
 */
public interface PackageEventService {

    PackageEvent record(Long packageId, Long scheduleId, String action, String detail, AppUser actor);

    void notifyParties(MonitoringPackage p, boolean entity, boolean state, String title, String body);
}
