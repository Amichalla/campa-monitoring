package in.gov.campa.monitoring.dto;

import java.time.Instant;

public record ReportDto(
        Long id,
        Long packageId,
        String type,
        String typeLabel,
        int version,
        Long attachmentId,
        String fileName,
        long sizeBytes,
        String status,
        String uploadedByName,
        Instant uploadedAt,
        String reviewedByName,
        Instant reviewedAt,
        String remarks,
        String stateName,
        Integer packageNo,
        String cycle) {
}
