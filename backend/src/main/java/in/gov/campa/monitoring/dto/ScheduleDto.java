package in.gov.campa.monitoring.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record ScheduleDto(
        Long id,
        Integer stateId,
        String stateName,
        Integer packageNo,
        String cycle,
        LocalDate selectionDate,
        LocalDate originalDate,
        Long entityUserId,
        String entityName,
        List<String> logframeCodes,
        int samplePercent,
        String status,
        Long packageId,
        Instant executedAt,
        String lastMessage,
        int revisionCount,
        List<RevisionDto> revisions,
        Long apoPackageId,
        String apoPackageName) {
}
