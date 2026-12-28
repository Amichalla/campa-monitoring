package in.gov.campa.monitoring.serviceImpl;

import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

import in.gov.campa.monitoring.jpa.CampaWork;
import in.gov.campa.monitoring.service.AnalyticsService;

class AnalyticsServiceTest {
    private final AnalyticsService svc = new AnalyticsServiceImpl(null, new ObjectMapper(), null, null, null, null, null, null, null,
            new in.gov.campa.monitoring.serviceImpl.WorkQueryCache());

    private static CampaWork work(long id, String code, String year, String acts) {
        CampaWork w = new CampaWork();
        w.setWorkId(id);
        w.setWorkCode(code);
        w.setFinYear(year);
        w.setDivId(1L);
        w.setMajorheadName("(b) artificial regeneration");
        w.setActivitiesJson(acts);
        return w;
    }

    private static String act(String name, double approved, double carried, String kml) {
        return "{\"name\":\"" + name + "\",\"approvedPhysical\":" + approved + ",\"carriedOut\":" + carried
                + ",\"fundNational\":100,\"utilisedFund\":100,\"kml\":[{\"name\":\"" + kml + "\"}]}";
    }

    @Test
    void activityIsCompleteOnlyWhenPhysicalTargetIsCarriedOut() {
        assertThat(AnalyticsServiceImpl.complete(5, 5, 0, 0)).isTrue();
        assertThat(AnalyticsServiceImpl.complete(5, 4.2, 100, 100)).isFalse();
        assertThat(AnalyticsServiceImpl.complete(0, 0, 100, 100)).isTrue();
        assertThat(AnalyticsServiceImpl.complete(0, 0, 100, 10)).isFalse();
    }

    @Test
    void normalisesKmlNames() {
        assertThat(AnalyticsServiceImpl.normKml("Mokhmalla Junerdhar tok 5.00 hec.kml")).isEqualTo("mokhmalla junerdhar tok 5 00 hec");
        assertThat(AnalyticsServiceImpl.normKml("a.kml")).isNull();
    }

    @Test
    void linksTheSameSiteAcrossYearsButNotWithinOneYear() {
        CampaWork y1 = work(1, "FC/CP/W/1/2024", "2024-2025", "[" + act("Soil working", 5, 5, "khanna gader pani tok.kml") + "]");
        CampaWork y2 = work(2, "FC/CP/W/2/2025", "2025-2026", "[" + act("Watch and Ward", 5, 2, "khanna gader pani tok.kml") + "]");
        CampaWork sameYear = work(3, "FC/CP/W/3/2025", "2025-2026", "[" + act("Fencing", 1, 1, "nautha mulla thali tok.kml") + "]");
        CampaWork sameYear2 = work(4, "FC/CP/W/4/2025", "2025-2026", "[" + act("Fencing", 1, 1, "nautha mulla thali tok.kml") + "]");

        List<List<CampaWork>> groups = svc.link(List.of(y1, y2, sameYear, sameYear2));

        assertThat(groups).hasSize(3);
        assertThat(groups.get(0)).extracting(CampaWork::getWorkId).containsExactly(1L, 2L);
    }

    @Test
    void workWithoutActivityDetailCountsAsOneActivity() {
        CampaWork w = work(9, "FC/CP/W/9/2025", "2025-2026", "[]");
        w.setApprovedPhysical(10.0);
        w.setCarriedOut(10.0);
        assertThat(svc.items(w)).singleElement().satisfies(i -> assertThat(i.complete()).isTrue());
    }
}
