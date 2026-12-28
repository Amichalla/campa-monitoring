package in.gov.campa.monitoring.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record LogFrameRequest(
        @NotBlank @Pattern(regexp = "[A-Za-z][A-Za-z0-9_-]{0,19}", message = "Code: letters, digits, - or _ (max 20)") String code,
        @NotBlank @Size(max = 200) String name,
        @Size(max = 30) String category,
        @Size(max = 2000) String description,
        @NotNull JsonNode definition) {
}
