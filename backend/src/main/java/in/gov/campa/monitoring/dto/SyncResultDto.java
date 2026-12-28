package in.gov.campa.monitoring.dto;

public record SyncResultDto(String scope, boolean live, int created, int updated, String message) {
}

