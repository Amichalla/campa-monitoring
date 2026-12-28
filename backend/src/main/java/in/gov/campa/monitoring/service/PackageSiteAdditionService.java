package in.gov.campa.monitoring.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.constant.PackageStatus;
import in.gov.campa.monitoring.constant.SiteEnums.Stratum;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.CampaWork;
import in.gov.campa.monitoring.jpa.MonitoringPackage;
import in.gov.campa.monitoring.jpa.PackageSite;
import in.gov.campa.monitoring.repository.CampaWorkRepository;
import in.gov.campa.monitoring.repository.MonitoringPackageRepository;
import in.gov.campa.monitoring.repository.PackageSiteRepository;
import in.gov.campa.monitoring.security.MonitoringAccess;
import in.gov.campa.monitoring.serviceImpl.IcmeCoveragePolicy;
import in.gov.campa.monitoring.serviceImpl.MonitoringMapper;

/**
 * Stage 3: the State/UT may add monitoring sites over and above the randomly selected ones before it finalises the
 * package (i.e. before the Monitoring Entity initiates it).
 */
@Service
public class PackageSiteAdditionService {
    private static final int MAX_CANDIDATES = 500;

    private final MonitoringPackageRepository packages;
    private final PackageSiteRepository sites;
    private final CampaWorkRepository works;
    private final MonitoringAccess access;
    private final IcmeCoveragePolicy icme;
    private final PackageEventService events;
    private final AuditService audit;

    public PackageSiteAdditionService(MonitoringPackageRepository packages, PackageSiteRepository sites, CampaWorkRepository works,
            MonitoringAccess access, IcmeCoveragePolicy icme, PackageEventService events, AuditService audit) {
        this.packages = packages;
        this.sites = sites;
        this.works = works;
        this.access = access;
        this.icme = icme;
        this.events = events;
        this.audit = audit;
    }

    /** APO works of the package's State/UT and cycle that are not in the package yet. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> candidates(AppUser actor, Long packageId, String q) {
        MonitoringPackage p = load(actor, packageId);
        Set<Long> existing = existingWorkIds(p);
        String needle = q == null ? "" : q.trim().toLowerCase();
        List<Map<String, Object>> out = new ArrayList<>();
        for (CampaWork w : works.findByStateIdAndFinYear(p.getStateId(), p.getCycle())) {
            if (existing.contains(w.getWorkId())) continue;
            String activity = w.getMajorheadName() != null ? w.getMajorheadName() : w.getMainName();
            if (!needle.isEmpty() && !(String.valueOf(w.getWorkCode()) + " " + w.getDivisionName() + " " + activity).toLowerCase().contains(needle))
                continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("workId", w.getWorkId());
            m.put("workCode", w.getWorkCode());
            m.put("divisionName", w.getDivisionName());
            m.put("activityName", activity);
            m.put("logframeCode", w.getLogframeCode());
            m.put("workTypeName", w.getWorkTypeName());
            out.add(m);
            if (out.size() >= MAX_CANDIDATES) break;
        }
        return out;
    }

    @Transactional
    public int addSites(AppUser actor, Long packageId, List<Long> workIds) {
        MonitoringPackage p = load(actor, packageId);
        if (p.getStatus() != PackageStatus.ASSIGNED && p.getStatus() != PackageStatus.NOT_INITIATED)
            throw ApiException.badRequest("Sites can only be added before the Monitoring Entity initiates the package");
        if (workIds == null || workIds.isEmpty()) throw ApiException.badRequest("Select at least one work to add");
        Set<Long> existing = existingWorkIds(p);
        List<CampaWork> chosen = works.findAllById(workIds.stream().distinct().filter(id -> !existing.contains(id)).toList());
        int added = 0;
        Set<Long> divisions = sites.findByPackageIdOrderByDivisionNameAscLogframeCodeAscIdAsc(p.getId()).stream()
                .map(PackageSite::getDivId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        for (CampaWork w : chosen) {
            if (!java.util.Objects.equals(w.getStateId(), p.getStateId()) || !java.util.Objects.equals(w.getFinYear(), p.getCycle()))
                throw ApiException.badRequest("Work " + w.getWorkCode() + " does not belong to " + p.getStateName() + " " + p.getCycle());
            PackageSite site = new PackageSite();
            site.setPackageId(p.getId());
            site.setWorkId(w.getWorkId());
            site.setWorkCode(w.getWorkCode());
            site.setDivId(w.getDivId());
            site.setDivisionName(w.getDivisionName());
            site.setLogframeCode(w.getLogframeCode());
            site.setActivityName(w.getMajorheadName() != null ? w.getMajorheadName() : w.getMainName());
            site.setWorkTypeName(w.getWorkTypeName());
            site.setLatitude(w.getLatitude());
            site.setLongitude(w.getLongitude());
            site.setStratum(icme.covered(w) ? Stratum.ICME : Stratum.NON_ICME);
            sites.save(site);
            if (w.getDivId() != null) divisions.add(w.getDivId());
            added++;
        }
        if (added == 0) throw ApiException.badRequest("The selected works are already part of this package");
        p.setSiteCount(p.getSiteCount() + added);
        p.setDivisionCount(divisions.size());
        p.setUpdatedAt(Instant.now());
        String msg = added + " additional monitoring site(s) added by the State/UT at its discretion";
        events.record(p.getId(), p.getScheduleId(), "SITES_ADDED", msg, actor);
        audit.record(actor, "SITES_ADDED", "PACKAGE", p.getId(), p.getStateName(), p.getEntityName(),
                MonitoringMapper.packageLabel(p.getPackageNo()) + " " + p.getCycle() + ": " + msg);
        return added;
    }

    private MonitoringPackage load(AppUser actor, Long id) {
        MonitoringPackage p = packages.findById(id).orElseThrow(() -> ApiException.notFound("Package"));
        access.requireNationalOrState(actor, p.getStateName());
        return p;
    }

    private Set<Long> existingWorkIds(MonitoringPackage p) {
        return sites.findByPackageIdOrderByDivisionNameAscLogframeCodeAscIdAsc(p.getId()).stream().map(PackageSite::getWorkId)
                .collect(Collectors.toSet());
    }
}
