package in.gov.campa.monitoring.dto;

import java.util.List;

import jakarta.validation.constraints.NotEmpty;

/** Binds the given CAMPA activity rows to a log frame; {@code logframeId = null} unbinds them. */
public record BindRequest(@NotEmpty List<Long> activityIds, Long logframeId) {
}

