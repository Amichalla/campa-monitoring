package in.gov.campa.monitoring.dto;

import java.util.List;

/** Pre-check for final online submission: every site must be Completed or Unable to Visit (BRD ?4.6). */
public record CompletenessDto(int total, long completed, long unableToVisit, long pending, boolean ready,
        List<SiteDto> pendingSites) {
}
