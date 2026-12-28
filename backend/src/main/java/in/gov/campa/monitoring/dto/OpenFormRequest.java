package in.gov.campa.monitoring.dto;

/** Optional body of "open form": which activity of the site to monitor (first pending activity when null). */
public record OpenFormRequest(Long siteActivityId) {
}
