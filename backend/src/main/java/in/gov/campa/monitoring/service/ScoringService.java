package in.gov.campa.monitoring.service;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Applies the M&E framework 0-5 marking bands to an inspection's answers.
 * thresholds [10,20,40,60,80] means: <=10 -> 0, <=20 -> 1, <=40 -> 2, <=60 -> 3, <=80 -> 4, else 5.
 */
public interface ScoringService {

    record IndicatorScore(String key, String section, String label, Double input, Integer score, String band) {
    }

    record Result(List<IndicatorScore> indicators, Double average, String grade, int scored, int total) {
    }

    Result score(JsonNode schema, JsonNode answers);
}
