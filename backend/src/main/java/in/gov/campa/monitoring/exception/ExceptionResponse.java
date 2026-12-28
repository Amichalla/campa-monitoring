package in.gov.campa.monitoring.exception;

import java.util.List;

import org.slf4j.MDC;
import org.springframework.http.HttpStatus;

import com.fasterxml.jackson.annotation.JsonInclude;

import in.gov.campa.monitoring.logging.LoggedExceptions;
import in.gov.campa.monitoring.logging.RequestTraceFilter;

/**
 * Common body describing a failure. It is embedded as the {@code error} field of every
 * failed {@link in.gov.campa.monitoring.dto.ApiResponse}, whatever produced it (controller
 * method catch block, global exception handler or the security layer).
 *
 * <pre>
 * "error": {
 *   "code": "NOT_FOUND",
 *   "exception": "ApiException",
 *   "method": "AssignmentController.get",
 *   "origin": "EntityAssignmentServiceImpl.get",
 *   "traceId": "a1b2c3d4e5f6",
 *   "details": ["field: must not be blank"]
 * }
 * </pre>
 *
 * @param code      stable machine readable code (HTTP status name)
 * @param exception simple class name of the exception, null for security-layer errors
 * @param method    controller method that handled the request ("Class.method")
 * @param origin    deepest application method where the exception surfaced, if known
 * @param traceId   request trace id, also returned in the X-Trace-Id header and written to the log
 * @param details   optional detail list (validation errors etc.)
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExceptionResponse(
        String code,
        String exception,
        String method,
        String origin,
        String traceId,
        List<String> details) {

    public static ExceptionResponse of(HttpStatus status, Throwable ex, String method, List<String> details) {
        String origin = ex == null ? null : LoggedExceptions.originOf(ex);
        if (origin != null && origin.equals(method)) origin = null;
        return new ExceptionResponse(
                status.name(),
                ex == null ? null : ex.getClass().getSimpleName(),
                method,
                origin,
                MDC.get(RequestTraceFilter.TRACE_ID),
                details == null ? List.of() : details);
    }

    public static ExceptionResponse of(HttpStatus status, Throwable ex, String method) {
        return of(status, ex, method, null);
    }
}
