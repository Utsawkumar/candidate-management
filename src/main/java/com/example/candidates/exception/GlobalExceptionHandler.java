package com.example.candidates.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final ProblemDetailWriter problemDetailWriter;

    public GlobalExceptionHandler(ProblemDetailWriter problemDetailWriter) {
        this.problemDetailWriter = problemDetailWriter;
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleNotFound(ResourceNotFoundException exception,
                                                        HttpServletRequest request) {
        return respond(HttpStatus.NOT_FOUND, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ProblemDetail> handleNoResource(NoResourceFoundException exception,
                                                          HttpServletRequest request) {
        return respond(HttpStatus.NOT_FOUND, "Resource not found.", request, Map.of());
    }

    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<ProblemDetail> handleBadRequest(BadRequestException exception,
                                                          HttpServletRequest request) {
        return respond(HttpStatus.BAD_REQUEST, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemDetail> handleTypeMismatch(MethodArgumentTypeMismatchException exception,
                                                            HttpServletRequest request) {
        String name = exception.getName();
        return respond(HttpStatus.BAD_REQUEST,
                "Invalid value for parameter '" + name + "'.", request,
                Map.of(name, "Invalid parameter format or value."));
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ProblemDetail> handleMissingParam(MissingServletRequestParameterException exception,
                                                            HttpServletRequest request) {
        return respond(HttpStatus.BAD_REQUEST,
                "Missing required parameter '" + exception.getParameterName() + "'.",
                request, Map.of(exception.getParameterName(), "Parameter is required."));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleUnreadableBody(HttpMessageNotReadableException exception,
                                                              HttpServletRequest request) {
        return respond(HttpStatus.BAD_REQUEST, "Malformed or unreadable JSON request body.",
                request, Map.of());
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraintViolation(ConstraintViolationException exception,
                                                                   HttpServletRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (ConstraintViolation<?> violation : exception.getConstraintViolations()) {
            String path = violation.getPropertyPath().toString();
            int dotIndex = path.lastIndexOf('.');
            String field = dotIndex >= 0 ? path.substring(dotIndex + 1) : path;
            errors.putIfAbsent(field, violation.getMessage());
        }
        return respond(HttpStatus.BAD_REQUEST, "Request parameter validation failed.", request, errors);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException exception,
                                                          HttpServletRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        exception.getBindingResult().getFieldErrors().forEach(error ->
                errors.putIfAbsent(error.getField(), error.getDefaultMessage()));
        return respond(HttpStatus.BAD_REQUEST, "Request validation failed.", request, errors);
    }

    @ExceptionHandler({
            ConflictException.class,
            ObjectOptimisticLockingFailureException.class,
            DataIntegrityViolationException.class
    })
    public ResponseEntity<ProblemDetail> handleConflict(Exception exception,
                                                        HttpServletRequest request) {
        String message = switch (exception) {
            case ConflictException conflict -> conflict.getMessage();
            case ObjectOptimisticLockingFailureException ignored ->
                    "This candidate was modified by another request. Reload it and try again.";
            default -> "The request conflicts with existing data.";
        };
        return respond(HttpStatus.CONFLICT, message, request, Map.of());
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleMethodNotAllowed(HttpRequestMethodNotSupportedException exception,
                                                                HttpServletRequest request) {
        return respond(HttpStatus.METHOD_NOT_ALLOWED, "HTTP method is not supported for this endpoint.",
                request, Map.of());
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleUnsupportedMediaType(HttpMediaTypeNotSupportedException exception,
                                                                    HttpServletRequest request) {
        return respond(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported Content-Type.",
                request, Map.of());
    }

    @ExceptionHandler({MaxUploadSizeExceededException.class, PayloadTooLargeException.class})
    public ResponseEntity<ProblemDetail> handlePayloadTooLarge(Exception exception,
                                                               HttpServletRequest request) {
        return respond(HttpStatus.PAYLOAD_TOO_LARGE, "Request payload exceeds the allowed size limit.",
                request, Map.of());
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleAccessDenied(AccessDeniedException exception,
                                                            HttpServletRequest request) {
        return respond(HttpStatus.FORBIDDEN, "You do not have permission to perform this action.",
                request, Map.of());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception exception,
                                                          HttpServletRequest request) {
        log.error("Unhandled API exception for method={} path={}",
                request.getMethod(), request.getRequestURI(), exception);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR,
                "An unexpected error occurred.", request, Map.of());
    }

    private ResponseEntity<ProblemDetail> respond(HttpStatus status, String detail,
                                                  HttpServletRequest request,
                                                  Map<String, String> validationErrors) {
        ProblemDetail problem = problemDetailWriter.build(status, detail, request, validationErrors);
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }
}
