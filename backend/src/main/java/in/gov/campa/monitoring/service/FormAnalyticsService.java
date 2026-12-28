package in.gov.campa.monitoring.service;

import java.util.List;

import in.gov.campa.monitoring.dto.AnalyticsDtos.Query;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.FormTemplate;

/**
 * Widgets on the data captured in log-frame inspection forms: any number / score field aggregated (sum, average,
 * min, max, count) or any choice field counted per option, by State, circle, division, year, activity, inspector or
 * month. Reporting roles see approved inspections only; TPM&E roles see submitted, verified and approved ones.
 */
public interface FormAnalyticsService {

    record Field(String key, String label, String type, String section, List<String> options, boolean numeric) {
    }

    record LogframeFields(Long id, String code, String name, long inspections, List<Field> fields) {
    }

    record FormRow(String key, String label, Double value, long count) {
    }

    record FormSeries(String name, List<Double> data) {
    }

    record FormResult(Long logframeId, String logframe, String field, String fieldLabel, String fieldType, String agg, String groupBy, long inspections, List<FormRow> rows, List<String> categories, List<FormSeries> series) {
    }

    /**
     * Published log frames with their analysable fields (numbers, scores, choices) and inspection counts.
     */
    List<LogframeFields> catalog(AppUser me);

    List<Field> fields(FormTemplate f);

    FormResult data(AppUser me, Long logframeId, String fieldKey, String agg, String groupBy, Query q);
}
