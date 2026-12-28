package in.gov.campa.monitoring.serviceImpl.apo.engine;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Canonical form of PARIVESH classification text: Unicode NFKC, non-breaking spaces to spaces, whitespace collapsed,
 * trimmed, lower-cased. Deliberately no fuzzy matching, stemming or number stripping: "Fencing" and
 * "Fencing of forest areas" stay different values, so a valid activity is never excluded for a similar name.
 */
public final class ClassificationNormalizer {
    private static final Pattern WS = Pattern.compile("[\\s\\u00A0\\u2007\\u202F]+");

    private ClassificationNormalizer() {}

    public static String normalize(String value) {
        if (value == null) return "";
        String s = Normalizer.normalize(value, Normalizer.Form.NFKC);
        return WS.matcher(s).replaceAll(" ").trim().toLowerCase(Locale.ROOT);
    }

    /** Display form: NFKC + collapsed whitespace, original case. */
    public static String clean(String value) {
        if (value == null) return "";
        return WS.matcher(Normalizer.normalize(value, Normalizer.Form.NFKC)).replaceAll(" ").trim();
    }
}
