package buildingblocks.core.event;

import com.github.f4b6a3.uuid.UuidCreator;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

public interface IEvent {
    // Per-instance metadata. WeakHashMap is not thread-safe on its own, and events are created on request threads
    // and read by the outbox processor thread, so the maps are synchronized.
    // Note: the AMQP message id comes from the outbox record (stable across retries), not from getEventId().
    Map<IEvent, UUID> EVENT_IDS = Collections.synchronizedMap(new WeakHashMap<>());
    Map<IEvent, LocalDateTime> EVENT_OCCURRED = Collections.synchronizedMap(new WeakHashMap<>());


    // Generate or retrieve the unique eventId for the instance
    default UUID getEventId() {
        return EVENT_IDS.computeIfAbsent(this, event -> UuidCreator.getTimeOrderedEpoch());
    }

    // Retrieve the unique occurredOn for the instance
    default LocalDateTime getOccurredOn() {
        return EVENT_OCCURRED.computeIfAbsent(this, event -> LocalDateTime.now());
    }

    default String getEventType() {
        return this.getClass().getTypeName();
    }
}
