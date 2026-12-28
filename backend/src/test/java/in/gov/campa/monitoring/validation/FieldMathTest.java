package in.gov.campa.monitoring.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

class FieldMathTest {
    private final ObjectMapper om = new ObjectMapper();

    private JsonNode j(String s) throws Exception {
        return om.readTree(s.replace('\'', '"'));
    }

    @Test
    void formulaEvaluatesArithmeticAndReferences() {
        Map<String, Double> v = Map.of("alive", 3.0, "planted", 4.0);
        assertEquals(75.0, FieldMath.eval("{alive} / {planted} * 100", v::get));
        assertEquals(-2.0, FieldMath.eval("-(1 + 1)", v::get));
        assertNull(FieldMath.eval("{alive} / {missing}", v::get));
        assertNull(FieldMath.eval("{alive} / 0", v::get));
        assertThrows(IllegalArgumentException.class, () -> FieldMath.check("{a} +"));
        assertThrows(IllegalArgumentException.class, () -> FieldMath.check("alert(1)"));
        assertEquals(List.of("alive", "planted"), List.copyOf(FieldMath.references("{alive}/{planted}")));
    }

    @Test
    void intervalFollowsBrTiersAndFixedMode() throws Exception {
        JsonNode tiered = j("{'type':'interval_photo'}");
        assertEquals(250, FieldMath.interval(tiered, 800));
        assertEquals(500, FieldMath.interval(tiered, 3000));
        assertEquals(1000, FieldMath.interval(tiered, 12000));
        assertEquals(2000, FieldMath.interval(tiered, 40000));
        assertEquals(List.of(0.0, 250.0, 500.0, 750.0, 800.0), FieldMath.points(tiered, 800.0));

        JsonNode fixed = j("{'type':'interval_photo','intervalMode':'fixed','interval':100}");
        assertEquals(6, FieldMath.points(fixed, 500.0).size());
        assertTrue(FieldMath.points(fixed, null).isEmpty());
    }

    @Test
    void repeatableRowsAreValidatedAndFormulasRecomputed() throws Exception {
        JsonNode schema = j("{'sections':[{'title':'Fencing','fields':[{'key':'types','label':'No. of types','type':'number','required':true}]},"
                + "{'title':'Fencing type','repeatable':true,'key':'fence','rowsFromKey':'types','fields':["
                + "{'key':'kind','label':'Type','type':'select','required':true},"
                + "{'key':'depth','label':'Depth','type':'number','requiredIf':{'key':'kind','values':['Trench']}},"
                + "{'key':'len','label':'Length','type':'number'},"
                + "{'key':'pics','label':'Photos','type':'interval_photo','lengthKey':'len','intervalMode':'fixed','interval':100,'required':true},"
                + "{'key':'pct','label':'Done %','type':'formula','formula':'{len} / 200 * 100'}]}]}");
        ObjectNode a = (ObjectNode) j("{'types':2,'fence':[{'kind':'Trench','len':100,'pics':{'points':[{'atM':0,'fileId':1},{'atM':100,'fileId':2}]}}]}");
        FieldMath.recompute(schema, a);
        assertEquals(50.0, a.path("fence").get(0).path("pct").asDouble());
        List<String> missing = FieldMath.missing(schema, a);
        assertTrue(missing.contains("Fencing type: at least 2 row(s)"));
        assertTrue(missing.contains("Fencing type #1: Depth"));
        assertFalse(missing.stream().anyMatch(m -> m.contains("Photos")));
    }
}
