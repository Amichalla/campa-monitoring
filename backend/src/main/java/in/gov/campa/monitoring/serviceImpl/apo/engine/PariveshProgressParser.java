package in.gov.campa.monitoring.serviceImpl.apo.engine;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.function.Consumer;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Streaming reader of the PARIVESH getProgresStateDetail response
 * ({@code data.consApoWorkList.{main_name}.{majorhead_name}[work]}, each work carrying {@code activity_list} as a JSON
 * string). Only one work object is materialised at a time, so memory is O(largest single work), independent of the
 * response size.
 */
public final class PariveshProgressParser {

    /** Counters of one parse call. */
    public static final class Stats {
        public long works;
        public long lines;
        public long malformedActivityLists;
    }

    private final ObjectMapper mapper;
    private final ExclusionMarkerDetector markers;

    public PariveshProgressParser(ObjectMapper mapper, ExclusionMarkerDetector markers) {
        this.mapper = mapper;
        this.markers = markers;
    }

    public Stats parse(InputStream in, Consumer<SourceRecord> sink) throws IOException {
        Stats stats = new Stats();
        try (JsonParser p = mapper.getFactory().createParser(in)) {
            while (p.nextToken() != null) {
                if (p.currentToken() != JsonToken.FIELD_NAME || !"consApoWorkList".equals(p.currentName())) continue;
                if (p.nextToken() != JsonToken.START_OBJECT) break;
                while (p.nextToken() == JsonToken.FIELD_NAME) {
                    String main = p.currentName();
                    if (p.nextToken() != JsonToken.START_OBJECT) {
                        p.skipChildren();
                        continue;
                    }
                    while (p.nextToken() == JsonToken.FIELD_NAME) {
                        String head = p.currentName();
                        if (p.nextToken() != JsonToken.START_ARRAY) {
                            p.skipChildren();
                            continue;
                        }
                        while (p.nextToken() == JsonToken.START_OBJECT) {
                            JsonNode work = mapper.readTree(p);
                            stats.works++;
                            emitLines(main, head, work, stats, sink);
                        }
                    }
                }
                break;
            }
        }
        return stats;
    }

    private void emitLines(String main, String head, JsonNode w, Stats stats, Consumer<SourceRecord> sink) {
        JsonNode list = w.path("activity_list");
        if (list.isTextual()) {
            try {
                list = mapper.readTree(list.asText());
            } catch (IOException e) {
                stats.malformedActivityLists++;
                return;
            }
        }
        if (list == null || !list.isArray()) return;
        boolean workMarked = markers.matches(w);
        Long workId = lng(w.path("work_id"));
        String workCode = txt(w.path("work_generated_id"));
        Integer stateId = intv(w.path("state_id"));
        Integer divId = intv(w.path("div_id"));
        String division = txt(w.path("division_name"));
        Integer activityId = intv(w.path("major_id"));
        String activityName = firstText(txt(w.path("main_name")), main);
        Integer subId = intv(w.path("majorhead_id"));
        String subName = firstText(txt(w.path("majorhead_name")), head);
        Integer workType = intv(w.path("work_type"));
        String workTypeName = txt(w.path("work_type_name"));
        String fy = txt(w.path("financial_year"));
        for (JsonNode a : list) {
            stats.lines++;
            sink.accept(new SourceRecord(lng(a.path("id")), workId, workCode, stateId, divId, division, activityId, activityName,
                    subId, subName, workType, workTypeName, txt(a.path("activity_name")), fy, dec(a.path("quantity")),
                    dec(a.path("costing")), dec(a.path("fund_national_campa")), dec(a.path("utilised_fund")),
                    dec(a.path("approved_physical_ha")), dec(a.path("activity_carried_out_ha")),
                    workMarked || markers.matches(a)));
        }
    }

    private static String firstText(String a, String b) {
        return a != null && !a.isBlank() ? a.trim() : (b == null ? null : b.trim());
    }

    static String txt(JsonNode n) {
        return n == null || n.isNull() || n.isMissingNode() || n.isContainerNode() ? null : n.asText();
    }

    static Long lng(JsonNode n) {
        if (n == null || n.isNull() || n.isMissingNode()) return null;
        if (n.canConvertToLong() && n.isIntegralNumber()) return n.asLong();
        String s = n.asText("").trim();
        if (s.isEmpty()) return null;
        try {
            return new BigDecimal(s).longValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            return null;
        }
    }

    static Integer intv(JsonNode n) {
        Long l = lng(n);
        return l == null || l > Integer.MAX_VALUE || l < Integer.MIN_VALUE ? null : l.intValue();
    }

    static BigDecimal dec(JsonNode n) {
        if (n == null || n.isNull() || n.isMissingNode()) return null;
        if (n.isNumber()) return n.decimalValue();
        String s = n.asText("").trim().replace(",", "");
        if (s.isEmpty()) return null;
        try {
            return new BigDecimal(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
