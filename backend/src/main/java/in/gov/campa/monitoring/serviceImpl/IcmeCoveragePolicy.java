package in.gov.campa.monitoring.serviceImpl;

import org.springframework.stereotype.Component;

import in.gov.campa.monitoring.jpa.CampaWork;

/**
 * Decides whether an APO work is already covered by internal (ICM&E) monitoring. PARIVESH does not expose an explicit
 * flag yet, so a work with reported progress data is treated as covered. Replace when the State ICM&E feed is available.
 */
@Component
public class IcmeCoveragePolicy {
    public boolean covered(CampaWork w) {
        return w.isDataAvailable() && w.getCarriedOut() != null && w.getCarriedOut() > 0;
    }
}
