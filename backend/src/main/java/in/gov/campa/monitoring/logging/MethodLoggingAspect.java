package in.gov.campa.monitoring.logging;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;
import org.springframework.web.server.ResponseStatusException;

import in.gov.campa.monitoring.exception.ApiException;

/**
 * Method level logging and exception handling for every Spring bean of the application layers
 * (controllers, services, service implementations and scheduled jobs).
 *
 * <ul>
 * <li>DEBUG on entry with sanitised arguments and on exit with the result summary and duration.</li>
 * <li>WARN when a method is slower than {@code app.logging.slow-method-ms}.</li>
 * <li>Exceptions are caught per method, logged once where they first surface (business errors as
 * WARN without stack trace, unexpected errors as ERROR with stack trace) and rethrown unchanged so
 * transactions roll back and the controller layer can build the common error response.</li>
 * </ul>
 */
@Aspect
@Component
public class MethodLoggingAspect {

    private final ConcurrentMap<Class<?>, Logger> loggers = new ConcurrentHashMap<>();
    private final long slowMethodMs;

    public MethodLoggingAspect(@Value("${app.logging.slow-method-ms:2000}") long slowMethodMs) {
        this.slowMethodMs = slowMethodMs;
    }

    @Pointcut("within(in.gov.campa.monitoring.controller..*)"
            + " || within(in.gov.campa.monitoring.service..*)"
            + " || within(in.gov.campa.monitoring.serviceImpl..*)")
    public void applicationLayers() {
    }

    @Pointcut("within(in.gov.campa.monitoring..*)"
            + " && @annotation(org.springframework.scheduling.annotation.Scheduled)")
    public void scheduledJobs() {
    }

    @Around("applicationLayers() || scheduledJobs()")
    public Object around(ProceedingJoinPoint pjp) throws Throwable {
        Class<?> type = ClassUtils.getUserClass(pjp.getTarget() != null ? pjp.getTarget().getClass() : pjp.getSignature().getDeclaringType());
        Logger log = loggers.computeIfAbsent(type, LoggerFactory::getLogger);
        String method = type.getSimpleName() + "." + pjp.getSignature().getName();
        bindUser();

        if (log.isDebugEnabled()) {
            String[] names = pjp.getSignature() instanceof MethodSignature ms ? ms.getParameterNames() : null;
            log.debug(">> {}({})", method, LogSanitizer.args(names, pjp.getArgs()));
        }
        long start = System.nanoTime();
        try {
            Object result = pjp.proceed();
            long ms = (System.nanoTime() - start) / 1_000_000;
            if (ms >= slowMethodMs) {
                log.warn("<< {} slow: {} ms", method, ms);
            } else if (log.isDebugEnabled()) {
                log.debug("<< {} = {} ({} ms)", method, LogSanitizer.result(result), ms);
            }
            return result;
        } catch (Throwable ex) {
            long ms = (System.nanoTime() - start) / 1_000_000;
            handle(log, method, ex, ms);
            throw ex;
        }
    }

    private void handle(Logger log, String method, Throwable ex, long ms) {
        if (!LoggedExceptions.markFirst(ex, method)) {
            if (log.isDebugEnabled()) {
                log.debug("<< {} propagating {} from {} ({} ms)", method, ex.getClass().getSimpleName(),
                        LoggedExceptions.originOf(ex), ms);
            }
            return;
        }
        if (isBusiness(ex)) {
            log.warn("<< {} failed ({} ms): {} - {}", method, ms, ex.getClass().getSimpleName(), ex.getMessage());
        } else {
            log.error("<< {} failed ({} ms): {} - {}", method, ms, ex.getClass().getSimpleName(), ex.getMessage(), ex);
        }
    }

    /** Expected outcomes (validation, not found, permission) that do not need a stack trace. */
    static boolean isBusiness(Throwable ex) {
        return ex instanceof ApiException
                || ex instanceof IllegalArgumentException
                || ex instanceof AccessDeniedException
                || ex instanceof ResponseStatusException rse && rse.getStatusCode().is4xxClientError();
    }

    private static void bindUser() {
        // Only inside an HTTP request: the filter clears the MDC at the end, pooled job threads are never tagged.
        if (MDC.get(RequestTraceFilter.TRACE_ID) == null || MDC.get(RequestTraceFilter.USER) != null) return;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
            MDC.put(RequestTraceFilter.USER, auth.getName());
        }
    }
}
