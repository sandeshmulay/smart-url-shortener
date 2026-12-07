package com.linksnap.linksnap.exception;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Comparator;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns every error into an RFC 9457 {@code application/problem+json} response whose
 * {@code instance} is the request path.
 *
 * <p>Spring MVC exceptions (malformed JSON, unsupported media type, wrong method,
 * unknown path, ...) are handled by {@link ResponseEntityExceptionHandler}. Validation
 * failures add an {@code errors} array of {@code {field, message}} objects.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    static final String VALIDATION_FAILED = "Request validation failed";

    /** One invalid request field. */
    public record FieldError(String field, String message) {
    }

    @ExceptionHandler(ShortUrlNotFoundException.class)
    ProblemDetail handleNotFound(ShortUrlNotFoundException ex, HttpServletRequest request) {
        return problem(HttpStatus.NOT_FOUND, ex.getMessage(), request);
    }

    @ExceptionHandler(ShortUrlExpiredException.class)
    ProblemDetail handleExpired(ShortUrlExpiredException ex, HttpServletRequest request) {
        return problem(HttpStatus.GONE, ex.getMessage(), request);
    }

    @ExceptionHandler(ManagementTokenRequiredException.class)
    ProblemDetail handleTokenRequired(ManagementTokenRequiredException ex, HttpServletRequest request) {
        return problem(HttpStatus.UNAUTHORIZED, ex.getMessage(), request);
    }

    @ExceptionHandler(ManagementTokenRejectedException.class)
    ProblemDetail handleTokenRejected(ManagementTokenRejectedException ex, HttpServletRequest request) {
        return problem(HttpStatus.FORBIDDEN, ex.getMessage(), request);
    }

    @ExceptionHandler(RateLimitExceededException.class)
    ResponseEntity<ProblemDetail> handleRateLimited(RateLimitExceededException ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, Long.toString(ex.getRetryAfterSeconds()))
                .body(problem(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage(), request));
    }

    @ExceptionHandler(CustomAliasTakenException.class)
    ProblemDetail handleAliasTaken(CustomAliasTakenException ex, HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, ex.getMessage(), request);
    }

    /** Field rules checked by the service (URL, alias, ...): same shape as bean validation. */
    @ExceptionHandler(InvalidFieldException.class)
    ProblemDetail handleInvalidField(InvalidFieldException ex, HttpServletRequest request) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, VALIDATION_FAILED, request);
        problem.setProperty("errors", List.of(new FieldError(ex.getField(), ex.getMessage())));
        return problem;
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {

        List<FieldError> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> new FieldError(error.getField(), error.getDefaultMessage()))
                .sorted(Comparator.comparing(FieldError::field).thenComparing(FieldError::message))
                .toList();

        ProblemDetail problem = ex.getBody();
        problem.setDetail(VALIDATION_FAILED);
        problem.setProperty("errors", errors);

        return handleExceptionInternal(ex, problem, headers, status, request);
    }

    /**
     * Last resort: log the full error server-side, but never leak internals to the client.
     */
    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("Unhandled exception for {} {}", request.getMethod(), request.getRequestURI(), ex);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred", request);
    }

    /**
     * Adds {@code instance} to the problem details produced by the Spring MVC handlers
     * inherited from {@link ResponseEntityExceptionHandler}.
     */
    @Override
    protected ResponseEntity<Object> createResponseEntity(
            @Nullable Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {

        if (body instanceof ProblemDetail problem
                && problem.getInstance() == null
                && request instanceof ServletWebRequest servletRequest) {
            problem.setInstance(toUri(servletRequest.getRequest().getRequestURI()));
        }
        return super.createResponseEntity(body, headers, statusCode, request);
    }

    private static ProblemDetail problem(HttpStatus status, String detail, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setInstance(toUri(request.getRequestURI()));
        return problem;
    }

    /** The request path as a URI, or null if it cannot be parsed (never fail while reporting an error). */
    private static @Nullable URI toUri(String requestUri) {
        try {
            return URI.create(requestUri);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
