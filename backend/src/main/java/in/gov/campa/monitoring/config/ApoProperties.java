package in.gov.campa.monitoring.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the APO rule-based filtering, synchronisation and package-generation engine ({@code app.apo.*}).
 *
 * @param sync     PARIVESH progress synchronisation
 * @param worker   database-backed background job worker
 * @param exclusion explicit "Not covered in APO" source markers
 * @param bootstrap initial reference rules / exclusions / policies
 * @param sampling  share of each activity type kept in a generated package
 */
@ConfigurationProperties(prefix = "app.apo")
public record ApoProperties(
        @DefaultValue Sync sync,
        @DefaultValue Worker worker,
        @DefaultValue Exclusion exclusion,
        @DefaultValue Bootstrap bootstrap,
        @DefaultValue Sampling sampling) {

    /**
     * @param percent share (1-100) of the eligible records of every activity type kept in each generated package; the draw
     *                is deterministic per package and spreads over divisions
     */
    public record Sampling(@DefaultValue("50") int percent) {}

    /**
     * @param batchSize           matching records flushed to the database per bulk upsert
     * @param freshnessHours      local data younger than this is reused by package generation without calling PARIVESH
     * @param autoResyncOnRuleChange enqueue state re-synchronisation when a rule version adds coverage
     * @param allowStaleOnSyncFailure generate from existing local data when the required re-sync failed permanently
     * @param connectTimeoutSeconds PARIVESH connect timeout
     * @param readTimeoutMinutes  PARIVESH read timeout (large states stream for minutes)
     */
    public record Sync(@DefaultValue("500") int batchSize, @DefaultValue("24") int freshnessHours,
            @DefaultValue("true") boolean autoResyncOnRuleChange, @DefaultValue("true") boolean allowStaleOnSyncFailure,
            @DefaultValue("20") int connectTimeoutSeconds, @DefaultValue("5") int readTimeoutMinutes) {}

    /**
     * @param enabled        run the poller in this node (disable on nodes that must not process jobs)
     * @param threads        maximum jobs processed concurrently by this node (independent states run in parallel)
     * @param pollMillis     delay between polls for claimable jobs
     * @param leaseSeconds   a RUNNING job whose lease expired (node crash) is reclaimed by another poll
     * @param maxAttempts    attempts before a job is marked FAILED
     * @param retryBaseSeconds exponential back-off base between attempts
     * @param generationChunk progress-activity id range processed per INSERT..SELECT statement
     */
    public record Worker(@DefaultValue("true") boolean enabled, @DefaultValue("2") int threads,
            @DefaultValue("2000") long pollMillis, @DefaultValue("300") int leaseSeconds, @DefaultValue("3") int maxAttempts,
            @DefaultValue("30") int retryBaseSeconds, @DefaultValue("50000") int generationChunk) {}

    /**
     * @param markers source texts that explicitly identify a record as out of APO scope (case-insensitive contains)
     * @param fields  PARIVESH work / activity-line fields scanned for the markers
     */
    public record Exclusion(@DefaultValue("not covered in apo") List<String> markers,
            @DefaultValue({ "activity_source", "state_declaration", "description", "app_revert_status", "app_revert_description",
                    "activity_name", "work_type_name", "majorhead_name" }) List<String> fields) {}

    /**
     * @param enabled       seed classification masters, reference rules, protected exclusions and year policies when empty
     * @param referenceFile approved reference classification (screenshot rows mapped to the PARIVESH hierarchy)
     * @param treeFile      PARIVESH CAMPA activity tree snapshot used for the classification masters
     * @param discoveryFile PARIVESH progress response sample scanned only for classification values (never stored)
     */
    public record Bootstrap(@DefaultValue("true") boolean enabled,
            @DefaultValue("seed/apo-reference-classifications.json") String referenceFile,
            @DefaultValue("seed/campa-activity-tree.json") String treeFile,
            @DefaultValue("seed/campa-works-sample.json") String discoveryFile) {}
}
