package in.gov.campa.monitoring.config;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.service.ActivityTreeService;
import in.gov.campa.monitoring.service.CampaWorkService;
import in.gov.campa.monitoring.service.LocationService;
import in.gov.campa.monitoring.serviceImpl.CampaWorkServiceImpl;

/**
 * Nightly refresh of PARIVESH data: state/circle/division hierarchy, CAMPA activity tree, then APO works for every
 * state and financial year. Every step is an upsert on PARIVESH's own ids (work_id, circle/division id, activity id),
 * so re-running it never creates duplicate rows - existing rows are updated in place.
 */
@Component
public class NightlySyncJob {
    private static final Logger log = LoggerFactory.getLogger(NightlySyncJob.class);
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final CampaWorkService works;
    private final LocationService locations;
    private final ActivityTreeService activities;
    private final boolean enabled;
    private final String finYears;
    private final String states;
    private final AtomicBoolean running = new AtomicBoolean();
    private final PariveshProgressGuard guard;

    public NightlySyncJob(CampaWorkService works, LocationService locations, ActivityTreeService activities,
            PariveshProgressGuard guard,
            @Value("${app.campa.nightly-sync.enabled:false}") boolean enabled,
            @Value("${app.campa.nightly-sync.fin-years:}") String finYears,
            @Value("${app.campa.nightly-sync.states:}") String states) {
        this.guard = guard;
        this.works = works;
        this.locations = locations;
        this.activities = activities;
        this.enabled = enabled;
        this.finYears = finYears;
        this.states = states;
    }

    @Scheduled(cron = "${app.campa.nightly-sync.cron:0 30 1 * * *}", zone = "Asia/Kolkata")
    public void nightly() {
        if (enabled && guard.allowed()) run();
    }

    public record LastRun(boolean running, Instant startedAt, Instant finishedAt, int stateYearsOk, int stateYearsFailed,
            int works, String message) {}

    private volatile LastRun last = new LastRun(false, null, null, 0, 0, 0, "Not run yet since server start");

    public LastRun last() {
        return last;
    }

    /** Starts the full sync in the background (National admin "Sync all now"). */
    public LastRun runAsync() {
        return runAsync(null);
    }

    /** @param years comma separated FYs, or "ALL" for every year PARIVESH has (one call per state); null = configured. */
    public LastRun runAsync(String years) {
        return runAsync(years, true);
    }

    /** @param masters false = skip the (slow) circle/division hierarchy and activity tree refresh, works only. */
    public LastRun runAsync(String years, boolean masters) {
        guard.require();
        if (running.get()) throw ApiException.badRequest("Full PARIVESH sync is already running");
        Thread t = new Thread(() -> run(years, masters), "parivesh-full-sync");
        t.setDaemon(true);
        t.start();
        return new LastRun(true, Instant.now(), null, 0, 0, 0, "Full sync started");
    }

    public void run() {
        run(null, true);
    }

    public void run(String years, boolean masters) {
        if (!running.compareAndSet(false, true)) {
            log.info("Nightly PARIVESH sync already running - skipped");
            return;
        }
        long t0 = System.currentTimeMillis();
        Instant started = Instant.now();
        last = new LastRun(true, started, null, 0, 0, 0, "Running…");
        try {
            if (!masters) log.info("PARIVESH sync: works only (hierarchy / activity tree skipped)");
            else if (states == null || states.isBlank())
                step("hierarchy", () -> log.info("Nightly sync hierarchy: {}", locations.sync(null).message()));
            else
                for (Integer stateId : stateIds())
                    step("hierarchy " + stateId, () -> log.info("Nightly sync hierarchy {}: {}", stateId, locations.sync(stateId).message()));
            if (masters) step("activities", () -> log.info("Nightly sync activities: {}", activities.sync().message()));
            int ok = 0, failed = 0, total = 0;
            List<String> fys = years == null || years.isBlank() ? finYears() : parse(years);
            for (String fy : fys) {
                for (Integer stateId : stateIds()) {
                    try {
                        CampaWorkService.SyncStatus s = works.syncBlocking(stateId, fy);
                        total += s.processed();
                        if ("LIVE".equals(s.source())) ok++;
                        else failed++;
                        log.info("Nightly sync works {} {}: {}", s.stateName(), fy, s.message());
                    } catch (Exception e) {
                        failed++;
                        log.warn("Nightly sync works state {} {} failed: {}", stateId, fy, e.getMessage());
                    }
                    last = new LastRun(true, started, null, ok, failed, total,
                            "Running… " + (fy.isEmpty() ? "all years" : fy) + ", state " + stateId);
                }
            }
            if (failed == 0 && ok > 0 && (states == null || states.isBlank())) {
                int purged = works.purgeSample();
                if (purged > 0) log.info("Removed {} bundled sample works not present in PARIVESH", purged);
            }
            String msg = "Finished in " + (System.currentTimeMillis() - t0) / 1000 + " s: " + ok + " state-years synced, "
                    + failed + " failed, " + total + " works upserted";
            log.info("Nightly PARIVESH sync {}", msg);
            last = new LastRun(false, started, Instant.now(), ok, failed, total, msg);
        } catch (RuntimeException e) {
            last = new LastRun(false, started, Instant.now(), 0, 0, 0, "Failed: " + e.getMessage());
            throw e;
        } finally {
            running.set(false);
        }
    }

    private static void step(String name, Runnable r) {
        try {
            r.run();
        } catch (Exception e) {
            log.warn("Nightly sync {} failed: {}", name, e.getMessage());
        }
    }

    /** Configured list, else the current and previous financial year (April-March). */
    public List<String> finYears() {
        if (finYears != null && !finYears.isBlank()) return parse(finYears);
        LocalDate today = LocalDate.now(IST);
        int start = today.getMonthValue() >= 4 ? today.getYear() : today.getYear() - 1;
        return List.of(fy(start), fy(start - 1));
    }

    /** "ALL" means one call per state with a blank fin_year - PARIVESH then returns every year (2018-2019 onwards). */
    public static List<String> parse(String csv) {
        if ("ALL".equalsIgnoreCase(csv.trim())) return List.of("");
        return Arrays.stream(csv.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private List<Integer> stateIds() {
        if (states == null || states.isBlank()) return new ArrayList<>(CampaWorkServiceImpl.STATES.keySet());
        return Arrays.stream(states.split(",")).map(String::trim).filter(s -> !s.isEmpty()).map(Integer::valueOf)
                .filter(CampaWorkServiceImpl.STATES::containsKey).toList();
    }

    private static String fy(int start) {
        return start + "-" + (start + 1);
    }
}
