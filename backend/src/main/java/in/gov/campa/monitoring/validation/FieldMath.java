package in.gov.campa.monitoring.validation;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Calculated fields and interval photographs of log-frame forms (mirror of the frontend form-math.ts).
 * <ul>
 *   <li>{@code formula}: arithmetic over other fields, e.g. {@code {alive} / {planted} * 100}. Only numbers,
 *       {@code + - * / ( )} and {@code {key}} references are allowed.</li>
 *   <li>{@code interval_photo}: one photo every N metres along a length. N is fixed ({@code intervalMode: fixed},
 *       {@code interval}) or picked from length tiers ({@code tiers: [{upTo, every}]}).</li>
 *   <li>Repeatable sections ({@code repeatable: true}) keep their answers as an array of row objects under the
 *       section {@code key}; references inside a row resolve to the row first, then to the whole form.</li>
 * </ul>
 */
public final class FieldMath {
    private FieldMath() {}

    /** BR default: up to 1 km every 250 m, 1-5 km every 500 m, 5-20 km every 1 km, 20-50 km every 2 km, beyond every 5 km. */
    public static final double[][] DEFAULT_TIERS = { { 1000, 250 }, { 5000, 500 }, { 20000, 1000 }, { 50000, 2000 }, { Double.MAX_VALUE, 5000 } };
    public static final int MAX_POINTS = 500;

    // ------------------------------------------------------------------ formula

    /** Keys referenced by a formula. */
    public static Set<String> references(String expr) {
        Set<String> out = new LinkedHashSet<>();
        if (expr == null) return out;
        var m = java.util.regex.Pattern.compile("\\{([A-Za-z][A-Za-z0-9_]*)}").matcher(expr);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    /** Throws IllegalArgumentException when the expression is not valid arithmetic. */
    public static void check(String expr) {
        new Parser(expr, k -> 1.0).parse();
    }

    /** Value of the formula, or null when a referenced value is missing or the result is not finite. */
    public static Double eval(String expr, Function<String, Double> lookup) {
        if (expr == null || expr.isBlank()) return null;
        try {
            Double v = new Parser(expr, lookup).parse();
            return v == null || v.isNaN() || v.isInfinite() ? null : v;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static final class Parser {
        private final String s;
        private final Function<String, Double> lookup;
        private int i;
        private boolean missing;

        Parser(String s, Function<String, Double> lookup) {
            this.s = s == null ? "" : s;
            this.lookup = lookup;
        }

        Double parse() {
            double v = expr();
            skip();
            if (i < s.length()) throw new IllegalArgumentException("Unexpected '" + s.charAt(i) + "' in formula");
            return missing ? null : v;
        }

        private void skip() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }

        private double expr() {
            double v = term();
            for (skip(); i < s.length() && (s.charAt(i) == '+' || s.charAt(i) == '-'); skip()) {
                char op = s.charAt(i++);
                double r = term();
                v = op == '+' ? v + r : v - r;
            }
            return v;
        }

        private double term() {
            double v = factor();
            for (skip(); i < s.length() && (s.charAt(i) == '*' || s.charAt(i) == '/'); skip()) {
                char op = s.charAt(i++);
                double r = factor();
                v = op == '*' ? v * r : v / r;
            }
            return v;
        }

        private double factor() {
            skip();
            if (i >= s.length()) throw new IllegalArgumentException("Formula ends unexpectedly");
            char c = s.charAt(i);
            if (c == '-') { i++; return -factor(); }
            if (c == '+') { i++; return factor(); }
            if (c == '(') {
                i++;
                double v = expr();
                skip();
                if (i >= s.length() || s.charAt(i) != ')') throw new IllegalArgumentException("Missing ')' in formula");
                i++;
                return v;
            }
            if (c == '{') {
                int end = s.indexOf('}', i);
                if (end < 0) throw new IllegalArgumentException("Missing '}' in formula");
                String key = s.substring(i + 1, end).trim();
                if (!key.matches("[A-Za-z][A-Za-z0-9_]*")) throw new IllegalArgumentException("Invalid field reference '" + key + "'");
                i = end + 1;
                Double v = lookup.apply(key);
                if (v == null) { missing = true; return 0; }
                return v;
            }
            int start = i;
            while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) i++;
            if (start == i) throw new IllegalArgumentException("Unexpected '" + c + "' in formula");
            try {
                return Double.parseDouble(s.substring(start, i));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid number in formula");
            }
        }
    }

    // ------------------------------------------------------------------ interval photographs

    /** Metres between two photographs for the given total length, per the field's settings. */
    public static double interval(JsonNode field, double length) {
        if ("fixed".equals(field.path("intervalMode").asText(""))) {
            double every = field.path("interval").asDouble(0);
            return every > 0 ? every : 100;
        }
        JsonNode tiers = field.path("tiers");
        if (tiers.isArray() && !tiers.isEmpty()) {
            double last = 0;
            for (JsonNode t : tiers) {
                double upTo = t.path("upTo").isNumber() ? t.path("upTo").asDouble() : Double.MAX_VALUE;
                last = t.path("every").asDouble(0);
                if (length <= upTo && last > 0) return last;
            }
            if (last > 0) return last;
        }
        for (double[] t : DEFAULT_TIERS) if (length <= t[0]) return t[1];
        return DEFAULT_TIERS[DEFAULT_TIERS.length - 1][1];
    }

    /** Chainages (m) where a photograph is needed: 0, every, 2 x every ... and the end point. */
    public static List<Double> points(JsonNode field, Double length) {
        List<Double> out = new ArrayList<>();
        if (length == null || length <= 0) return out;
        double every = interval(field, length);
        int cap = field.path("maxPoints").asInt(MAX_POINTS);
        for (double d = 0; d < length - 1e-9 && out.size() < cap; d += every) out.add(round2(d));
        if (out.size() < cap) out.add(round2(length));
        return out;
    }

    /** Total length for an interval-photo field: the linked length field (row first) or the value's own lengthM. */
    public static Double length(JsonNode field, JsonNode value, JsonNode row, JsonNode answers) {
        String key = field.path("lengthKey").asText("");
        if (!key.isBlank()) {
            Double v = num(row == null ? null : row.get(key));
            if (v == null) v = num(answers == null ? null : answers.get(key));
            return v;
        }
        return value == null ? null : num(value.get("lengthM"));
    }

    /** True when every required chainage has a photograph. */
    public static boolean intervalComplete(JsonNode field, JsonNode value, JsonNode row, JsonNode answers) {
        List<Double> pts = points(field, length(field, value, row, answers));
        if (pts.isEmpty()) return false;
        JsonNode got = value == null ? null : value.path("points");
        if (got == null || !got.isArray()) return false;
        int n = 0;
        for (Double p : pts) {
            for (JsonNode g : got)
                if (g.path("fileId").canConvertToLong() && Math.abs(g.path("atM").asDouble(-1) - p) < 0.01) {
                    n++;
                    break;
                }
        }
        return n == pts.size();
    }

    // ------------------------------------------------------------------ answers walk

    /** Recomputes every formula field (top level and inside repeatable rows) so stored values are authoritative. */
    public static void recompute(JsonNode schema, ObjectNode answers) {
        for (int pass = 0; pass < 3; pass++) {
            for (JsonNode s : schema.path("sections")) {
                if (s.path("repeatable").asBoolean(false)) {
                    JsonNode rows = answers.path(s.path("key").asText());
                    if (!rows.isArray()) continue;
                    for (JsonNode r : rows) if (r.isObject()) applyFormulas(s, (ObjectNode) r, answers);
                } else {
                    applyFormulas(s, answers, answers);
                }
            }
        }
    }

    private static void applyFormulas(JsonNode section, ObjectNode target, JsonNode answers) {
        for (JsonNode f : section.path("fields")) {
            if (!"formula".equals(f.path("type").asText())) continue;
            String key = f.path("key").asText();
            Double v = eval(f.path("formula").asText(""), k -> {
                Double x = num(target.get(k));
                return x != null ? x : num(answers.get(k));
            });
            if (v == null) target.putNull(key);
            else target.put(key, round(v, f.path("decimals").asInt(2)));
        }
    }

    /** Labels of required fields left empty (repeatable sections are checked row by row). */
    public static List<String> missing(JsonNode schema, JsonNode answers) {
        List<String> out = new ArrayList<>();
        for (JsonNode s : schema.path("sections")) {
            if (s.path("repeatable").asBoolean(false)) {
                String title = s.path("title").asText();
                JsonNode rows = answers.path(s.path("key").asText());
                int count = rows.isArray() ? rows.size() : 0;
                int min = minRows(s, answers);
                if (count < min) out.add(title + ": at least " + min + " row(s)");
                for (int r = 0; r < count; r++) {
                    JsonNode row = rows.get(r);
                    JsonNode scope = merge(answers, row);
                    for (JsonNode f : s.path("fields"))
                        if (missingField(f, row.path(f.path("key").asText()), scope, row, answers))
                            out.add(title + " #" + (r + 1) + ": " + f.path("label").asText());
                }
            } else {
                for (JsonNode f : s.path("fields"))
                    if (missingField(f, answers.path(f.path("key").asText()), answers, null, answers))
                        out.add(f.path("label").asText());
            }
        }
        return out;
    }

    private static boolean missingField(JsonNode f, JsonNode v, JsonNode scope, JsonNode row, JsonNode answers) {
        if (!FormLogic.required(f, scope)) return false;
        if ("interval_photo".equals(f.path("type").asText())) return !intervalComplete(f, v, row, answers);
        if ("formula".equals(f.path("type").asText())) return false;
        return FormLogic.isEmpty(v);
    }

    /** Minimum rows of a repeatable section: its minRows, or the number in its rowsFromKey field. */
    public static int minRows(JsonNode section, JsonNode answers) {
        int min = section.path("minRows").asInt(0);
        String from = section.path("rowsFromKey").asText("");
        if (!from.isBlank()) {
            Double n = num(answers.get(from));
            if (n != null) min = Math.max(min, (int) Math.floor(n));
        }
        return min;
    }

    private static JsonNode merge(JsonNode answers, JsonNode row) {
        if (!(answers instanceof ObjectNode a) || row == null || !row.isObject()) return answers;
        ObjectNode m = a.deepCopy();
        row.fields().forEachRemaining(e -> m.set(e.getKey(), e.getValue()));
        return m;
    }

    public static Double num(JsonNode n) {
        if (n == null || n.isMissingNode() || n.isNull()) return null;
        if (n.isNumber()) return n.asDouble();
        if (n.isArray() || n.isObject()) return null;
        try {
            String s = n.asText().trim();
            return s.isEmpty() ? null : Double.valueOf(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static double round2(double d) {
        return Math.round(d * 100.0) / 100.0;
    }

    private static double round(double v, int decimals) {
        double p = Math.pow(10, Math.max(0, Math.min(6, decimals)));
        return Math.round(v * p) / p;
    }

    /** Ids of every attachment referenced anywhere in the value (photos, files, interval points, rows). */
    public static void collectFileIds(JsonNode v, List<Long> out) {
        if (v == null) return;
        if (v.isObject() && v.path("fileId").canConvertToLong()) out.add(v.path("fileId").asLong());
        if (v.isContainerNode()) for (JsonNode c : v) collectFileIds(c, out);
    }
}
