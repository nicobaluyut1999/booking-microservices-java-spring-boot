package buildingblocks.core.event;

import buildingblocks.outboxprocessor.PersistMessageProcessor;

import java.util.List;
import java.util.Objects;

/**
 * Turns the domain events raised while handling a request into outbox records, inside the caller's transaction:
 * <ul>
 *   <li>an {@link IntegrationEvent} per domain event, published to RabbitMQ later by the outbox processor;</li>
 *   <li>an {@link InternalCommand} per domain event when the request itself is an {@link InternalCommand}, executed
 *       later by the outbox processor (typically to update the MongoDB read model).</li>
 * </ul>
 * Domain events are collected from the {@link DomainEventsContext} of the current thread.
 */
public class EventDispatcherImpl implements EventDispatcher {

    private final EventMapper eventMapper;
    private final PersistMessageProcessor persistMessageProcessor;

    public EventDispatcherImpl(EventMapper eventMapper, PersistMessageProcessor persistMessageProcessor) {
        this.eventMapper = eventMapper;
        this.persistMessageProcessor = persistMessageProcessor;
    }

    @Override
    public <T extends DomainEvent> void send(List<T> domainEvents, Class<?> eventType) {
        domainEvents.stream()
                .map(eventMapper::MapToIntegrationEvent)
                .filter(Objects::nonNull) // a domain event does not have to be published to other services
                .forEach(persistMessageProcessor::publishMessage);

        if (InternalCommand.class.isAssignableFrom(eventType)) {
            domainEvents.stream()
                    .map(eventMapper::MapToInternalCommand)
                    .filter(Objects::nonNull)
                    .forEach(persistMessageProcessor::addInternalMessage);
        }
    }

    @Override
    public List<DomainEvent> getDomainEvents() {
        return DomainEventsContext.getDomainEvents();
    }

    @Override
    public void clearDomainEvents() {
        DomainEventsContext.clear();
    }
}
