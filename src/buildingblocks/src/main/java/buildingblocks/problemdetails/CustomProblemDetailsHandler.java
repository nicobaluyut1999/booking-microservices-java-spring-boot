package buildingblocks.problemdetails;

import buildingblocks.core.exception.BadRequestException;
import buildingblocks.core.exception.ConflictException;
import buildingblocks.core.exception.CustomException;
import buildingblocks.core.exception.NotFoundException;
import buildingblocks.core.exception.ValidationException;
import buildingblocks.utils.jsonconverter.JsonConverterUtils;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import jakarta.persistence.OptimisticLockException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.time.Instant;
import java.util.Arrays;

/**
 * Translates exceptions into RFC 7807 problem details.
 *
 * <p>Client errors (4xx) carry the exception message, which is written for the caller. Server errors (5xx) carry a
 * generic message so that internal details (SQL, stack frames, hostnames) never reach the client; with the {@code dev}
 * profile active the exception text is added under {@code exception} to help local debugging.
 *
 * <p>Spring MVC's own exceptions (malformed JSON, unsupported media type, ...) are handled by
 * {@link ResponseEntityExceptionHandler}, whose more specific handlers take precedence over the catch-all below.
 */
@RestControllerAdvice
public class CustomProblemDetailsHandler extends ResponseEntityExceptionHandler {

    static final String GENERIC_SERVER_ERROR = "An unexpected error occurred. Use the traceId to find the details in the logs.";

    private final Environment environment;
    private final Logger logger = LoggerFactory.getLogger(CustomProblemDetailsHandler.class);

    public CustomProblemDetailsHandler(Environment environment) {
        this.environment = environment;
    }

    record ExceptionDetails(String detail, String title, HttpStatus status) {
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleAllExceptions(Exception ex, WebRequest request) {
        ExceptionDetails details = resolve(ex);

        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(details.status(), details.detail());
        problemDetail.setType(URI.create("https://problems/" + details.title().toLowerCase()));
        problemDetail.setTitle(details.title());
        problemDetail.setProperty("timestamp", Instant.now());

        if (isDevelopment()) {
            problemDetail.setProperty("exception", ex.toString());
        }

        if (details.status().is5xxServerError()) {
            logger.atError()
                    .setCause(ex)
                    .addKeyValue("details", JsonConverterUtils.serializeObject(details))
                    .log("An error occurred while processing the request.");
        } else {
            logger.atWarn()
                    .addKeyValue("details", JsonConverterUtils.serializeObject(details))
                    .log("The request was rejected: {}", ex.toString());
        }

        return ResponseEntity.status(problemDetail.getStatus()).body(problemDetail);
    }

    static ExceptionDetails resolve(Exception ex) {
        return switch (ex) {
            case AccessDeniedException e -> new ExceptionDetails(
                    "You do not have permission to perform this operation.", e.getClass().getSimpleName(), HttpStatus.FORBIDDEN);
            case AuthenticationException e -> new ExceptionDetails(
                    e.getMessage(), e.getClass().getSimpleName(), HttpStatus.UNAUTHORIZED);
            case ConflictException e -> new ExceptionDetails(
                    e.getMessage(), e.getClass().getSimpleName(), HttpStatus.CONFLICT);
            case ValidationException e -> new ExceptionDetails(
                    e.getMessage(), e.getClass().getSimpleName(), HttpStatus.BAD_REQUEST);
            case BadRequestException e -> new ExceptionDetails(
                    e.getMessage(), e.getClass().getSimpleName(), HttpStatus.BAD_REQUEST);
            case NotFoundException e -> new ExceptionDetails(
                    e.getMessage(), e.getClass().getSimpleName(), HttpStatus.NOT_FOUND);
            case CustomException e -> e.getStatusCode().is5xxServerError()
                    ? new ExceptionDetails(GENERIC_SERVER_ERROR, e.getClass().getSimpleName(), e.getStatusCode())
                    : new ExceptionDetails(e.getMessage(), e.getClass().getSimpleName(), e.getStatusCode());
            case OptimisticLockException e -> concurrentModification(e);
            case OptimisticLockingFailureException e -> concurrentModification(e);
            case DataIntegrityViolationException e -> new ExceptionDetails(
                    "The request conflicts with existing data.", "DataIntegrityViolationException", HttpStatus.CONFLICT);
            case StatusRuntimeException e -> fromGrpcStatus(e.getStatus());
            default -> new ExceptionDetails(GENERIC_SERVER_ERROR, "InternalServerError", HttpStatus.INTERNAL_SERVER_ERROR);
        };
    }

    private static ExceptionDetails concurrentModification(Exception e) {
        return new ExceptionDetails(
                "The resource was modified by another request. Reload it and try again.",
                "ConcurrencyConflict",
                HttpStatus.CONFLICT);
    }

    /**
     * Maps the status of a failed downstream gRPC call. The flight and passenger services describe domain errors in the
     * status description (see {@code GrpcExceptionAdvice}), so it is passed on for 4xx results.
     */
    static ExceptionDetails fromGrpcStatus(Status status) {
        HttpStatus httpStatus = switch (status.getCode()) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case ALREADY_EXISTS, ABORTED, FAILED_PRECONDITION -> HttpStatus.CONFLICT;
            case INVALID_ARGUMENT, OUT_OF_RANGE -> HttpStatus.BAD_REQUEST;
            case UNAUTHENTICATED -> HttpStatus.UNAUTHORIZED;
            case PERMISSION_DENIED -> HttpStatus.FORBIDDEN;
            case UNAVAILABLE, DEADLINE_EXCEEDED, RESOURCE_EXHAUSTED -> HttpStatus.SERVICE_UNAVAILABLE;
            default -> HttpStatus.BAD_GATEWAY;
        };

        String detail = httpStatus.is4xxClientError() && status.getDescription() != null
                ? status.getDescription()
                : "A call to a downstream service failed with status " + status.getCode() + ".";

        return new ExceptionDetails(detail, "GrpcException", httpStatus);
    }

    private boolean isDevelopment() {
        return Arrays.stream(environment.getActiveProfiles())
                .anyMatch(profile -> "dev".equalsIgnoreCase(profile) || "development".equalsIgnoreCase(profile));
    }
}
