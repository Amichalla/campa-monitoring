package in.gov.campa.monitoring.serviceImpl.apo.engine;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;

import in.gov.campa.monitoring.constant.ApoEnums.WorkCategory;

/**
 * Immutable in-memory rule set of one rule version, built once per synchronisation run.
 * <ul>
 * <li>Inclusions: hash map keyed by the complete four-field combination, O(1) per record.</li>
 * <li>Exclusions: hash map of wildcard patterns. Only the wildcard masks actually configured are probed (at most 16,
 * normally 1-2), so the exclusion check is O(distinct masks) per record and always runs before inclusion.</li>
 * </ul>
 * Memory is O(active combinations + exclusions), independent of the number of PARIVESH records.
 */
public final class RuleSnapshot {

    public record Inclusion(long combinationId, ClassificationKey key, WorkCategory category) {}

    public record Exclusion(long exclusionId, ClassificationKey pattern) {}

    public record MatchedRule(long combinationId, WorkCategory category) {}

    public enum Outcome { EXCLUDED, MATCHED, NOT_MATCHED }

    public record Decision(Outcome outcome, MatchedRule rule, Long exclusionId) {
        static final Decision NOT_MATCHED = new Decision(Outcome.NOT_MATCHED, null, null);
    }

    private final long ruleVersionId;
    private final Map<ClassificationKey, MatchedRule> inclusions;
    private final Map<ClassificationKey, Long> exclusions;
    private final int[] exclusionMasks;

    private RuleSnapshot(long ruleVersionId, Map<ClassificationKey, MatchedRule> inclusions,
            Map<ClassificationKey, Long> exclusions, int[] exclusionMasks) {
        this.ruleVersionId = ruleVersionId;
        this.inclusions = inclusions;
        this.exclusions = exclusions;
        this.exclusionMasks = exclusionMasks;
    }

    public static RuleSnapshot of(long ruleVersionId, Collection<Inclusion> inclusions, Collection<Exclusion> exclusions) {
        Map<ClassificationKey, MatchedRule> in = new HashMap<>(Math.max(16, inclusions.size() * 2));
        for (Inclusion i : inclusions) {
            if (!i.key().isComplete()) throw new IllegalArgumentException("Inclusion rules need all four levels: " + i.key());
            // at most one combination is valid per key and version; keep the oldest deterministically if not
            in.merge(i.key(), new MatchedRule(i.combinationId(), i.category()),
                    (a, b) -> a.combinationId() <= b.combinationId() ? a : b);
        }
        Map<ClassificationKey, Long> ex = new HashMap<>();
        TreeSet<Integer> masks = new TreeSet<>();
        for (Exclusion e : exclusions) {
            if (e.pattern().mask() == 0) throw new IllegalArgumentException("An exclusion must specify at least one level");
            ex.merge(e.pattern(), e.exclusionId(), Math::min);
            masks.add(e.pattern().mask());
        }
        return new RuleSnapshot(ruleVersionId, Map.copyOf(in), Map.copyOf(ex),
                masks.stream().mapToInt(Integer::intValue).toArray());
    }

    /**
     * Exclusion first, then inclusion. A record whose activity type is unknown (null) can still be excluded by a
     * pattern that wildcards the activity type, but can never be included.
     */
    public Decision classify(ClassificationKey key) {
        Long excludedBy = exclusionFor(key);
        if (excludedBy != null) return new Decision(Outcome.EXCLUDED, null, excludedBy);
        if (!key.isComplete()) return Decision.NOT_MATCHED;
        MatchedRule rule = inclusions.get(key);
        return rule == null ? Decision.NOT_MATCHED : new Decision(Outcome.MATCHED, rule, null);
    }

    /** Id of the exclusion covering the key, or null. Only masks whose specified levels are known in the key apply. */
    public Long exclusionFor(ClassificationKey key) {
        int known = key.mask();
        for (int mask : exclusionMasks) {
            if ((mask & known) != mask) continue;
            Long id = exclusions.get(key.project(mask));
            if (id != null) return id;
        }
        return null;
    }

    public MatchedRule inclusion(ClassificationKey key) {
        return inclusions.get(key);
    }

    public long ruleVersionId() {
        return ruleVersionId;
    }

    public int inclusionCount() {
        return inclusions.size();
    }

    public int exclusionCount() {
        return exclusions.size();
    }
}
