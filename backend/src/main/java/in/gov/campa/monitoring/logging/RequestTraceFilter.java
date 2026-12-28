package in.gov.campa.monitoring.logging;

import java.io.IOException;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Assigns a trace id to every API request, exposes it in the {@code X-Trace-Id} response header
 * and in the logging MDC (so every log line of the request carries it), and writes one access
 * line per request with status and duration.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestTraceFilter extends OncePerRequestFilter {

    public static final String TRACE_ID = "traceId";
    public static final String USER = "user";
    public static final String HEADER = "X-Trace-Id";

    private static final Logger log = LoggerFactory.getLogger("ACCESS");

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String incoming = req.getHeader(HEADER);
        String traceId = incoming != null && incoming.matches("[A-Za-z0-9-]{6,64}")
                ? incoming
                : UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        MDC.put(TRACE_ID, traceId);
        res.setHeader(HEADER, traceId);
        long start = System.nanoTime();
        try {
            chain.doFilter(req, res);
        } finally {
            long ms = (System.nanoTime() - start) / 1_000_000;
            int status = res.getStatus();
            String line = "{} {} -> {} ({} ms)";
            if (status >= 500) log.error(line, req.getMethod(), req.getRequestURI(), status, ms);
            else if (status >= 400) log.warn(line, req.getMethod(), req.getRequestURI(), status, ms);
            else log.info(line, req.getMethod(), req.getRequestURI(), status, ms);
            MDC.remove(TRACE_ID);
            MDC.remove(USER);
        }
    }
}
