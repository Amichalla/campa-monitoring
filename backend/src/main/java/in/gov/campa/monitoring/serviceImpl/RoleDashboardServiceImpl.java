package in.gov.campa.monitoring.serviceImpl;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.constant.PackageStatus;
import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.constant.SiteEnums.SiteStatus;
import in.gov.campa.monitoring.dto.PackageDto;
import in.gov.campa.monitoring.dto.RoleDashboardDtos.EntityDashboard;
import in.gov.campa.monitoring.dto.RoleDashboardDtos.EntitySite;
import in.gov.campa.monitoring.dto.RoleDashboardDtos.NationalDashboard;
import in.gov.campa.monitoring.dto.RoleDashboardDtos.StatCard;
import in.gov.campa.monitoring.dto.RoleDashboardDtos.StateDashboard;
import in.gov.campa.monitoring.dto.RoleDashboardDtos.StateMonitoring;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.MonitoringPackage;
import in.gov.campa.monitoring.jpa.PackageSite;
import in.gov.campa.monitoring.repository.CampaWorkRepository;
import in.gov.campa.monitoring.repository.InspectionRepository;
import in.gov.campa.monitoring.repository.PackageSiteRepository;
import in.gov.campa.monitoring.security.MonitoringAccess;
import in.gov.campa.monitoring.service.PackageService;
import in.gov.campa.monitoring.service.ReportService;
import in.gov.campa.monitoring.service.RoleDashboardService;

/** Builds the three post-login dashboards of the BRD/FRS (National, State/UT, TPM&E entity). */
@Service
public class RoleDashboardServiceImpl implements RoleDashboardService {
    private final CampaWorkRepository works;
    private final InspectionRepository inspections;
    private final PackageSiteRepository sites;
    private final PackageService packages;
    private final ReportService reports;
    private final MonitoringAccess access;
    private final MonitoringMapper mapper;
    private final in.gov.campa.monitoring.serviceImpl.WorkQueryCache cache;

    public RoleDashboardServiceImpl(CampaWorkRepository works, InspectionRepository inspections, PackageSiteRepository sites,
            PackageService packages, ReportService reports, MonitoringAccess access, MonitoringMapper mapper,
            in.gov.campa.monitoring.serviceImpl.WorkQueryCache cache) {
        this.cache = cache;
        this.works = works;
        this.inspections = inspections;
        this.sites = sites;
        this.packages = packages;
        this.reports = reports;
        this.access = access;
        this.mapper = mapper;
    }

    @Transactional
    @Override
    public NationalDashboard national(AppUser u) {
        access.requireNational(u);
        List<Object[]> fin = stateFinance();
        Map<Integer, Double> area = areaByState();
        long totalWorks = 0;
        double approved = 0, utilised = 0;
        for (Object[] r : fin) {
            totalWorks += ((Number) r[2]).longValue();
            approved += ((Number) r[5]).doubleValue();
            utilised += ((Number) r[4]).doubleValue();
        }
        List<PackageDto> pkgs = packages.list(u);
        Map<Integer, List<PackageDto>> byState = pkgs.stream().filter(p -> p.stateId() != null)
                .collect(Collectors.groupingBy(PackageDto::stateId));
        List<StateMonitoring> states = new ArrayList<>();
        for (Object[] r : fin) {
            Integer id = (Integer) r[0];
            List<PackageDto> ps = byState.getOrDefault(id, List.of());
            long selected = ps.stream().mapToLong(PackageDto::siteCount).sum();
            long done = ps.stream().mapToLong(p -> p.completed() + p.unableToVisit()).sum();
            double pct = selected == 0 ? 0 : Math.round(done * 1000.0 / selected) / 10.0;
            states.add(new StateMonitoring(id, (String) r[1], ((Number) r[2]).longValue(), selected, done, pct,
                    selected == 0 ? -1 : band(pct), ps.size()));
        }
        List<StatCard> stats = List.of(
                new StatCard("projects", "APO Works Approved", totalWorks, "number", "file-check"),
                new StatCard("funds", "Funds Approved by National CAMPA", lakh(approved), "inr-lakh", "rupee"),
                new StatCard("utilised", "Funds Utilised", lakh(utilised), "inr-lakh", "coins"),
                new StatCard("area", "Area under Afforestation", area.values().stream().mapToDouble(Double::doubleValue).sum(), "area", "trees"),
                new StatCard("states", "States/UTs Covered", fin.size(), "number", "map-pinned"),
                new StatCard("inspections", "Inspections", inspections.count(), "number", "clipboard"));
        return new NationalDashboard(stats, states, reports.approved(u), pkgs);
    }

    @Transactional
    @Override
    public StateDashboard state(AppUser u) {
        if (u.getRole() != Role.STATE_REVIEWER) throw ApiException.forbidden("State/UT dashboard is for the State/UT Authority");
        String stateName = u.getStateName();
        List<PackageDto> pkgs = packages.list(u);
        Object[] fin = stateFinance().stream()
                .filter(r -> stateName != null && stateName.equalsIgnoreCase(String.valueOf(r[1]))).findFirst().orElse(null);
        Map<Integer, Double> area = areaByState();
        long closed = pkgs.stream().filter(p -> PackageStatus.CLOSED.name().equals(p.status())).count();
        long monitored = pkgs.stream().mapToLong(p -> p.completed() + p.unableToVisit()).sum();
        List<StatCard> stats = List.of(
                new StatCard("packages", "Total Packages", pkgs.size(), "number", "package"),
                new StatCard("completed", "Completed", closed, "number", "check-circle"),
                new StatCard("ongoing", "Ongoing", pkgs.size() - closed, "number", "hourglass"),
                new StatCard("funds", "Funds Approved by National CAMPA", fin == null ? 0 : lakh(((Number) fin[5]).doubleValue()), "inr-lakh", "rupee"),
                new StatCard("area", "Area under Afforestation", fin == null ? 0 : area.getOrDefault((Integer) fin[0], 0d), "area", "trees"),
                new StatCard("sites", "Sites Monitored", monitored, "number", "map-pinned"));
        long pending = pkgs.stream().filter(p -> p.actions().contains("REVIEW")).count();
        return new StateDashboard(stateName, stats, pkgs, pending);
    }

    @Transactional
    @Override
    public EntityDashboard entity(AppUser u) {
        if (!u.getRole().isTpme()) throw ApiException.forbidden("TPM&E dashboard is for TPM&E users");
        List<MonitoringPackage> visible = access.visiblePackages(u);
        List<PackageDto> pkgs = packages.list(u);
        Map<Long, MonitoringPackage> byId = new HashMap<>();
        visible.forEach(p -> byId.put(p.getId(), p));
        List<Long> revealed = visible.stream().filter(p -> p.getStatus().locationsRevealed()).map(MonitoringPackage::getId).toList();
        List<PackageSite> ps = revealed.isEmpty() ? List.of() : sites.findByPackageIdIn(revealed);
        List<EntitySite> rows = ps.stream().map(s -> {
            MonitoringPackage p = byId.get(s.getPackageId());
            return new EntitySite(p.getId(), MonitoringMapper.packageLabel(p.getPackageNo()), p.getStateName(), p.getCycle(), mapper.site(s));
        }).toList();
        long assigned = pkgs.stream().mapToLong(PackageDto::siteCount).sum();
        long completed = ps.stream().filter(s -> s.getStatus() == SiteStatus.COMPLETED).count();
        long unable = ps.stream().filter(s -> s.getStatus() == SiteStatus.UNABLE_TO_VISIT).count();
        List<StatCard> stats = List.of(
                new StatCard("packages", "Assigned Packages", pkgs.size(), "number", "package"),
                new StatCard("sites", "Assigned Sites", assigned, "number", "map-pinned"),
                new StatCard("completed", "Completed", completed, "number", "check-circle"),
                new StatCard("pending", "Pending", Math.max(0, ps.size() - completed - unable), "number", "hourglass"),
                new StatCard("unable", "Unable to Visit", unable, "number", "ban"));
        return new EntityDashboard(stats, pkgs, rows);
    }

    /** PARIVESH amounts are in rupees; the "inr-lakh" stat cards expect lakh. */
    public static double lakh(double rupees) {
        return Math.round(rupees / 1000.0) / 100.0;
    }

    private Map<Integer, Double> areaByState() {
        Map<Integer, Double> m = new HashMap<>();
        for (Object[] r : cache.get("areaByState", works::areaByState)) m.put((Integer) r[0], ((Number) r[1]).doubleValue());
        return m;
    }

    /** Per-State totals over every APO work - cached until the next PARIVESH sync writes works. */
    private List<Object[]> stateFinance() {
        return cache.get("stateFinance", works::stateFinance);
    }

    /** Legend bands of the State map (FRS National dashboard): 0 = <25%, 1 = 25-50, 2 = 50-75, 3 = >=75%; -1 = not available. */
    public static int band(double pct) {
        if (pct >= 75) return 3;
        if (pct >= 50) return 2;
        if (pct >= 25) return 1;
        return 0;
    }
}
