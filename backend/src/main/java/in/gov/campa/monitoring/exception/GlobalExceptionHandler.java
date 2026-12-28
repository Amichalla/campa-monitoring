package in.gov.campa.monitoring.exception;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import in.gov.campa.monitoring.dto.ApiResponse;
import in.gov.campa.monitoring.logging.LoggedExceptions;

/**
 * Safety net for errors raised outside a controller method body (request binding, bean
 * validation, method security, unknown routes). Errors inside a method are already handled
 * at method level through {@link ApiResponse#fail}. Both produce the same {@link ApiResponse}
 * with an {@link ExceptionResponse} as its {@code error} field.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiResponse<Void>> api(ApiException e) {
        return respond(e.getStatus(), e.getMessage(), e, null);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> denied(AccessDeniedException e) {
        return respond(HttpStatus.FORBIDDEN, "You do not have permission for this action", e, null);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> invalid(MethodArgumentNotValidException e) {
        List<String> errors = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + ": " + f.getDefaultMessage())
                .toList();
        return respond(HttpStatus.BAD_REQUEST, String.join("; ", errors), e, errors);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiResponse<Void>> invalidParams(HandlerMethodValidationException e) {
        List<String> errors = e.getAllErrors().stream().map(err -> err.getDefaultMessage()).toList();
        return respond(HttpStatus.BAD_REQUEST, String.join("; ", errors), e, errors);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> illegal(IllegalArgumentException e) {
        return respond(HttpStatus.BAD_REQUEST, e.getMessage(), e, null);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> notFound(NoResourceFoundException e) {
        return respond(HttpStatus.NOT_FOUND, "Not found: /" + e.getResourcePath(), e, null);
    }

    @ExceptionHandler({ MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class,
            MissingServletRequestPartException.class, HttpMessageNotReadableException.class })
    public ResponseEntity<ApiResponse<Void>> badParam(Exception e) {
        return respond(HttpStatus.BAD_REQUEST, e.getMessage(), e, null);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> method(HttpRequestMethodNotSupportedException e) {
        return respond(HttpStatus.METHOD_NOT_ALLOWED, e.getMessage(), e, null);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> mediaType(HttpMediaTypeNotSupportedException e) {
        return respond(HttpStatus.UNSUPPORTED_MEDIA_TYPE, e.getMessage(), e, null);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Void>> tooLarge(MaxUploadSizeExceededException e) {
        return respond(HttpStatus.PAYLOAD_TOO_LARGE, "File is larger than the allowed upload size", e, null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> other(Exception e) {
        String method = currentHandler();
        return respond(HttpStatus.INTERNAL_SERVER_ERROR,
                "Unexpected error" + (method == null ? "" : " in " + method) + ": " + e.getMessage(), e, null);
    }

    private ResponseEntity<ApiResponse<Void>> respond(HttpStatus status, String message, Exception e,
            List<String> details) {
        String method = currentHandler();
        boolean first = method == null ? !LoggedExceptions.isLogged(e) : LoggedExceptions.markFirst(e, method);
        if (status.is5xxServerError()) {
            if (first) log.error("Unhandled error in {}: {}", method, e.toString(), e);
            else log.error("{} -> {} {}", method, status.value(), e.toString());
        } else {
            log.warn("{} -> {} {}", method == null ? "request" : method, status.value(), message);
        }
        return ApiResponse.error(status, message, ExceptionResponse.of(status, e, method, details));
    }

    /** Controller method that was selected for the current request, if any ("Class.method"). */
    private static String currentHandler() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs
                && attrs.getRequest().getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE) instanceof HandlerMethod hm) {
            return hm.getBeanType().getSimpleName() + "." + hm.getMethod().getName();
        }
        return null;
    }
}