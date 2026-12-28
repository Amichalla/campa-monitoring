package in.gov.campa.monitoring.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** The PDF is first uploaded through /api/files; this links it to the package as a new report version. */
public record ReportUploadRequest(@NotBlank String type, @NotNull Long attachmentId) {
}
