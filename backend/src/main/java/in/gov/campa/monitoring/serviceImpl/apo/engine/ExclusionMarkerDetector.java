package in.gov.campa.monitoring.serviceImpl.apo.engine;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Detects an explicit "Not covered in APO" statement in a PARIVESH work or activity line. Markers and the scanned
 * fields are configuration ({@code app.apo.exclusion.*}) because the observed API carries no dedicated flag; matching is
 * a case/whitespace-insensitive "contains" on the configured fields only.
 */
public final class ExclusionMarkerDetector {
    private final List<String> markers;
    private final List<String> fields;

    public ExclusionMarkerDetector(List<String> markers, List<String> fields) {
        this.markers = markers == null ? List.of()
                : markers.stream().map(ClassificationNormalizer::normalize).filter(m -> !m.isEmpty()).distinct().toList();
        this.fields = fields == null ? List.of() : List.copyOf(fields);
    }

    public boolean matches(JsonNode node) {
        if (markers.isEmpty() || node == null || !node.isObject()) return false;
        for (String f : fields) {
            JsonNode v = node.get(f);
            if (v == null || v.isNull() || v.isContainerNode()) continue;
            if (contains(v.asText())) return true;
        }
        return false;
    }

    public boolean contains(String text) {
        if (text == null || text.isEmpty() || markers.isEmpty()) return false;
        String n = ClassificationNormalizer.normalize(text);
        for (String m : markers) if (n.contains(m)) return true;
        return false;
    }
}
