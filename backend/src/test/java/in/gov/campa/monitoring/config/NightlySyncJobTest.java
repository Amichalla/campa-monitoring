package in.gov.campa.monitoring.config;

import java.util.List;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NightlySyncJobTest {

    @Test
    void configuredFinancialYearsAreUsed() {
        NightlySyncJob job = new NightlySyncJob(null, null, null, new PariveshProgressGuard(false), true, " 2024-2025, 2025-2026 ,", "");
        assertEquals(List.of("2024-2025", "2025-2026"), job.finYears());
    }

    @Test
    void defaultsToCurrentAndPreviousFinancialYear() {
        List<String> fys = new NightlySyncJob(null, null, null, new PariveshProgressGuard(false), true, "", "").finYears();
        assertEquals(2, fys.size());
        assertTrue(fys.get(0).matches("\\d{4}-\\d{4}"));
        int cur = Integer.parseInt(fys.get(0).substring(0, 4));
        assertEquals((cur - 1) + "-" + cur, fys.get(1));
    }
}
