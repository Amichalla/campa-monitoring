package in.gov.campa.monitoring.serviceImpl.apo.engine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Filter-first ingestion pipeline of one synchronisation run:
 *
 * <pre>
 * source record -> identity / FY / state checks -> "Not covered in APO" marker -> configured exclusions
 *               -> inclusion rule lookup -> bounded batch -> bulk upsert -> batch released
 * </pre>
 *
 * Non-matching records are counted and dropped immediately. The batch is a LinkedHashMap keyed by the external id, so
 * a record repeated by PARIVESH inside one batch is written once (last occurrence wins). Memory is
 * O(batchSize + discovery cap) regardless of the number of source records.
 */
public final class FilterPipeline {

    /** Writes one batch of matching records (bulk upsert) and reports what happened. */
    @FunctionalInterface
    public interface BatchWriter {
        BatchResult write(List<ProgressRecord> batch);
    }

    public record BatchResult(int inserted, int updated, int unchanged) {}

    /** Classification of a non-matching source record (metadata only, never a progress row): keeps the masters complete. */
    public record ObservedClassification(Integer activityId, String activityName, Integer subActivityId, String subActivityName,
            Integer workTypeId, String workTypeName, String activityTypeName) {}

    /** Funnel counters of the run. */
    public static final class Counts {
        public long read, skippedMissingId, skippedInvalid, excludedByMarker, excludedByRule, notMatched, matched, inserted,
                updated, unchanged, batches, duplicatesInBatch;
    }

    private static final int MAX_DISCOVERIES = 5000;

    private final int stateId;
    private final RuleSnapshot rules;
    private final Function<String, Long> activityTypeIdByNormalizedName;
    private final BatchWriter writer;
    private final int batchSize;
    private final Runnable afterBatch;
    private final Counts counts = new Counts();
    private final Set<ObservedClassification> unknown = new LinkedHashSet<>();
    private Map<Long, ProgressRecord> batch;

    public FilterPipeline(int stateId, RuleSnapshot rules, Function<String, Long> activityTypeIdByNormalizedName,
            BatchWriter writer, int batchSize, Runnable afterBatch) {
        if (batchSize < 1) throw new IllegalArgumentException("batchSize must be positive");
        this.stateId = stateId;
        this.rules = Objects.requireNonNull(rules);
        this.activityTypeIdByNormalizedName = activityTypeIdByNormalizedName;
        this.writer = writer;
        this.batchSize = batchSize;
        this.afterBatch = afterBatch == null ? () -> {} : afterBatch;
        this.batch = new LinkedHashMap<>(Math.min(batchSize, 1024) * 2);
    }

    public void accept(SourceRecord s) {
        counts.read++;
        if (s.externalId() == null || s.externalId() <= 0 || s.workId() == null) {
            counts.skippedMissingId++;
            return;
        }
        if (s.stateId() != null && s.stateId() != stateId) {
            counts.skippedInvalid++;
            return;
        }
        if (s.notCoveredMarker()) {
            counts.excludedByMarker++;
            return;
        }
        String normalizedName = ClassificationNormalizer.normalize(s.activityTypeName());
        Long activityTypeId = normalizedName.isEmpty() ? null : activityTypeIdByNormalizedName.apply(normalizedName);
        ClassificationKey key = new ClassificationKey(s.activityId(), s.subActivityId(), s.workTypeId(), activityTypeId);
        RuleSnapshot.Decision d = rules.classify(key);
        if (d.outcome() == RuleSnapshot.Outcome.EXCLUDED) {
            counts.excludedByRule++;
            return;
        }
        if (d.outcome() != RuleSnapshot.Outcome.MATCHED) {
            counts.notMatched++;
            // distinct classification tuples only (a few hundred in practice), capped: feeds the rule-builder masters
            if (!normalizedName.isEmpty() && unknown.size() < MAX_DISCOVERIES) {
                unknown.add(new ObservedClassification(s.activityId(), s.activityName(), s.subActivityId(), s.subActivityName(),
                        s.workTypeId(), s.workTypeName(), ClassificationNormalizer.clean(s.activityTypeName())));
            }
            return;
        }
        FinancialYear fy = FinancialYear.tryParse(s.financialYear());
        if (fy == null) {
            counts.skippedInvalid++;
            return;
        }
        counts.matched++;
        if (batch.put(s.externalId(), ProgressRecord.of(s, stateId, key, fy, d.rule())) != null) counts.duplicatesInBatch++;
        if (batch.size() >= batchSize) flush();
    }

    /** Flushes the remaining partial batch. */
    public Counts finish() {
        flush();
        return counts;
    }

    private void flush() {
        if (batch.isEmpty()) return;
        BatchResult r = writer.write(new ArrayList<>(batch.values()));
        counts.inserted += r.inserted();
        counts.updated += r.updated();
        counts.unchanged += r.unchanged();
        counts.batches++;
        batch = new LinkedHashMap<>(Math.min(batchSize, 1024) * 2);
        afterBatch.run();
    }

    public Counts counts() {
        return counts;
    }

    public Set<ObservedClassification> observedClassifications() {
        return unknown;
    }
}
