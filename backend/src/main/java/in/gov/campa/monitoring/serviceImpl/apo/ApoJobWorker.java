package in.gov.campa.monitoring.serviceImpl.apo;

import java.net.InetAddress;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

import in.gov.campa.monitoring.config.ApoProperties;
import in.gov.campa.monitoring.service.apo.PackageGenerationService;
import in.gov.campa.monitoring.service.apo.ProgressSyncService;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Lightweight database-backed job worker (no broker). Each poll lists due jobs (state synchronisations first, then
 * package generations) and submits at most {@code app.apo.worker.threads} of them to a bounded pool. A job is owned
 * through a leased row (atomic conditional UPDATE), so several nodes may poll safely; a crashed worker's lease expires
 * and the job is reclaimed (restart recovery). Different states run in parallel; one state never syncs twice at once.
 */
@Slf4j
@Component
public class ApoJobWorker {
    private final ApoProperties props;
    private final ProgressSyncService sync;
    private final PackageGenerationService generation;
    private final ExecutorService pool;
    private final Semaphore slots;
    private final String workerId;
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();

    public ApoJobWorker(ApoProperties props, ProgressSyncService sync, PackageGenerationService generation) {
        this.props = props;
        this.sync = sync;
        this.generation = generation;
        int threads = Math.max(1, props.worker().threads());
        this.slots = new Semaphore(threads);
        AtomicInteger n = new AtomicInteger();
        this.pool = Executors.newFixedThreadPool(threads, r -> {
            Thread t = new Thread(r, "apo-worker-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            host = "node";
        }
        this.workerId = host + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    public String workerId() {
        return workerId;
    }

    @Scheduled(initialDelayString = "${app.apo.worker.initial-delay-millis:15000}", fixedDelayString = "${app.apo.worker.poll-millis:2000}")
    public void poll() {
        if (!props.worker().enabled()) return;
        try {
            int free = slots.availablePermits();
            if (free == 0) return;
            for (Integer stateId : sync.claimable(free)) submit("sync:" + stateId, () -> sync.process(stateId, workerId));
            free = slots.availablePermits();
            if (free == 0) return;
            List<Long> jobs = generation.claimable(free);
            for (Long jobId : jobs) submit("job:" + jobId, () -> generation.process(jobId, workerId));
        } catch (RuntimeException ex) {
            log.warn("APO worker poll failed: {}", ex.toString());
        }
    }

    private void submit(String key, Runnable task) {
        if (!inFlight.add(key)) return;
        if (!slots.tryAcquire()) {
            inFlight.remove(key);
            return;
        }
        try {
            pool.execute(() -> {
                try {
                    task.run();
                } catch (RuntimeException ex) {
                    log.warn("APO worker task {} failed: {}", key, ex.toString());
                } finally {
                    inFlight.remove(key);
                    slots.release();
                }
            });
        } catch (RuntimeException rejected) {
            inFlight.remove(key);
            slots.release();
        }
    }

    @PreDestroy
    void shutdown() {
        pool.shutdownNow();
    }
}
