package in.gov.campa.monitoring.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FormLogicTest {
    private final ObjectMapper om = new ObjectMapper();

    private JsonNode j(String s) throws Exception {
        return om.readTree(s.replace('\'', '"'));
    }

    @Test
    void legacyShowIfKeepsWorking() throws Exception {
        JsonNode f = j("{'key':'why','showIf':{'key':'done','values':['No']}}");
        assertTrue(FormLogic.visible(f, j("{'done':'no'}")));
        assertFalse(FormLogic.visible(f, j("{'done':'Yes'}")));
        assertFalse(FormLogic.visible(f, j("{}")));
        assertTrue(FormLogic.visible(j("{'key':'x','showIf':{'key':'a'}}"), j("{'a':'anything'}")));
    }

    @Test
    void operators() throws Exception {
        JsonNode a = j("{'n':'12.5','m':['A','B'],'t':''}");
        assertTrue(FormLogic.matches(j("{'key':'n','op':'gt','values':[10]}"), a));
        assertFalse(FormLogic.matches(j("{'key':'n','op':'lte','values':['12']}"), a));
        assertTrue(FormLogic.matches(j("{'key':'m','op':'in','values':['b']}"), a));
        assertTrue(FormLogic.matches(j("{'key':'m','op':'nin','values':['c']}"), a));
        assertTrue(FormLogic.matches(j("{'key':'t','op':'empty'}"), a));
        assertTrue(FormLogic.matches(j("{'key':'zz','op':'neq','values':['x']}"), a));
    }

    @Test
    void requiredIfOnlyWhileVisible() throws Exception {
        JsonNode f = j("{'key':'survival','requiredIf':{'key':'planted','op':'gt','values':[0]},'showIf':{'key':'stage','values':['Post-plantation']}}");
        assertTrue(FormLogic.required(f, j("{'planted':5,'stage':'Post-plantation'}")));
        assertFalse(FormLogic.required(f, j("{'planted':0,'stage':'Post-plantation'}")));
        assertFalse(FormLogic.required(f, j("{'planted':5,'stage':'Pre-plantation'}")));
        assertTrue(FormLogic.required(j("{'key':'x','required':true}"), j("{}")));
    }
}