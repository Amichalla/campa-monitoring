package in.gov.campa.monitoring.dto;

import java.util.List;

/** Response contracts of the role dashboards (FRS screens: National, State/UT, TPM&E entity). */
public final class RoleDashboardDtos {
    private RoleDashboardDtos() {
    }

    /** {@code format}: number | inr-lakh | area | percent. */
    public record StatCard(String key, String label, double value, String format, String icon) {}

    /** Aggregates only - no locations (National). {@code band} 0-4 drives the map legend, -1 = no data. */
    public record StateMonitoring(Integer stateId, String stateName, long works, long selectedSites, long completedSites,
            double percent, int band, long packages) {}

    public record NationalDashboard(List<StatCard> stats, List<StateMonitoring> states, List<ReportDto> approvedReports,
            List<PackageDto> packages) {}

    public record StateDashboard(String stateName, List<StatCard> stats, List<PackageDto> packages, long pendingReviews) {}

    public record EntitySite(Long packageId, String packageLabel, String stateName, String cycle, SiteDto site) {}

    public record EntityDashboard(List<StatCard> stats, List<PackageDto> packages, List<EntitySite> sites) {}
}
