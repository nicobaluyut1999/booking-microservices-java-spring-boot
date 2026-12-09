package buildingblocks.core.model;

import buildingblocks.core.event.DomainEvent;
import buildingblocks.core.event.DomainEventsContext;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Base class for DDD aggregate roots.
 *
 * <p>Domain events are held per aggregate instance. When an event is raised, the aggregate also registers itself with
 * the {@link DomainEventsContext} of the current thread, so the mediator's transaction behavior can collect every event
 * raised while handling one request without knowing which aggregates were involved.
 */
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Getter
public abstract class AggregateRoot<T> extends BaseEntity<T> {

    protected T id;

    // Not part of the aggregate's identity or state; excluded from equals/hashCode.
    @EqualsAndHashCode.Exclude
    private final transient List<DomainEvent> domainEvents = new ArrayList<>();

    public List<DomainEvent> getDomainEvents() {
        return Collections.unmodifiableList(domainEvents);
    }

    public void addDomainEvent(DomainEvent domainEvent) {
        domainEvents.add(domainEvent);
        DomainEventsContext.register(this);
    }

    public void clearDomainEvents() {
        domainEvents.clear();
    }
}
