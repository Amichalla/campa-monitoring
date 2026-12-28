package in.gov.campa.monitoring.security;

import java.util.List;

import org.springframework.stereotype.Component;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.MonitoringPackage;
import in.gov.campa.monitoring.repository.MonitoringPackageRepository;

/**
 * Role scoping for the monitoring workflow (BRD §6 access matrix).
 * <ul>
 * <li>National (NATIONAL_ADMIN / CEO): all packages; after initiation the works and activity forms read-only - never site
 * coordinates; open only TL-approved forms.</li>
 * <li>State/UT (STATE_REVIEWER): packages of own State; locations after initiation; reviews formal reports.</li>
 * <li>TPM&E entity (FACILITATOR): own packages; initiates, submits online, uploads reports.</li>
 * <li>Ground users (TEAM_LEAD / GROUND_WORKER): their facilitator's packages, field data capture only.</li>
 * </ul>
 */
@Component
public class MonitoringAccess {
    private final MonitoringPackageRepository packages;

    public MonitoringAccess(MonitoringPackageRepository packages) {
        this.packages = packages;
    }

    public List<MonitoringPackage> visiblePackages(AppUser u) {
        if (u.getRole().isNational()) return packages.findAllByOrderByCycleDescStateNameAscPackageNoAsc();
        if (u.getRole() == Role.STATE_REVIEWER) {
            return u.getStateName() == null ? List.of()
                    : packages.findByStateNameIgnoreCaseOrderByCycleDescPackageNoAsc(u.getStateName());
        }
        Long owner = entityOwnerId(u);
        return owner == null ? List.of() : packages.findByEntityUserIdOrderByCycleDescStateNameAscPackageNoAsc(owner);
    }

    public boolean canView(AppUser u, MonitoringPackage p) {
        if (u.getRole().isNational()) return true;
        if (u.getRole() == Role.STATE_REVIEWER) return sameState(u, p);
        Long owner = entityOwnerId(u);
        return owner != null && owner.equals(p.getEntityUserId());
    }

    public void requireView(AppUser u, MonitoringPackage p) {
        if (!canView(u, p)) throw ApiException.forbidden("This package is not assigned to you");
    }

    /**
     * Site-level data after initiation: TPM&E entity and State in full; National / CEO see the works and their activity
     * forms read-only, without site coordinates (see {@link #canSeeLocations}).
     */
    public boolean canSeeSites(AppUser u, MonitoringPackage p) {
        return canView(u, p) && p.getStatus().locationsRevealed();
    }

    /** Site GPS coordinates stay hidden from National / CEO (aggregates and approved forms only). */
    public boolean canSeeLocations(AppUser u, MonitoringPackage p) {
        return !u.getRole().isNational() && canSeeSites(u, p);
    }

    public void requireEntityHolder(AppUser u, MonitoringPackage p) {
        if (u.getRole() != Role.FACILITATOR || !u.getId().equals(p.getEntityUserId()))
            throw ApiException.forbidden("Only the TPM&E entity account holder can do this");
    }

    public void requireFieldUser(AppUser u, MonitoringPackage p) {
        if (!u.getRole().isTpme() || !canView(u, p))
            throw ApiException.forbidden("Only TPM&E users of the assigned entity can capture field data");
    }

    public void requireStateReviewer(AppUser u, MonitoringPackage p) {
        if (u.getRole() != Role.STATE_REVIEWER || !sameState(u, p))
            throw ApiException.forbidden("Only the State/UT Authority of " + p.getStateName() + " can review this");
    }

    public void requireNational(AppUser u) {
        if (!u.getRole().isNational()) throw ApiException.forbidden("Only the National Authority can do this");
    }

    /** National Authority, or the State/UT Authority (randomisation and package allocation for its own State/UT). */
    public void requireNationalOrState(AppUser u) {
        if (!u.getRole().isNational() && u.getRole() != Role.STATE_REVIEWER)
            throw ApiException.forbidden("Only the National or State/UT Authority can do this");
    }

    /** National Authority, or the State/UT Authority of the given state. */
    public void requireNationalOrState(AppUser u, String stateName) {
        requireNationalOrState(u);
        if (u.getRole() == Role.STATE_REVIEWER && (u.getStateName() == null || !u.getStateName().equalsIgnoreCase(stateName)))
            throw ApiException.forbidden("This belongs to another State/UT");
    }

    public void requireWritable(MonitoringPackage p) {
        if (p.getStatus().readOnly()) throw ApiException.badRequest("Package is closed - records are read-only");
    }

    /** FACILITATOR = self; TEAM_LEAD / GROUND_WORKER = the facilitator that owns them. */
    public Long entityOwnerId(AppUser u) {
        if (u.getRole() == Role.FACILITATOR) return u.getId();
        if (u.getRole().isTpme() && u.getFacilitator() != null) return u.getFacilitator().getId();
        return null;
    }

    private static boolean sameState(AppUser u, MonitoringPackage p) {
        return u.getStateName() != null && p.getStateName() != null && u.getStateName().trim().equalsIgnoreCase(p.getStateName().trim());
    }
}
