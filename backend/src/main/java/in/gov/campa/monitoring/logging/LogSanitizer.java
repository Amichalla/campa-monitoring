package in.gov.campa.monitoring.logging;

import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;

import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;

/**
 * Turns method arguments and return values into short, safe log text. Secrets are masked by
 * parameter name, request bodies/entities are reduced to their type so that personal data
 * (Aadhaar, phone, e-mail, passwords) never reaches the log files.
 */
final class LogSanitizer {

    private static final int MAX_TEXT = 80;
    private static final String[] SECRET_HINTS = { "password", "passwd", "pwd", "secret", "token", "otp", "aadhaar", "pin", "captcha" };

    private LogSanitizer() {
    }

    static String args(String[] names, Object[] values) {
        if (values == null || values.length == 0) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            if (i > 0) sb.append(", ");
            String name = names != null && i < names.length ? names[i] : "arg" + i;
            sb.append(name).append('=').append(isSecret(name) ? "****" : value(values[i]));
        }
        return sb.toString();
    }

    static String result(Object value) {
        if (value instanceof ResponseEntity<?> re) {
            Object body = re.getBody();
            return re.getStatusCode().value() + " " + (body == null ? "" : value(unwrap(body)));
        }
        return value(value);
    }

    private static Object unwrap(Object body) {
        if (body instanceof in.gov.campa.monitoring.dto.ApiResponse<?> api) {
            return api.data();
        }
        return body;
    }

    static String value(Object v) {
        if (v == null) return "null";
        if (v instanceof CharSequence s) return quote(s.toString());
        if (v instanceof Number || v instanceof Boolean || v instanceof Enum<?> || v instanceof Character) return v.toString();
        if (v instanceof java.time.temporal.Temporal || v instanceof java.util.UUID) return v.toString();
        if (v instanceof Collection<?> c) return type(v) + "[size=" + c.size() + "]";
        if (v instanceof Map<?, ?> m) return type(v) + "{size=" + m.size() + "}";
        if (v instanceof Optional<?> o) return o.isPresent() ? "Optional[" + type(o.get()) + "]" : "Optional.empty";
        if (v instanceof MultipartFile f) return "File(" + quote(f.getOriginalFilename()) + ", " + f.getSize() + " B)";
        if (v instanceof byte[] b) return "byte[" + b.length + "]";
        if (v.getClass().isArray()) return type(v) + "[" + java.lang.reflect.Array.getLength(v) + "]";
        if (v instanceof ServletRequest || v instanceof ServletResponse) return type(v);
        if (v instanceof java.security.Principal p) return "Principal(" + p.getName() + ")";
        return type(v);
    }

    private static boolean isSecret(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        for (String hint : SECRET_HINTS) {
            if (n.contains(hint)) return true;
        }
        return false;
    }

    private static String type(Object v) {
        String n = v.getClass().getSimpleName();
        return n.isEmpty() ? v.getClass().getName() : n;
    }

    private static String quote(String s) {
        if (s == null) return "null";
        String t = s.replaceAll("[\\r\\n\\t]+", " ");
        return "'" + (t.length() > MAX_TEXT ? t.substring(0, MAX_TEXT) + "...(" + t.length() + ")" : t) + "'";
    }
}
