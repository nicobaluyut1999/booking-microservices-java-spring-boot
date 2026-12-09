package buildingblocks.problemdetails;

import buildingblocks.core.exception.BadRequestException;
import buildingblocks.core.exception.ConflictException;
import buildingblocks.core.exception.InternalServerException;
import buildingblocks.core.exception.NotFoundException;
import buildingblocks.core.exception.ValidationException;
import io.grpc.Status;
import jakarta.persistence.OptimisticLockException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.web.context.request.ServletWebRequest;

import static org.assertj.core.api.Assertions.assertThat;

class CustomProblemDetailsHandlerTest {

    @Test
    void accessDeniedIsForbidden() {
        assertThat(CustomProblemDetailsHandler.resolve(new AccessDeniedException("Access Denied")).status())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void authenticationFailureIsUnauthorized() {
        assertThat(CustomProblemDetailsHandler.resolve(new InsufficientAuthenticationException("no token")).status())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void domainExceptionsKeepTheirMessageAndStatus() {
        assertThat(CustomProblemDetailsHandler.resolve(new ConflictException("Booking already exists")))
                .extracting(CustomProblemDetailsHandler.ExceptionDetails::status, CustomProblemDetailsHandler.ExceptionDetails::detail)
                .containsExactly(HttpStatus.CONFLICT, "Booking already exists");
        assertThat(CustomProblemDetailsHandler.resolve(new NotFoundException("Flight not found")).status())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(CustomProblemDetailsHandler.resolve(new ValidationException("Name is required")).status())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(CustomProblemDetailsHandler.resolve(new BadRequestException("bad")).status())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void concurrencyAndConstraintViolationsAreConflicts() {
        assertThat(CustomProblemDetailsHandler.resolve(new OptimisticLockException("stale")).status())
                .isEqualTo(HttpStatus.CONFLICT);
        CustomProblemDetailsHandler.ExceptionDetails constraint = CustomProblemDetailsHandler.resolve(
                new DataIntegrityViolationException("duplicate key value violates unique constraint \"ux_bookings\""));
        assertThat(constraint.status()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(constraint.detail()).doesNotContain("ux_bookings");
    }

    @Test
    void serverErrorsDoNotExposeInternalMessages() {
        CustomProblemDetailsHandler.ExceptionDetails unexpected = CustomProblemDetailsHandler.resolve(
                new IllegalStateException("connection to db-host:5432 refused"));
        assertThat(unexpected.status()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(unexpected.detail()).isEqualTo(CustomProblemDetailsHandler.GENERIC_SERVER_ERROR);

        CustomProblemDetailsHandler.ExceptionDetails internal = CustomProblemDetailsHandler.resolve(
                new InternalServerException("password=secret"));
        assertThat(internal.status()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(internal.detail()).doesNotContain("secret");
    }

    @ParameterizedTest
    @CsvSource({
            "NOT_FOUND, 404",
            "ALREADY_EXISTS, 409",
            "ABORTED, 409",
            "INVALID_ARGUMENT, 400",
            "UNAUTHENTICATED, 401",
            "PERMISSION_DENIED, 403",
            "UNAVAILABLE, 503",
            "DEADLINE_EXCEEDED, 503",
            "INTERNAL, 502",
            "UNKNOWN, 502"
    })
    void grpcStatusesMapToHttpStatuses(Status.Code code, int expectedStatus) {
        assertThat(CustomProblemDetailsHandler.resolve(Status.fromCode(code).withDescription("d").asRuntimeException())
                .status().value()).isEqualTo(expectedStatus);
    }

    @Test
    void grpcDescriptionIsOnlyForwardedForClientErrors() {
        assertThat(CustomProblemDetailsHandler.fromGrpcStatus(Status.NOT_FOUND.withDescription("Flight not found")).detail())
                .isEqualTo("Flight not found");
        assertThat(CustomProblemDetailsHandler.fromGrpcStatus(Status.INTERNAL.withDescription("NullPointerException at ...")).detail())
                .doesNotContain("NullPointerException");
    }

    @Test
    void exceptionTextIsOnlyIncludedWithTheDevProfile() {
        ServletWebRequest request = new ServletWebRequest(new MockHttpServletRequest());
        IllegalStateException ex = new IllegalStateException("internal detail");

        ResponseEntity<ProblemDetail> withoutDev = new CustomProblemDetailsHandler(new MockEnvironment())
                .handleAllExceptions(ex, request);
        MockEnvironment devEnvironment = new MockEnvironment();
        devEnvironment.setActiveProfiles("dev");
        ResponseEntity<ProblemDetail> withDev = new CustomProblemDetailsHandler(devEnvironment)
                .handleAllExceptions(ex, request);

        assertThat(withoutDev.getStatusCode().value()).isEqualTo(500);
        assertThat(withoutDev.getBody().getProperties()).doesNotContainKey("exception");
        assertThat(withoutDev.getBody().getDetail()).isEqualTo(CustomProblemDetailsHandler.GENERIC_SERVER_ERROR);
        assertThat(withDev.getBody().getProperties()).containsKey("exception");
    }
}
