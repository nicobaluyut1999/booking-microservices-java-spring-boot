package buildingblocks.outboxprocessor;

import buildingblocks.core.event.IntegrationEvent;
import buildingblocks.core.event.InternalCommand;

import java.util.UUID;

public interface PersistMessageProcessor {

    /** Stores an integration event in the outbox, in the caller's transaction. */
    <T extends IntegrationEvent> void publishMessage(T message);

    /** Stores an internal command (e.g. a read-model projection), in the caller's transaction. */
    <T extends InternalCommand> void addInternalMessage(T message);

    /**
     * Stores a received broker message in the inbox under its broker message id, in the caller's transaction.
     * The id is the primary key, so two concurrent deliveries of the same message cannot both be stored.
     */
    PersistMessageEntity addReceivedMessage(UUID messageId, String messageType, byte[] body);

    /** Whether a message with this broker message id has already been received. */
    boolean inboxMessageExists(UUID messageId);

    /** Processes one pending message of the given delivery type in the caller's transaction. */
    void process(UUID messageId, MessageDeliveryType deliveryType);

    /**
     * Publishes pending outbox messages and executes pending internal commands, oldest first. Each message is processed
     * in its own transaction; a failing message is rescheduled with backoff and does not block the others.
     */
    void processAll();

    boolean messageIsPublished(Class<?> messageType);

    boolean messageIsDelivered(Class<?> messageType);
}
