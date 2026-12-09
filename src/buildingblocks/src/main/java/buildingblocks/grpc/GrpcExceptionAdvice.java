package buildingblocks.grpc;

import buildingblocks.core.exception.BadRequestException;
import buildingblocks.core.exception.ConflictException;
import buildingblocks.core.exception.NotFoundException;
import io.grpc.Status;
import jakarta.persistence.OptimisticLockException;
import net.devh.boot.grpc.server.advice.GrpcAdvice;
import net.devh.boot.grpc.server.advice.GrpcExceptionHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;

/**
 * Maps exceptions thrown by gRPC service implementations to gRPC status codes.
 *
 * <p>Without this advice every exception reaches the client as {@code UNKNOWN}, and the caller cannot tell "flight not
 * found" from a crash. Domain messages are put in the status description; unexpected errors get a generic description.
 * The booking service maps these codes to HTTP statuses in {@code CustomProblemDetailsHandler}.
 */
@GrpcAdvice
public class GrpcExceptionAdvice {

    private static final Logger logger = LoggerFactory.getLogger(GrpcExceptionAdvice.class);

    @GrpcExceptionHandler(NotFoundException.class)
    public Status handleNotFound(NotFoundException ex) {
        return Status.NOT_FOUND.withDescription(ex.getMessage()).withCause(ex);
    }

    @GrpcExceptionHandler(ConflictException.class)
    public Status handleConflict(ConflictException ex) {
        return Status.ALREADY_EXISTS.withDescription(ex.getMessage()).withCause(ex);
    }

    @GrpcExceptionHandler({BadRequestException.class, IllegalArgumentException.class})
    public Status handleBadRequest(RuntimeException ex) {
        return Status.INVALID_ARGUMENT.withDescription(ex.getMessage()).withCause(ex);
    }

    @GrpcExceptionHandler({OptimisticLockException.class, OptimisticLockingFailureException.class})
    public Status handleConcurrencyConflict(RuntimeException ex) {
        return Status.ABORTED
                .withDescription("The resource was modified by a concurrent request. Retry the operation.")
                .withCause(ex);
    }

    @GrpcExceptionHandler(Exception.class)
    public Status handleUnexpected(Exception ex) {
        logger.error("Unhandled exception in gRPC call.", ex);
        return Status.INTERNAL.withDescription("Internal error.").withCause(ex);
    }
}
