package in.gov.campa.monitoring.dto;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

/** Designer palette: score bands, field types and the evidence suggestions taken from the M&E framework. */
public record LogFrameMetaDto(JsonNode bands, List<FieldType> fieldTypes, List<String> evidence, List<String> categories) {
    public record FieldType(String type, String label, String icon, boolean hasOptions) {}
}
