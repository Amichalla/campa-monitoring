package in.gov.campa.monitoring.dto;

import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.annotation.JsonInclude;

import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.exception.ExceptionResponse;
import in.gov.campa.monitoring.logging.LoggedExceptions;

/**
 * Common envelope for every REST response of the portal.
 *
 * <pre>
 * { "success": true, "status": 200, "message": "OK", "data": {...}, "path": "/api/..", "timestamp": ".." }
 * { "success": false, "status": 400, "message": "Reason", "data": null,
 *   "error": { "code": "BAD_REQUEST", "exception": "..", "method": "..", "traceId": "..", "details": [..] }, ... }
 * </pre>
 *
 * Controllers use {@link #ok}, {@link #of} on success and {@link #fail} inside their
 * method-level catch block; {@code GlobalExceptionHandler} uses {@link #error} for anything
 * thrown before or outside a controller method (validation, security, unknown routes).
 */
public record ApiResponse<T>(
        boolean success,
        int status,
        String message,
        T data,
        @JsonInclude(JsonInclude.Include.NON_NULL) ExceptionResponse error,
        String path,
        String timestamp) {

    private static final Logger log = LoggerFactory.getLogger(ApiResponse.class);

    /** 200 OK with data. */
    public static <T> ResponseEntity<ApiResponse<T>> ok(T data) {
        return ok(data, HttpStatus.OK);
    }

    /** Success with an explicit status (e.g. 201 Created). */
    public static <T> ResponseEntity<ApiResponse<T>> ok(T data, HttpStatus status) {
        return ResponseEntity.status(status).body(build(true, status, defaultMessage(status), data, null));
    }

    /** 200 OK with a custom success message. */
    public static <T> ResponseEntity<ApiResponse<T>> ok(T data, String message) {
        return ResponseEntity.ok(build(true, HttpStatus.OK, message, data, null));
    }

    /**
     * Wraps an existing ResponseEntity keeping its status and headers. A 204 has no body by
     * definition, so it is turned into 200 to be able to carry the envelope.
     */
    public static <T> ResponseEntity<ApiResponse<T>> of(ResponseEntity<T> entity) {
        HttpStatusCode code = entity.getStatusCode();
        HttpStatus status = HttpStatus.resolve(code.value());
        if (status == null || status == HttpStatus.NO_CONTENT) status = HttpStatus.OK;
        boolean success = !status.isError();
        return ResponseEntity.status(status).headers(entity.getHeaders())
                .body(build(success, status, defaultMessage(status), entity.getBody(), null));
    }

    /** Error envelope with a status, message and the common exception body. */
    public static <T> ResponseEntity<ApiResponse<T>> error(HttpStatus status, String message, ExceptionResponse error) {
        return ResponseEntity.status(status).body(build(false, status, message == null ? status.getReasonPhrase() : message, null, error));
    }

    /** Error envelope built from an exception (no handling method known). */
    public static <T> ResponseEntity<ApiResponse<T>> error(HttpStatus status, String message, Throwable ex) {
        return error(status, message, ExceptionResponse.of(status, ex, null));
    }

    /**
     * Method-level exception translation used by every controller method's catch block.
     * Business errors keep their status, unknown errors become a 500. The exception is logged
     * once: with a stack trace if no service method logged it already. Any surrounding
     * transaction is marked for rollback because the exception does not propagate any further.
     */
    public static <T> ResponseEntity<ApiResponse<T>> fail(String method, Exception e) {
        markRollback();
        HttpStatus status = statusOf(e);
        String message = messageOf(status, method, e);
        boolean first = LoggedExceptions.markFirst(e, method);
        if (status.is5xxServerError()) {
            if (first) log.error("Unhandled error in {}: {}", method, e.toString(), e);
            else log.error("{} -> {} {} (origin {})", method, status.value(), e.toString(), LoggedExceptions.originOf(e));
        } else {
            log.warn("{} -> {} {}", method, status.value(), message);
        }
        return error(status, message, ExceptionResponse.of(status, e, method));
    }

    /** HTTP status for an exception thrown by application code. */
    public static HttpStatus statusOf(Throwable e) {
        if (e instanceof ApiException ae) return ae.getStatus();
        if (e instanceof ResponseStatusException rse) {
            HttpStatus s = HttpStatus.resolve(rse.getStatusCode().value());
            return s == null ? HttpStatus.INTERNAL_SERVER_ERROR : s;
        }
        if (e instanceof AccessDeniedException) return HttpStatus.FORBIDDEN;
        if (e instanceof IllegalArgumentException) return HttpStatus.BAD_REQUEST;
        return HttpStatus.INTERNAL_SERVER_ERROR;
    }

    private static String messageOf(HttpStatus status, String method, Throwable e) {
        if (e instanceof ResponseStatusException rse) return rse.getReason();
        if (e instanceof AccessDeniedException) return "You do not have permission for this action";
        if (status.is5xxServerError()) return "Unexpected error in " + method + ": " + e.getMessage();
        return e.getMessage();
    }

    private static <T> ApiResponse<T> build(boolean success, HttpStatus status, String message, T data, ExceptionResponse error) {
        return new ApiResponse<>(success, status.value(), message, data, error, currentPath(), Instant.now().toString());
    }
    private static String defaultMessage(HttpStatus status) {
        return switch (status) {
            case CREATED -> "Created successfully";
            case ACCEPTED -> "Request accepted";
            default -> status.isError() ? status.getReasonPhrase() : "Success";
        };
    }

    private static String currentPath() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            return attrs.getRequest().getRequestURI();
        }
        return null;
    }

    private static void markRollback() {
        try {
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            }
        } catch (RuntimeException ignored) {
            // No transaction bound to the aspect - nothing to roll back.
        }
    }
}
