package in.gov.campa.monitoring.serviceImpl;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;

import in.gov.campa.monitoring.service.ScoringService;

/**
 * Applies the M&E framework 0-5 marking bands to an inspection's answers.
 * thresholds [10,20,40,60,80] means: <=10 -> 0, <=20 -> 1, <=40 -> 2, <=60 -> 3, <=80 -> 4, else 5.
 */
@Service
public class ScoringServiceImpl implements ScoringService {

    @Override
    public Result score(JsonNode schema, JsonNode answers) {
        List<IndicatorScore> out = new ArrayList<>();
        int sum = 0;
        int scored = 0;
        for (JsonNode s : schema.path("sections")) {
            for (JsonNode f : s.path("fields")) {
                if (!"score".equals(f.path("type").asText())) continue;
                JsonNode sc = f.path("scoring");
                Double input = inputPercentOrValue(sc, answers);
                Integer score = null;
                if (input != null) {
                    score = band(input, sc.path("thresholds"), sc.path("inverse").asBoolean(false));
                } else if (answers.path(f.path("key").asText()).isNumber()) {
                    score = Math.max(0, Math.min(5, answers.path(f.path("key").asText()).asInt()));
                }
                if (score != null) {
                    sum += score;
                    scored++;
                }
                out.add(new IndicatorScore(f.path("key").asText(), s.path("title").asText(),
                        f.path("label").asText(), input, score, sc.path("band").asText(null)));
            }
        }
        Double avg = scored == 0 ? null : Math.round(sum * 100.0 / scored) / 100.0;
        return new Result(out, avg, grade(avg), scored, out.size());
    }

    public static Double inputPercentOrValue(JsonNode sc, JsonNode answers) {
        String mode = sc.path("mode").asText("ratio");
        if ("ratio".equals(mode)) {
            Double t = num(answers.path(sc.path("targetKey").asText()));
            Double a = num(answers.path(sc.path("achievedKey").asText()));
            if (t == null || a == null || t <= 0) return null;
            return Math.round(a * 10000.0 / t) / 100.0;
        }
        return num(answers.path(sc.path("valueKey").asText()));
    }

    public static int band(double value, JsonNode thresholds, boolean inverse) {
        int s = 0;
        for (JsonNode t : thresholds) {
            if (value > t.asDouble()) s++;
        }
        s = Math.min(5, s);
        return inverse ? 5 - s : s;
    }

    public static String grade(Double avg) {
        if (avg == null) return null;
        if (avg >= 4.5) return "Excellent";
        if (avg >= 3.5) return "Very Good";
        if (avg >= 2.5) return "Good";
        if (avg >= 1.5) return "Average";
        return "Poor";
    }

    private static Double num(JsonNode n) {
        if (n == null || n.isMissingNode() || n.isNull()) return null;
        if (n.isNumber()) return n.asDouble();
        try {
            String s = n.asText().trim();
            return s.isEmpty() ? null : Double.valueOf(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
