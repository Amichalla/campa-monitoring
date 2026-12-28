package in.gov.campa.monitoring.service;

import in.gov.campa.monitoring.dto.RoleDashboardDtos.EntityDashboard;
import in.gov.campa.monitoring.dto.RoleDashboardDtos.NationalDashboard;
import in.gov.campa.monitoring.dto.RoleDashboardDtos.StateDashboard;
import in.gov.campa.monitoring.jpa.AppUser;

/**
 * Builds the three post-login dashboards of the BRD/FRS (National, State/UT, TPM&E entity).
 */
public interface RoleDashboardService {

    NationalDashboard national(AppUser u);

    StateDashboard state(AppUser u);

    EntityDashboard entity(AppUser u);
}
