package in.gov.campa.monitoring.serviceImpl;

import java.util.List;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import in.gov.campa.monitoring.jpa.CampaActivity;
import in.gov.campa.monitoring.service.ActivityTreeService;

class ActivityTreeServiceTest {
    private final ActivityTreeService service = new ActivityTreeServiceImpl(null, null, null, null, null, null);

    private static CampaActivity act(long id, int workType, String name) {
        CampaActivity a = new CampaActivity();
        a.setId(id);
        a.setActivityId(id);
        a.setHeadingId(11L);
        a.setSubActivityId(16L);
        a.setWorkTypeId(workType);
        a.setName(name);
        return a;
    }

    private final List<CampaActivity> ca = List.of(
            act(1, 1, "Survey and demarcation of the site as per KML"),
            act(2, 1, "Fencing"),
            act(3, 1, "Any other relevant activity"),
            act(4, 2, "Weeding, Tending and Cultural operations"),
            act(5, 2, "Repair of Fencing"),
            act(6, 2, "Any other relevant activity"),
            act(7, 2, "Casuality/Mortality Replacement"));

    @Test
    void exactNameWithinWorkTypeWins() {
        assertEquals(6L, service.match(ca, 2, "Any other relevant activity").orElseThrow().getId());
        assertEquals(3L, service.match(ca, 1, " any other relevant ACTIVITY ").orElseThrow().getId());
    }

    @Test
    void exactNameInOtherWorkTypeIsAccepted() {
        assertEquals(2L, service.match(ca, 4, "Fencing").orElseThrow().getId());
    }

    @Test
    void fuzzyMatchUsesTokenOverlap() {
        assertEquals(4L, service.match(ca, 2, "Weeding and tending operations").orElseThrow().getId());
        assertEquals(1L, service.match(ca, 1, "Survey & demarcation as per KML").orElseThrow().getId());
    }

    @Test
    void unrelatedNamesDoNotMatch() {
        assertTrue(service.match(ca, 1, "Construction of watch tower").isEmpty());
        assertTrue(service.match(ca, 1, "").isEmpty());
        assertTrue(service.match(List.of(), 1, "Fencing").isEmpty());
    }

    @Test
    void allWorkTypesBucketMatchesAnyWorkType() {
        List<CampaActivity> rule = List.of(act(10, ActivityTreeServiceImpl.ALL_WORK_TYPES, "Creation/Erection"),
                act(11, ActivityTreeServiceImpl.ALL_WORK_TYPES, "Maintenance (if any)"));
        assertEquals(11L, service.match(rule, 21, "Maintenance (if any)").orElseThrow().getId());
    }
}
