package in.gov.campa.monitoring.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import in.gov.campa.monitoring.service.CampaWorkService;

/** Computes the all-India aggregates once in the background on start, so the first dashboard / works page is fast. */
@Component
public class WorkCacheWarmup {
    private static final Logger log = LoggerFactory.getLogger(WorkCacheWarmup.class);

    private final CampaWorkService service;
    private final javax.sql.DataSource dataSource;

    public WorkCacheWarmup(CampaWorkService service, javax.sql.DataSource dataSource) {
        this.service = service;
        this.dataSource = dataSource;
    }

    /**
     * ddl-auto=update only adds indexes when it creates a table, so the list-order index is added here for databases
     * created before it existed (MySQL 8).
     */
    public void ensureSortIndex() {
        try (java.sql.Connection c = dataSource.getConnection()) {
            var md = c.getMetaData();
            for (String table : new String[] { "campa_work", "CAMPA_WORK" }) {
                try (var rs = md.getIndexInfo(null, null, table, false, true)) {
                    while (rs.next())
                        if ("ix_work_sort".equalsIgnoreCase(rs.getString("INDEX_NAME"))) return;
                }
            }
            long start = System.currentTimeMillis();
            try (var st = c.createStatement()) {
                st.execute("CREATE INDEX ix_work_sort ON campa_work (division_name, majorhead_name, work_code)");
            }
            log.info("Created index ix_work_sort on campa_work in {} ms", System.currentTimeMillis() - start);
        } catch (java.sql.SQLException e) {
            log.warn("Could not create index ix_work_sort: {}", e.getMessage());
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void warmUp() {
        Thread t = new Thread(() -> {
            ensureSortIndex();
            long start = System.currentTimeMillis();
            try {
                CampaWorkService.Filter all = new CampaWorkService.Filter(null, null, null, null, null, null, null, null, null, null, null);
                service.stateFinance();
                service.areaByState();
                service.facets(all);
                service.search(all, 0, 25, false);
                log.info("APO works cache warmed in {} ms", System.currentTimeMillis() - start);
            } catch (RuntimeException e) {
                // best effort; the first request computes it instead
                log.warn("APO works cache warm-up skipped: {}", e.toString());
            }
        }, "work-cache-warmup");
        t.setDaemon(true);
        t.start();
    }
}
