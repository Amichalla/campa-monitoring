package in.gov.campa.monitoring.serviceImpl;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

import in.gov.campa.monitoring.jpa.CampaWork;
import in.gov.campa.monitoring.service.CampaWorkService;

/** PARIVESH repeats a work_id once per work-type segment; segments must add up, not overwrite each other. */
class CampaWorkMergeTest {

    private final CampaWorkService service = new CampaWorkServiceImpl(null, null, null, null, mock(WorkInspectionSupport.class),
            null, new ObjectMapper(), null, null, null, new WorkQueryCache(),
            new in.gov.campa.monitoring.config.PariveshProgressGuard(false));

    private static CampaWork segment(String type, double fund, double utilised, double area, String acts) {
        CampaWork w = new CampaWork();
        w.setWorkId(7L);
        w.setWorkTypeName(type);
        w.setFundNational(fund);
        w.setTotalCosting(fund);
        w.setUtilisedFund(utilised);
        w.setApprovedPhysical(area);
        w.setCarriedOut(area / 2);
        w.setActivitiesJson(acts);
        return w;
    }

    @Test
    void segmentsOfOneWorkAreSummedAndActivitiesJoined() {
        CampaWork a = segment("Pre-plantation", 100, 40, 10, "[{\"id\":1,\"kml\":[{}]}]");
        CampaWork b = segment("Plantation", 250, 60, 5, "[{\"id\":2,\"kml\":[]},{\"id\":3,\"kml\":[{},{}]}]");
        CampaWork m = service.combine(a, b);
        assertEquals(350, m.getFundNational());
        assertEquals(350, m.getTotalCosting());
        assertEquals(100, m.getUtilisedFund());
        assertEquals(15, m.getApprovedPhysical());
        assertEquals(7.5, m.getCarriedOut());
        assertEquals(3, m.getActivityCount());
        assertEquals(3, m.getKmlCount());
        assertEquals("Pre-plantation, Plantation", m.getWorkTypeName());
    }

    @Test
    void repeatedActivityIsNotCountedTwice() {
        CampaWork a = segment("Plantation", 10, 0, 1, "[{\"id\":1,\"kml\":[]}]");
        CampaWork b = segment("Plantation", 20, 0, 1, "[{\"id\":1,\"kml\":[]}]");
        CampaWork m = service.combine(a, b);
        assertEquals(1, m.getActivityCount());
        assertEquals("Plantation", m.getWorkTypeName());
    }
}
