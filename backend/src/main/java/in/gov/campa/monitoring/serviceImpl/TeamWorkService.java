package in.gov.campa.monitoring.serviceImpl;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.constant.SiteEnums.SiteStatus;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.AuditLog;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.jpa.MonitoringPackage;
import in.gov.campa.monitoring.jpa.PackageSite;
import in.gov.campa.monitoring.jpa.PackageSiteActivity;
import in.gov.campa.monitoring.repository.InspectionRepository;
import in.gov.campa.monitoring.repository.MonitoringPackageRepository;
import in.gov.campa.monitoring.repository.PackageSiteActivityRepository;
import in.gov.campa.monitoring.repository.PackageSiteRepository;
import in.gov.campa.monitoring.repository.UserRepository;
import in.gov.campa.monitoring.service.AuditService;
import in.gov.campa.monitoring.service.NotificationService;
import in.gov.campa.monitoring.service.PackageEventService;
import in.gov.campa.monitoring.service.PortalNotifier;

/**
 * Field Enumerator blocking and work reallocation.
 * <ul>
 * <li>The Portal Facilitator blocks (disables) a Field Enumerator with a reason; the login stops working at once.</li>
 * <li>Their pending works (not yet submitted) stay on record and are listed as "awaiting reassignment".</li>
 * <li>The Team Lead (own team) or the Facilitator reassigns them to one or more active enumerators; several targets
 * share the works evenly (least loaded first).</li>
 * <li>Re-enabling puts the enumerator back in the pool: unassigned works of the packages running at that time are
 * distributed again, and the Team Lead can hand them further work.</li>
 * <li>Every block, unblock and reassignment is written to the audit trail, so the Facilitator keeps the full history.</li>
 * </ul>
 */
@Service
public class TeamWorkService {

    /** Form statuses that still belong to whoever holds the work. */
    static final Set<Inspection.Status> OPEN = EnumSet.of(Inspection.Status.ASSIGNED, Inspection.Status.DRAFT,
            Inspection.Status.RETURNED);

    private final UserRepository users;
    private final PackageSiteRepository sites;
    private final PackageSiteActivityRepository siteRows;
    private final InspectionRepository inspections;
    private final MonitoringPackageRepository packages;
    private final PackageFieldAssignment fieldAssignment;
    private final PackageEventService events;
    private final NotificationService notifications;
    private final PortalNotifier notifier;
    private final AuditService audit;

    public TeamWorkService(UserRepository users, PackageSiteRepository sites, PackageSiteActivityRepository siteRows,
            InspectionRepository inspections, MonitoringPackageRepository packages, PackageFieldAssignment fieldAssignment,
            PackageEventService events, NotificationService notifications, PortalNotifier notifier, AuditService audit) {
        this.users = users;
        this.sites = sites;
        this.siteRows = siteRows;
        this.inspections = inspections;
        this.packages = packages;
        this.fieldAssignment = fieldAssignment;
        this.events = events;
        this.notifications = notifications;
        this.notifier = notifier;
        this.audit = audit;
    }

    public record MemberView(Long id, String username, String fullName, String stateName, String divisionName, Long teamLeadId,
            String teamLeadName, String facilitatorName, String organisation, boolean active, String blockedReason,
            Instant blockedAt, String blockedByName, int pendingWorks, int pendingForms, int submittedForms, int approvedForms,
            int returnedForms) {}

    public record PendingWork(Long siteId, Long packageId, String packageLabel, String stateName, String cycle, String divisionName,
            String workCode, String activityName, String status, int pendingForms, int totalForms) {}

    public record BlockRequest(String reason) {}

    public record ReassignRequest(Long fromUserId, List<Long> siteIds, List<Long> toUserIds, String reason) {}

    public record Moved(Long toUserId, String toUserName, int works, int forms) {}

    public record ReassignResult(int works, int forms, List<Moved> to) {}

    public record HistoryEntry(Instant at, String action, String actorName, String actorRole, String details) {}

    // ------------------------------------------------------------------ queries

    /** Field Enumerators the actor manages (Facilitator: all; Team Lead: own team), with their workload. */
    @Transactional(readOnly = true)
    public List<MemberView> members(AppUser actor) {
        List<AppUser> list = scope(actor);
        Set<Long> ids = list.stream().map(AppUser::getId).collect(Collectors.toSet());
        Map<Long, int[]> counts = new HashMap<>();
        if (!ids.isEmpty())
            for (Object[] r : inspections.statusCounts(ids)) {
                int[] c = counts.computeIfAbsent((Long) r[0], k -> new int[4]);
                int n = ((Number) r[2]).intValue();
                switch ((Inspection.Status) r[1]) {
                    case ASSIGNED, DRAFT -> c[0] += n;
                    case RETURNED -> {
                        c[0] += n;
                        c[3] += n;
                    }
                    case SUBMITTED, VERIFIED -> c[1] += n;
                    case APPROVED -> c[2] += n;
                }
            }
        Map<Long, Integer> works = new HashMap<>();
        for (PackageSite s : pendingSites(ids)) works.merge(s.getAssignedToId(), 1, Integer::sum);
        return list.stream().map(u -> {
            int[] c = counts.getOrDefault(u.getId(), new int[4]);
            return new MemberView(u.getId(), u.getUsername(), u.getFullName(), u.getStateName(), u.getDivisionName(),
                    u.getTeamLead() == null ? null : u.getTeamLead().getId(),
                    u.getTeamLead() == null ? null : u.getTeamLead().getFullName(),
                    u.getFacilitator() == null ? null : u.getFacilitator().getFullName(), u.getOrganisation(), u.isActive(),
                    u.getBlockedReason(), u.getBlockedAt(), u.getBlockedByName(), works.getOrDefault(u.getId(), 0), c[0], c[1], c[2],
                    c[3]);
        }).toList();
    }

    /** Pending works (sites not yet fully submitted) currently held by an enumerator. */
    @Transactional(readOnly = true)
    public List<PendingWork> pending(AppUser actor, Long userId) {
        AppUser from = member(actor, userId);
        List<PackageSite> ps = pendingSites(Set.of(from.getId()));
        Map<Long, MonitoringPackage> pk = packagesOf(ps);
        Map<Long, List<PackageSiteActivity>> rows = rowsOf(ps);
        Map<Long, Inspection.Status> status = statusOf(rows.values().stream().flatMap(List::stream)
                .map(PackageSiteActivity::getInspectionId).filter(java.util.Objects::nonNull).toList());
        List<PendingWork> out = new ArrayList<>();
        for (PackageSite s : ps) {
            MonitoringPackage p = pk.get(s.getPackageId());
            List<PackageSiteActivity> r = rows.getOrDefault(s.getId(), List.of());
            int open = (int) r.stream().filter(x -> x.getInspectionId() != null && OPEN.contains(status.get(x.getInspectionId()))).count();
            out.add(new PendingWork(s.getId(), s.getPackageId(), p == null ? null : MonitoringMapper.packageLabel(p.getPackageNo()),
                    p == null ? null : p.getStateName(), p == null ? null : p.getCycle(), s.getDivisionName(), s.getWorkCode(),
                    s.getActivityName(), s.getStatus().name(), open, r.size()));
        }
        return out;
    }

    /** Active enumerators that can receive reassigned work: same facilitator and State/UT as the source member. */
    @Transactional(readOnly = true)
    public List<MemberView> targets(AppUser actor, Long fromUserId) {
        AppUser from = member(actor, fromUserId);
        Set<Long> ok = candidates(from).stream().map(AppUser::getId).collect(Collectors.toSet());
        return membersOf(actor, from).stream().filter(m -> ok.contains(m.id())).toList();
    }

    @Transactional(readOnly = true)
    public List<HistoryEntry> history(AppUser actor, Long userId) {
        AppUser u = member(actor, userId);
        return audit.search(null, "USER", u.getId(), null, 200).stream()
                .map((AuditLog a) -> new HistoryEntry(a.getAt(), a.getAction(), a.getActorName(), a.getActorRole(), a.getDetails()))
                .toList();
    }

    // ------------------------------------------------------------------ block / unblock

    @Transactional
    public MemberView block(AppUser actor, Long userId, BlockRequest r) {
        requireFacilitator(actor);
        AppUser u = member(actor, userId);
        if (u.getRole() != Role.GROUND_WORKER) throw ApiException.badRequest("Only Field Enumerators can be blocked here");
        if (!u.isActive()) throw ApiException.badRequest(u.getFullName() + " is already blocked");
        String reason = r == null || r.reason() == null ? "" : r.reason().trim();
        if (reason.length() < 5) throw ApiException.badRequest("Enter the reason for blocking (at least 5 characters)");
        u.setActive(false);
        u.setBlockedReason(cut(reason, 500));
        u.setBlockedAt(Instant.now());
        u.setBlockedByName(actor.getFullName());
        List<PackageSite> ps = pendingSites(Set.of(u.getId()));
        String detail = "Field Enumerator " + u.getFullName() + " (" + u.getUsername() + ") blocked: " + reason + ". " + ps.size()
                + " pending work(s) await reassignment";
        audit.record(actor, "FE_BLOCKED", "USER", u.getId(), u.getStateName(), u.getOrganisation(), detail);
        List<AppUser> to = new ArrayList<>();
        if (u.getTeamLead() != null) to.add(u.getTeamLead());
        if (u.getFacilitator() != null && !u.getFacilitator().getId().equals(actor.getId())) to.add(u.getFacilitator());
        if (!to.isEmpty())
            notifications.notifyUsers(to, "Field Enumerator blocked", detail + (ps.isEmpty() ? "" : " - reassign them in Team Work."),
                    "/team-work");
        return view(u);
    }

    @Transactional
    public Map<String, Object> unblock(AppUser actor, Long userId) {
        requireFacilitator(actor);
        AppUser u = member(actor, userId);
        if (u.isActive()) throw ApiException.badRequest(u.getFullName() + " is not blocked");
        u.setActive(true);
        u.setBlockedReason(null);
        u.setBlockedAt(null);
        u.setBlockedByName(null);
        // Back in the pool: works of the packages running now that nobody holds are distributed again.
        int works = 0, forms = 0;
        if (u.getFacilitator() != null)
            for (MonitoringPackage p : packages.findByEntityUserIdOrderByCycleDescStateNameAscPackageNoAsc(u.getFacilitator().getId())) {
                if (!p.getStatus().fieldWorkOpen() || !PackageFieldAssignment.norm(p.getStateName()).equals(PackageFieldAssignment.norm(u.getStateName())))
                    continue;
                PackageFieldAssignment.Result res = fieldAssignment.distribute(p, actor);
                if (res.sites() > 0) {
                    works += res.sites();
                    forms += res.forms();
                    events.record(p.getId(), null, "WORKS_DISTRIBUTED", res.sites() + " works / " + res.forms()
                            + " activity forms distributed after " + u.getFullName() + " was re-enabled", actor);
                }
            }
        String detail = "Field Enumerator " + u.getFullName() + " (" + u.getUsername() + ") re-enabled"
                + (works > 0 ? "; " + works + " unassigned work(s) of running packages distributed" : "");
        audit.record(actor, "FE_UNBLOCKED", "USER", u.getId(), u.getStateName(), u.getOrganisation(), detail);
        notifications.notifyUser(u, "Account re-enabled", "Your access has been restored. New work of the running package will be"
                + " assigned to you by your Team Lead.", "/dashboard");
        if (u.getTeamLead() != null)
            notifications.notifyUser(u.getTeamLead(), "Field Enumerator re-enabled", detail + " - you can assign work to them.",
                    "/team-work");
        return Map.of("member", view(u), "works", works, "forms", forms);
    }

    // ------------------------------------------------------------------ reassignment

    @Transactional
    public ReassignResult reassign(AppUser actor, ReassignRequest r) {
        if (r == null || r.fromUserId() == null) throw ApiException.badRequest("Select the enumerator whose work is reassigned");
        AppUser from = member(actor, r.fromUserId());
        if (r.toUserIds() == null || r.toUserIds().isEmpty()) throw ApiException.badRequest("Select at least one enumerator to receive the work");
        Map<Long, AppUser> pool = candidates(from).stream().collect(Collectors.toMap(AppUser::getId, Function.identity()));
        List<AppUser> targets = new ArrayList<>();
        for (Long id : new LinkedHashSet<>(r.toUserIds())) {
            AppUser t = pool.get(id);
            if (t == null) throw ApiException.badRequest("Enumerator " + id + " cannot receive this work (must be an active Field "
                    + "Enumerator of the same Monitoring Entity and State/UT)");
            targets.add(t);
        }
        List<PackageSite> held = pendingSites(Set.of(from.getId()));
        Set<Long> wanted = r.siteIds() == null || r.siteIds().isEmpty() ? null : new java.util.HashSet<>(r.siteIds());
        List<PackageSite> move = held.stream().filter(s -> wanted == null || wanted.contains(s.getId())).toList();
        if (move.isEmpty()) throw ApiException.badRequest("No pending work selected");
        if (wanted != null && move.size() != wanted.size())
            throw ApiException.badRequest("Some selected works are no longer pending with " + from.getFullName());

        Map<Long, List<PackageSiteActivity>> rows = rowsOf(move);
        // Current open load of each target, so the works are shared as evenly as possible.
        Map<Long, int[]> load = new LinkedHashMap<>();
        targets.forEach(t -> load.put(t.getId(), new int[2]));
        for (Object[] o : inspections.openLoad(load.keySet(), OPEN)) load.get((Long) o[0])[0] += ((Number) o[1]).intValue();
        List<PackageSite> order = move.stream()
                .sorted(Comparator.comparingInt((PackageSite s) -> -rows.getOrDefault(s.getId(), List.of()).size())
                        .thenComparing(PackageSite::getId))
                .toList();
        Map<Long, int[]> given = new LinkedHashMap<>();
        Map<Long, List<String>> codes = new LinkedHashMap<>();
        Map<Long, MonitoringPackage> pk = packagesOf(move);
        Instant now = Instant.now();
        int forms = 0;
        for (PackageSite s : order) {
            AppUser to = targets.stream().min(Comparator.comparingInt((AppUser t) -> load.get(t.getId())[0])
                    .thenComparingInt(t -> load.get(t.getId())[1]).thenComparing(AppUser::getId)).orElseThrow();
            List<Long> ids = new ArrayList<>();
            rows.getOrDefault(s.getId(), List.of()).forEach(x -> {
                if (x.getInspectionId() != null) ids.add(x.getInspectionId());
            });
            if (s.getInspectionId() != null) ids.add(s.getInspectionId());
            int n = 0;
            for (Inspection i : inspections.findAllById(ids)) {
                if (!OPEN.contains(i.getStatus()) || i.getInspector() == null || !i.getInspector().getId().equals(from.getId())) continue;
                i.setInspector(to);
                i.setTeamLead(to.getTeamLead());
                if (to.getFacilitator() != null) i.setFacilitator(to.getFacilitator());
                i.setUpdatedAt(now);
                n++;
            }
            s.setAssignedToId(to.getId());
            s.setAssignedToName(to.getFullName());
            s.setUpdatedAt(now);
            load.get(to.getId())[0] += n;
            load.get(to.getId())[1]++;
            int[] g = given.computeIfAbsent(to.getId(), k -> new int[2]);
            g[0]++;
            g[1] += n;
            codes.computeIfAbsent(to.getId(), k -> new ArrayList<>()).add(s.getWorkCode() != null ? s.getWorkCode() : "Site " + s.getId());
            forms += n;
            events.record(s.getPackageId(), null, "WORK_REASSIGNED", (s.getWorkCode() != null ? s.getWorkCode() : "Site " + s.getId())
                    + " moved from " + from.getFullName() + " to " + to.getFullName() + " (" + n + " form(s))", actor);
        }
        sites.saveAll(order);

        Map<Long, AppUser> byId = targets.stream().collect(Collectors.toMap(AppUser::getId, Function.identity()));
        String why = r.reason() == null || r.reason().isBlank() ? "" : " Reason: " + r.reason().trim() + ".";
        List<Moved> out = new ArrayList<>();
        given.forEach((id, g) -> {
            AppUser to = byId.get(id);
            out.add(new Moved(id, to.getFullName(), g[0], g[1]));
            String list = String.join(", ", codes.get(id));
            audit.record(actor, "WORK_REASSIGNED", "USER", from.getId(), from.getStateName(), from.getOrganisation(),
                    g[0] + " work(s) / " + g[1] + " form(s) moved from " + from.getFullName() + " to " + to.getFullName() + ": "
                            + cut(list, 600) + "." + why);
            audit.record(actor, "WORK_RECEIVED", "USER", to.getId(), to.getStateName(), to.getOrganisation(),
                    g[0] + " work(s) / " + g[1] + " form(s) received from " + from.getFullName() + ": " + cut(list, 600) + "." + why);
            notifier.workAssigned(to, g[0] + " work(s) / " + g[1] + " activity form(s) reassigned to you from " + from.getFullName()
                    + pkgText(pk.values()), "/inspections");
            if (to.getTeamLead() != null && (actor.getId() == null || !to.getTeamLead().getId().equals(actor.getId())))
                notifications.notifyUser(to.getTeamLead(), "Work reassigned to your team",
                        g[0] + " work(s) of " + from.getFullName() + " reassigned to " + to.getFullName(), "/team-work");
        });
        if (from.isActive())
            notifications.notifyUser(from, "Work reassigned", order.size() + " pending work(s) were reassigned by " + actor.getFullName(),
                    "/inspections");
        return new ReassignResult(order.size(), forms, out);
    }

    // ------------------------------------------------------------------ helpers

    private List<AppUser> scope(AppUser actor) {
        List<AppUser> all = switch (actor.getRole()) {
            case FACILITATOR -> users.findByFacilitatorIdOrderByRoleAscFullNameAsc(actor.getId());
            case TEAM_LEAD -> users.findByTeamLeadIdOrderByFullNameAsc(actor.getId());
            case NATIONAL_ADMIN -> users.findByRoleOrderByFullNameAsc(Role.GROUND_WORKER);
            default -> throw ApiException.forbidden("Only the Portal Facilitator and Team Leads manage field work");
        };
        return all.stream().filter(u -> u.getRole() == Role.GROUND_WORKER).toList();
    }

    private List<MemberView> membersOf(AppUser actor, AppUser from) {
        // Team Leads may hand work to anyone of the entity, not just their own team.
        AppUser f = from.getFacilitator();
        if (actor.getRole() == Role.TEAM_LEAD && f != null) return members(f);
        return members(actor);
    }

    private AppUser member(AppUser actor, Long id) {
        if (id == null) throw ApiException.badRequest("Field Enumerator is required");
        AppUser u = users.findById(id).orElseThrow(() -> ApiException.notFound("User"));
        if (u.getRole() != Role.GROUND_WORKER) throw ApiException.badRequest(u.getFullName() + " is not a Field Enumerator");
        boolean ok = switch (actor.getRole()) {
            case NATIONAL_ADMIN -> true;
            case FACILITATOR -> u.getFacilitator() != null && u.getFacilitator().getId().equals(actor.getId());
            case TEAM_LEAD -> u.getTeamLead() != null && u.getTeamLead().getId().equals(actor.getId());
            default -> false;
        };
        if (!ok) throw ApiException.forbidden("You do not manage " + u.getFullName());
        return u;
    }

    private static void requireFacilitator(AppUser actor) {
        if (actor.getRole() != Role.FACILITATOR && actor.getRole() != Role.NATIONAL_ADMIN)
            throw ApiException.forbidden("Only the Portal Facilitator can block or re-enable Field Enumerators");
    }

    /** Active enumerators of the same facilitator and State/UT, excluding the source. */
    private List<AppUser> candidates(AppUser from) {
        if (from.getFacilitator() == null) return List.of();
        String st = PackageFieldAssignment.norm(from.getStateName());
        return users.findByFacilitatorIdOrderByRoleAscFullNameAsc(from.getFacilitator().getId()).stream()
                .filter(u -> u.getRole() == Role.GROUND_WORKER && u.isActive() && !u.getId().equals(from.getId()))
                .filter(u -> st.isEmpty() || PackageFieldAssignment.norm(u.getStateName()).equals(st)).toList();
    }

    /** Sites held by these users in packages whose field work is still open, not yet completed or declared unvisitable. */
    private List<PackageSite> pendingSites(Collection<Long> userIds) {
        if (userIds.isEmpty()) return List.of();
        List<PackageSite> ps = sites.findByAssignedToIdIn(userIds).stream()
                .filter(s -> s.getStatus() != SiteStatus.COMPLETED && s.getStatus() != SiteStatus.UNABLE_TO_VISIT).toList();
        Map<Long, MonitoringPackage> pk = packagesOf(ps);
        List<PackageSite> live = ps.stream().filter(s -> {
            MonitoringPackage p = pk.get(s.getPackageId());
            return p != null && p.getStatus().fieldWorkOpen();
        }).toList();
        // A work is pending while at least one of its forms is still open (or it has no form yet).
        Map<Long, List<PackageSiteActivity>> rows = rowsOf(live);
        List<Long> ids = new ArrayList<>();
        live.forEach(s -> {
            if (s.getInspectionId() != null) ids.add(s.getInspectionId());
            rows.getOrDefault(s.getId(), List.of()).forEach(r -> {
                if (r.getInspectionId() != null) ids.add(r.getInspectionId());
            });
        });
        Map<Long, Inspection.Status> st = statusOf(ids);
        return live.stream().filter(s -> {
            List<Long> forms = new ArrayList<>();
            if (s.getInspectionId() != null) forms.add(s.getInspectionId());
            rows.getOrDefault(s.getId(), List.of()).forEach(r -> {
                if (r.getInspectionId() != null) forms.add(r.getInspectionId());
            });
            return forms.isEmpty() || forms.stream().anyMatch(id -> OPEN.contains(st.get(id)));
        }).sorted(Comparator.comparing(PackageSite::getPackageId).thenComparing(s -> s.getDivisionName() == null ? "" : s.getDivisionName())
                .thenComparing(PackageSite::getId)).toList();
    }

    private Map<Long, MonitoringPackage> packagesOf(Collection<PackageSite> ps) {
        Set<Long> ids = ps.stream().map(PackageSite::getPackageId).collect(Collectors.toSet());
        return ids.isEmpty() ? Map.of()
                : packages.findAllById(ids).stream().collect(Collectors.toMap(MonitoringPackage::getId, Function.identity()));
    }

    private Map<Long, List<PackageSiteActivity>> rowsOf(Collection<PackageSite> ps) {
        if (ps.isEmpty()) return Map.of();
        return siteRows.findBySiteIdInOrderBySiteIdAscSeqAsc(ps.stream().map(PackageSite::getId).toList()).stream()
                .collect(Collectors.groupingBy(PackageSiteActivity::getSiteId));
    }

    private Map<Long, Inspection.Status> statusOf(Collection<Long> ids) {
        Map<Long, Inspection.Status> out = new HashMap<>();
        if (ids.isEmpty()) return out;
        for (Object[] r : inspections.approvalInfo(ids)) out.put((Long) r[0], (Inspection.Status) r[1]);
        return out;
    }

    private MemberView view(AppUser u) {
        List<MemberView> all = u.getFacilitator() != null ? members(u.getFacilitator()) : List.of();
        return all.stream().filter(m -> m.id().equals(u.getId())).findFirst()
                .orElse(new MemberView(u.getId(), u.getUsername(), u.getFullName(), u.getStateName(), u.getDivisionName(), null, null, null,
                        u.getOrganisation(), u.isActive(), u.getBlockedReason(), u.getBlockedAt(), u.getBlockedByName(), 0, 0, 0, 0, 0));
    }

    private static String pkgText(Collection<MonitoringPackage> ps) {
        if (ps.isEmpty()) return "";
        return " (" + ps.stream().map(p -> MonitoringMapper.packageLabel(p.getPackageNo()) + " " + p.getStateName()).distinct()
                .collect(Collectors.joining(", ")) + ")";
    }

    private static String cut(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n);
    }
}
