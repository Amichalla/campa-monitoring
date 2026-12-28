package in.gov.campa.monitoring.dto;

import java.time.Instant;

public record EventDto(Long id, String action, String detail, String actorName, String actorRole, Instant at) {
}
