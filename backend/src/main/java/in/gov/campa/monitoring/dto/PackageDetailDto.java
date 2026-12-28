package in.gov.campa.monitoring.dto;

import java.util.List;

public record PackageDetailDto(PackageDto pkg, List<SiteDto> sites, List<ReportDto> reports, List<EventDto> events) {
}
