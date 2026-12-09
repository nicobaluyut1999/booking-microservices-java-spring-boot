package buildingblocks.mediator.behaviors;

import buildingblocks.core.event.DomainEvent;
import buildingblocks.core.event.EventDispatcher;
import buildingblocks.mediator.abstractions.requests.IPipelineBehavior;
import buildingblocks.mediator.abstractions.requests.IRequest;
import buildingblocks.mediator.abstractions.requests.RequestHandlerDelegate;
import org.slf4j.Logger;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * Runs the request handler in a database transaction and, before committing, hands the domain events raised on the
 * current thread to the {@link EventDispatcher}, which stores them as outbox records in the same transaction.
 *
 * <p>Either the state change and its outbox records are committed together, or neither is. The thread's domain-event
 * context is always cleared, whether the handler succeeds or fails, so events never leak into another request.
 */
public class TransactionPipelineBehavior<TRequest extends IRequest<TResponse>, TResponse>
        implements IPipelineBehavior<TRequest, TResponse> {

    private final TransactionTemplate transactionTemplate;
    private final Logger logger;
    private final EventDispatcher eventDispatcher;

    public TransactionPipelineBehavior(
            PlatformTransactionManager platformTransactionManager, Logger logger, EventDispatcher eventDispatcher) {
        this.transactionTemplate = new TransactionTemplate(platformTransactionManager);
        this.logger = logger;
        this.eventDispatcher = eventDispatcher;
    }

    @Override
    public TResponse handle(TRequest request, RequestHandlerDelegate<TResponse> next) {
        try {
            return transactionTemplate.execute(status -> {
                TResponse response = next.handle();

                List<DomainEvent> domainEvents = eventDispatcher.getDomainEvents();
                if (!domainEvents.isEmpty()) {
                    eventDispatcher.send(domainEvents, request.getClass());
                    logger.debug(
                            "Stored {} domain event(s) raised by {} in the persist message store.",
                            domainEvents.size(),
                            request.getClass().getSimpleName());
                }
                return response;
            });
        } catch (RuntimeException ex) {
            // TransactionTemplate has already rolled back; the outbox records were part of that transaction.
            logger.error("Transaction for {} was rolled back.", request.getClass().getSimpleName(), ex);
            throw ex;
        } finally {
            eventDispatcher.clearDomainEvents();
        }
    }
}
