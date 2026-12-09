package buildingblocks.grpc;

import buildingblocks.core.exception.BadRequestException;
import buildingblocks.core.exception.ConflictException;
import buildingblocks.core.exception.NotFoundException;
import io.grpc.Status;
import jakarta.persistence.OptimisticLockException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class GrpcExceptionAdviceTest {

    private final GrpcExceptionAdvice advice = new GrpcExceptionAdvice();

    @Test
    void notFoundKeepsTheDomainMessage() {
        Status status = advice.handleNotFound(new NotFoundException("Flight not found"));

        assertThat(status.getCode()).isEqualTo(Status.Code.NOT_FOUND);
        assertThat(status.getDescription()).isEqualTo("Flight not found");
    }

    @Test
    void conflictBecomesAlreadyExists() {
        assertThat(advice.handleConflict(new ConflictException("Seat already reserved")).getCode())
                .isEqualTo(Status.Code.ALREADY_EXISTS);
    }

    @Test
    void badRequestBecomesInvalidArgument() {
        assertThat(advice.handleBadRequest(new BadRequestException("bad")).getCode())
                .isEqualTo(Status.Code.INVALID_ARGUMENT);
        assertThat(advice.handleBadRequest(new IllegalArgumentException("bad")).getCode())
                .isEqualTo(Status.Code.INVALID_ARGUMENT);
    }

    @Test
    void concurrencyConflictBecomesAborted() {
        assertThat(advice.handleConcurrencyConflict(new OptimisticLockException()).getCode())
                .isEqualTo(Status.Code.ABORTED);
    }

    @Test
    void unexpectedErrorsHideTheirMessage() {
        Status status = advice.handleUnexpected(new IllegalStateException("jdbc:postgresql://db:5432"));

        assertThat(status.getCode()).isEqualTo(Status.Code.INTERNAL);
        assertThat(status.getDescription()).doesNotContain("postgresql");
    }
}
