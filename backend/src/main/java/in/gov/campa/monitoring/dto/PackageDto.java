package in.gov.campa.monitoring.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Package summary. Before initiation the TPM&E entity only sees the number of assigned locations;
 * National never receives site-level data (BRD ?4.2, ?6).
 */
public record PackageDto(
        Long id,
        Integer stateId,
        String stateName,
        Integer packageNo,
        String packageLabel,
        String cycle,
        String status,
        String statusLabel,
        Long entityUserId,
        String entityName,
        int siteCount,
        int divisionCount,
        long completed,
        long unableToVisit,
        long pending,
        boolean locationsRevealed,
        boolean readOnly,
        LocalDate selectionDate,
        Instant selectedAt,
        Instant initiatedAt,
        String initiatedByName,
        Instant submittedAt,
        Instant closedAt,
        ReportDto midTerm,
        ReportDto finalReport,
        List<String> actions) {
}
