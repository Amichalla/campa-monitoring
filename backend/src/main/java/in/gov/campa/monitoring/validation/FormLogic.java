package in.gov.campa.monitoring.validation;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Conditional rules used by logbook / log-frame forms.
 * <ul>
 *   <li>{@code "showIf": {"key": "other", "op": "eq", "values": ["Yes"]}} - the field is shown (and validated) only
 *       while the condition holds.</li>
 *   <li>{@code "requiredIf": {...same shape...}} - the field becomes mandatory while the condition holds.</li>
 * </ul>
 * Operators: {@code in} (default when values are given), {@code nin}, {@code eq}, {@code neq}, {@code gt}, {@code gte},
 * {@code lt}, {@code lte}, {@code filled} (default without values) and {@code empty}. Text comparison ignores case;
 * multi-select answers match when any selected option matches.
 */
public final class FormLogic {
    private FormLogic() {}

    public static boolean visible(JsonNode field, JsonNode answers) {
        JsonNode cond = field.path("showIf");
        return !hasCondition(cond) || matches(cond, answers);
    }

    /** Required = statically required or a matching requiredIf rule, and only while the field is visible. */
    public static boolean required(JsonNode field, JsonNode answers) {
        if (!visible(field, answers)) return false;
        if (field.path("required").asBoolean(false)) return true;
        JsonNode cond = field.path("requiredIf");
        return hasCondition(cond) && matches(cond, answers);
    }

    public static boolean hasCondition(JsonNode cond) {
        return cond != null && cond.isObject() && !cond.path("key").asText("").isBlank();
    }

    public static boolean matches(JsonNode cond, JsonNode answers) {
        String key = cond.path("key").asText("");
        JsonNode v = answers == null ? null : answers.path(key);
        boolean empty = isEmpty(v);
        JsonNode values = cond.path("values");
        boolean hasValues = values.isArray() && !values.isEmpty();
        String op = cond.path("op").asText("").toLowerCase();
        if (op.isBlank()) op = hasValues ? "in" : "filled";
        switch (op) {
            case "filled": return !empty;
            case "empty": return empty;
            case "nin":
            case "neq": return empty || !anyEquals(v, values);
            case "in":
            case "eq": return !empty && (!hasValues || anyEquals(v, values));
            case "gt": case "gte": case "lt": case "lte": {
                if (empty || !hasValues) return false;
                Double x = number(v), y = number(values.get(0));
                if (x == null || y == null) return false;
                int c = Double.compare(x, y);
                return switch (op) {
                    case "gt" -> c > 0;
                    case "gte" -> c >= 0;
                    case "lt" -> c < 0;
                    default -> c <= 0;
                };
            }
            default: return !empty;
        }
    }

    private static boolean anyEquals(JsonNode v, JsonNode values) {
        for (JsonNode want : values) {
            String w = want.asText();
            if (v.isArray()) {
                for (JsonNode x : v) if (x.asText().equalsIgnoreCase(w)) return true;
            } else if (v.asText().equalsIgnoreCase(w)) return true;
        }
        return false;
    }

    private static Double number(JsonNode n) {
        if (n == null) return null;
        if (n.isNumber()) return n.asDouble();
        try {
            return Double.parseDouble(n.asText().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static boolean isEmpty(JsonNode v) {
        return v == null || v.isMissingNode() || v.isNull() || (v.isTextual() && v.asText().isBlank()) || (v.isContainerNode() && v.isEmpty());
    }
}