package buildingblocks.core.event;

import buildingblocks.core.model.AggregateRoot;

import java.util.ArrayList;
import java.util.List;

/**
 * Tracks, per thread, the aggregates that raised domain events while the current request is being handled.
 *
 * <p>The mediator runs a command handler synchronously on the caller's thread, inside
 * {@code TransactionPipelineBehavior}. Binding the tracking to the thread keeps concurrent requests isolated: events
 * raised while handling one request are never seen, dispatched or cleared by another request. The behavior must call
 * {@link #clear()} when it finishes so that pooled threads do not carry state into the next request.
 */
public final class DomainEventsContext {

    private static final ThreadLocal<List<AggregateRoot<?>>> AGGREGATES = ThreadLocal.withInitial(ArrayList::new);

    private DomainEventsContext() {
    }

    /**
     * Registers an aggregate that raised a domain event on the current thread. Registering the same instance twice is a no-op.
     */
    public static void register(AggregateRoot<?> aggregate) {
        List<AggregateRoot<?>> aggregates = AGGREGATES.get();
        for (AggregateRoot<?> tracked : aggregates) {
            // identity, not equals(): two aggregate instances with the same id are still two sources of events
            if (tracked == aggregate) {
                return;
            }
        }
        aggregates.add(aggregate);
    }

    /**
     * Returns the domain events raised on the current thread, in the order the aggregates were first registered.
     */
    public static List<DomainEvent> getDomainEvents() {
        List<DomainEvent> events = new ArrayList<>();
        for (AggregateRoot<?> aggregate : AGGREGATES.get()) {
            events.addAll(aggregate.getDomainEvents());
        }
        return List.copyOf(events);
    }

    /**
     * Clears the events of every tracked aggregate and stops tracking them on the current thread.
     */
    public static void clear() {
        for (AggregateRoot<?> aggregate : AGGREGATES.get()) {
            aggregate.clearDomainEvents();
        }
        AGGREGATES.remove();
    }
}
