package in.gov.campa.monitoring.service;

import java.util.Map;

import in.gov.campa.monitoring.jpa.AppUser;

public interface DashboardService {

    Map<String, Object> stats(AppUser u);
}
