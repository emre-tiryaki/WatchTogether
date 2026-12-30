package com.watchtogether.web;

import com.watchtogether.error.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.time.Instant;

/** Turns every exception into an {@link ApiError}. The base class maps Spring MVC's own exceptions. */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler
    public ResponseEntity<Object> handleApi(ApiException ex, WebRequest request) {
        return error(ex.getStatus(), ex.getMessage(), new HttpHeaders(), request);
    }

    /** A concurrent request won the race, e.g. two registrations with one name. */
    @ExceptionHandler
    public ResponseEntity<Object> handleDataIntegrity(DataIntegrityViolationException ex, WebRequest request) {
        log.warn("Data integrity violation", ex);
        return error(HttpStatus.CONFLICT, "The request conflicts with existing data", new HttpHeaders(), request);
    }

    @ExceptionHandler
    public ResponseEntity<Object> handleAuthentication(AuthenticationException ex, WebRequest request) {
        if (ex instanceof AuthenticationServiceException) {
            log.error("Authentication could not be processed", ex);
        }
        return error(HttpStatus.UNAUTHORIZED, "Authentication failed", new HttpHeaders(), request);
    }

    @ExceptionHandler
    public ResponseEntity<Object> handleAccessDenied(AccessDeniedException ex, WebRequest request) {
        return error(HttpStatus.FORBIDDEN, "Access denied", new HttpHeaders(), request);
    }

    @ExceptionHandler
    public ResponseEntity<Object> handleUnexpected(Exception ex, WebRequest request) {
        return handleExceptionInternal(ex, null, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode status, WebRequest request) {
        if (status.is5xxServerError()) {
            log.error("Unexpected error", ex);
        }
        return super.handleExceptionInternal(ex, body, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers, HttpStatusCode status,
                                                          WebRequest request) {
        String message = status.is4xxClientError() && body instanceof ProblemDetail problem
                ? problem.getDetail() : "Unexpected error";
        return error(HttpStatus.valueOf(status.value()), message, headers, request);
    }

    private static ResponseEntity<Object> error(HttpStatus status, String message, HttpHeaders headers,
                                                WebRequest request) {
        String path = ((ServletWebRequest) request).getRequest().getRequestURI();
        // Fixed content type: the error must be readable even when the client did not ask for JSON.
        return ResponseEntity.status(status).headers(headers).contentType(MediaType.APPLICATION_JSON)
                .body(new ApiError(status.value(), status.getReasonPhrase(), message, path, Instant.now()));
    }
}
