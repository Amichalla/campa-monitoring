package in.gov.campa.monitoring.serviceImpl;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

import in.gov.campa.monitoring.constant.SiteEnums.Stratum;
import in.gov.campa.monitoring.serviceImpl.SelectionAlgorithm.Candidate;
import in.gov.campa.monitoring.serviceImpl.SelectionAlgorithm.Pick;

class SelectionAlgorithmTest {

    private static List<Candidate> pool(String activity, int n, int divisions, int icmeEvery) {
        List<Candidate> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            long id = activity.hashCode() * 1000L + i;
            out.add(new Candidate(id, (long) (i % divisions), activity, i % icmeEvery == 0));
        }
        return out;
    }

    @Test
    void sampleSizeIsCeilingWithMinimumOne() {
        assertThat(SelectionAlgorithm.sampleSize(0, 10)).isZero();
        assertThat(SelectionAlgorithm.sampleSize(3, 10)).isEqualTo(1);
        assertThat(SelectionAlgorithm.sampleSize(21, 10)).isEqualTo(3);
        assertThat(SelectionAlgorithm.sampleSize(5, 100)).isEqualTo(5);
    }

    @Test
    void selectsPerActivityWithStrataShares() {
        List<Candidate> all = new ArrayList<>(pool("CA", 100, 5, 2));
        all.addAll(pool("CAT", 40, 4, 3));
        List<Pick> picks = SelectionAlgorithm.select(all, 20, 42L);

        Map<String, List<Pick>> byAct = picks.stream().collect(Collectors.groupingBy(p -> p.candidate().activity()));
        assertThat(byAct.get("CA")).hasSize(20);
        assertThat(byAct.get("CAT")).hasSize(8);
        long icme = byAct.get("CA").stream().filter(p -> p.stratum() == Stratum.ICME).count();
        long non = byAct.get("CA").stream().filter(p -> p.stratum() == Stratum.NON_ICME).count();
        assertThat(icme).isBetween(8L, 10L);
        assertThat(non).isBetween(8L, 10L);
        assertThat(picks.stream().map(p -> p.candidate().workId()).distinct().count()).isEqualTo(picks.size());
    }

    @Test
    void smallSampleSpreadsOverDistinctDivisions() {
        List<Candidate> all = pool("ANR", 30, 6, 2);
        List<Pick> picks = SelectionAlgorithm.select(all, 10, 7L);
        assertThat(picks).hasSize(3);
        Set<Long> divs = picks.stream().map(p -> p.candidate().divId()).collect(Collectors.toSet());
        assertThat(divs).hasSize(3);
    }

    @Test
    void sameSeedGivesSameDraw() {
        List<Candidate> all = pool("CA", 60, 4, 2);
        assertThat(SelectionAlgorithm.select(all, 15, 99L)).isEqualTo(SelectionAlgorithm.select(all, 15, 99L));
    }

    @Test
    void fallsBackToPoolWhenAStratumIsEmpty() {
        List<Candidate> all = pool("IWMP", 20, 2, 1000).stream().map(c -> new Candidate(c.workId(), c.divId(), c.activity(), false))
                .toList();
        List<Pick> picks = SelectionAlgorithm.select(all, 50, 1L);
        assertThat(picks).hasSize(10);
        assertThat(picks).noneMatch(p -> p.stratum() == Stratum.ICME);
    }
}
