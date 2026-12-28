package in.gov.campa.monitoring.serviceImpl;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

import in.gov.campa.monitoring.constant.SiteEnums.Stratum;

/**
 * Activity-wise random site selection (BRD §4.1), deterministic for a given seed so a draw can be audited/replayed.
 * <ul>
 * <li>Per activity: n = ceil(pool x percent), at least one site.</li>
 * <li>About 45% (within the 40-50% band) from ICM&E-covered works, about 45% from non-ICM&E works,
 * balance from the remaining pool.</li>
 * <li>Division coverage: within each stratum the draw goes round-robin over divisions in random order, preferring
 * divisions not yet represented, so a small sample spreads over as many divisions as possible.</li>
 * </ul>
 */
public final class SelectionAlgorithm {
    public static final double STRATUM_SHARE = 0.45;

    private SelectionAlgorithm() {
    }

    public record Candidate(Long workId, Long divId, String activity, boolean icme) {}

    public record Pick(Candidate candidate, Stratum stratum) {}

    public static int sampleSize(int poolSize, int percent) {
        if (poolSize <= 0) return 0;
        return Math.min(poolSize, Math.max(1, (int) Math.ceil(poolSize * percent / 100.0)));
    }

    public static List<Pick> select(List<Candidate> pool, int percent, long seed) {
        Random rnd = new Random(seed);
        Map<String, List<Candidate>> byActivity = new TreeMap<>();
        for (Candidate c : pool) byActivity.computeIfAbsent(c.activity() == null ? "" : c.activity(), k -> new ArrayList<>()).add(c);

        Set<Long> usedDivisions = new HashSet<>();
        List<Pick> out = new ArrayList<>();
        for (List<Candidate> group : byActivity.values()) {
            group.sort(Comparator.comparing(Candidate::workId));
            int n = sampleSize(group.size(), percent);
            int share = (int) Math.round(n * STRATUM_SHARE);
            Set<Long> taken = new HashSet<>();
            List<Candidate> icme = group.stream().filter(Candidate::icme).toList();
            List<Candidate> non = group.stream().filter(c -> !c.icme()).toList();

            for (Candidate c : spread(icme, Math.min(share, icme.size()), rnd, usedDivisions, taken)) out.add(new Pick(c, Stratum.ICME));
            for (Candidate c : spread(non, Math.min(share, non.size()), rnd, usedDivisions, taken)) out.add(new Pick(c, Stratum.NON_ICME));
            int rest = n - taken.size();
            for (Candidate c : spread(group, rest, rnd, usedDivisions, taken)) out.add(new Pick(c, Stratum.POOL));
        }
        return out;
    }

    private static List<Candidate> spread(List<Candidate> from, int k, Random rnd, Set<Long> usedDivisions, Set<Long> taken) {
        List<Candidate> result = new ArrayList<>();
        if (k <= 0) return result;
        List<Candidate> shuffled = new ArrayList<>(from.stream().filter(c -> !taken.contains(c.workId())).toList());
        Collections.shuffle(shuffled, rnd);
        Map<Long, List<Candidate>> byDivision = new LinkedHashMap<>();
        for (Candidate c : shuffled) byDivision.computeIfAbsent(c.divId() == null ? -1L : c.divId(), d -> new ArrayList<>()).add(c);

        List<Long> order = new ArrayList<>(byDivision.keySet());
        order.sort(Comparator.comparing(usedDivisions::contains));
        while (result.size() < k) {
            boolean progressed = false;
            for (Long div : order) {
                List<Candidate> bucket = byDivision.get(div);
                if (bucket.isEmpty()) continue;
                Candidate c = bucket.remove(0);
                result.add(c);
                taken.add(c.workId());
                usedDivisions.add(div);
                progressed = true;
                if (result.size() == k) break;
            }
            if (!progressed) break;
        }
        return result;
    }
}
