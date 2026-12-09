package buildingblocks.outboxprocessor;

import buildingblocks.core.event.IntegrationEvent;
import buildingblocks.core.event.InternalCommand;
import buildingblocks.mediator.abstractions.IMediator;
import buildingblocks.mediator.abstractions.commands.ICommand;
import buildingblocks.rabbitmq.RabbitmqTopology;
import buildingblocks.utils.jsonconverter.JsonConverterUtils;
import buildingblocks.utils.reflection.ReflectionUtils;
import com.github.f4b6a3.uuid.UuidCreator;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.slf4j.Logger;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Transactional outbox, internal-command queue and inbox backed by the {@code persist_messages} table.
 *
 * <p>Delivery guarantees:
 * <ul>
 *   <li><b>Outbox: at least once.</b> A message is marked {@code Processed} only after RabbitMQ confirmed it
 *       (publisher confirms). If the process dies between the confirm and the status update, the message is published
 *       again; consumers deduplicate by the AMQP {@code messageId}, which is the outbox row id and therefore identical
 *       on every attempt.</li>
 *   <li><b>Concurrency:</b> each pending message is locked with {@code SELECT ... FOR UPDATE SKIP LOCKED} while it is
 *       processed, so several instances of a service never process the same row at the same time.</li>
 *   <li><b>Failure isolation:</b> every message is processed in its own transaction. A failure increments
 *       {@code retry_count}, stores {@code last_error} and schedules {@code next_retry_at} with exponential backoff,
 *       without blocking the other messages.</li>
 * </ul>
 */
public class PersistMessageProcessorImpl implements PersistMessageProcessor {

    static final int BATCH_SIZE = 100;
    private static final long PUBLISHER_CONFIRM_TIMEOUT_MILLIS = 10_000;
    // Hibernate interprets a lock timeout of -2 as SKIP LOCKED (org.hibernate.LockOptions.SKIP_LOCKED).
    private static final int LOCK_TIMEOUT_SKIP_LOCKED = -2;

    private final RabbitTemplate rabbitTemplate;
    private final RabbitAdmin rabbitAdmin;
    private final EntityManager entityManager;
    private final JPAQueryFactory queryFactory;
    private final Logger logger;
    private final IMediator mediator;
    private final TransactionTemplate readTransaction;
    private final TransactionTemplate newTransaction;
    private final Set<String> declaredExchanges = ConcurrentHashMap.newKeySet();

    // Generated Q class from QueryDSL
    private final QPersistMessageEntity qPersistMessageEntity = QPersistMessageEntity.persistMessageEntity;

    public PersistMessageProcessorImpl(
            EntityManager entityManager,
            RabbitTemplate rabbitTemplate,
            RabbitAdmin rabbitAdmin,
            Logger logger,
            IMediator mediator,
            PlatformTransactionManager transactionManager) {
        this.queryFactory = new JPAQueryFactory(entityManager);
        this.rabbitTemplate = rabbitTemplate;
        this.rabbitAdmin = rabbitAdmin;
        this.entityManager = entityManager;
        this.logger = logger;
        this.mediator = mediator;

        this.readTransaction = new TransactionTemplate(transactionManager);
        this.readTransaction.setReadOnly(true);
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public <T extends IntegrationEvent> void publishMessage(T message) {
        savePersistMessage(
                PersistMessageEntity.create(
                        message.getClass().getTypeName(),
                        JsonConverterUtils.serializeObject(message),
                        MessageDeliveryType.Outbox));
    }

    @Override
    public <T extends InternalCommand> void addInternalMessage(T message) {
        savePersistMessage(
                PersistMessageEntity.create(
                        message.getClass().getTypeName(),
                        JsonConverterUtils.serializeObject(message),
                        MessageDeliveryType.Internal));
    }

    @Override
    public PersistMessageEntity addReceivedMessage(UUID messageId, String messageType, byte[] body) {
        return savePersistMessage(
                PersistMessageEntity.create(
                        messageId, messageType, new String(body, StandardCharsets.UTF_8), MessageDeliveryType.Inbox));
    }

    @Override
    public boolean inboxMessageExists(UUID messageId) {
        return queryFactory
                .selectOne()
                .from(qPersistMessageEntity)
                .where(qPersistMessageEntity.id.eq(messageId)
                        .and(qPersistMessageEntity.deliveryType.eq(MessageDeliveryType.Inbox)))
                .fetchFirst() != null;
    }

    @Override
    public void process(UUID messageId, MessageDeliveryType deliveryType) {
        PersistMessageEntity message = queryFactory
                .selectFrom(qPersistMessageEntity)
                .where(qPersistMessageEntity.id.eq(messageId)
                        .and(qPersistMessageEntity.messageStatus.eq(MessageStatus.InProgress))
                        .and(qPersistMessageEntity.deliveryType.eq(deliveryType)))
                .fetchOne();

        if (message != null) {
            processMessage(message);
        }
    }

    @Override
    public void processAll() {
        List<UUID> pendingIds = readTransaction.execute(status -> queryFactory
                .select(qPersistMessageEntity.id)
                .from(qPersistMessageEntity)
                .where(qPersistMessageEntity.messageStatus.eq(MessageStatus.InProgress)
                        .and(qPersistMessageEntity.deliveryType.in(MessageDeliveryType.Outbox, MessageDeliveryType.Internal))
                        .and(qPersistMessageEntity.nextRetryAt.isNull()
                                .or(qPersistMessageEntity.nextRetryAt.loe(LocalDateTime.now()))))
                // created first (insertion order), then the time-ordered id to break ties
                .orderBy(qPersistMessageEntity.created.asc(), qPersistMessageEntity.id.asc())
                .limit(BATCH_SIZE)
                .fetch());

        if (pendingIds == null) {
            return;
        }

        for (UUID id : pendingIds) {
            try {
                newTransaction.executeWithoutResult(status -> processPendingMessage(id));
            } catch (RuntimeException ex) {
                logger.warn("Processing of persist message {} failed; it will be retried with backoff.", id, ex);
                recordFailure(id, ex);
            }
        }
    }

    @Override
    public boolean messageIsPublished(Class<?> messageType) {
        return messageWithStatusExists(messageType, MessageDeliveryType.Outbox);
    }

    @Override
    public boolean messageIsDelivered(Class<?> messageType) {
        return messageWithStatusExists(messageType, MessageDeliveryType.Inbox);
    }

    private boolean messageWithStatusExists(Class<?> messageType, MessageDeliveryType deliveryType) {
        return queryFactory
                .selectOne()
                .from(qPersistMessageEntity)
                .where(qPersistMessageEntity.dataType.eq(messageType.getTypeName())
                        .and(qPersistMessageEntity.deliveryType.eq(deliveryType))
                        .and(qPersistMessageEntity.messageStatus.eq(MessageStatus.Processed)))
                .fetchFirst() != null;
    }

    private void processPendingMessage(UUID id) {
        PersistMessageEntity message = queryFactory
                .selectFrom(qPersistMessageEntity)
                .where(qPersistMessageEntity.id.eq(id)
                        .and(qPersistMessageEntity.messageStatus.eq(MessageStatus.InProgress)))
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .setHint("jakarta.persistence.lock.timeout", LOCK_TIMEOUT_SKIP_LOCKED)
                .fetchOne();

        // null: already processed, or locked by another instance that is processing it right now
        if (message != null) {
            processMessage(message);
        }
    }

    private void processMessage(PersistMessageEntity message) {
        switch (message.getDeliveryType()) {
            case Outbox -> publishToBroker(message);
            case Internal -> executeInternalCommand(message);
            case Inbox -> {
                // The handler already ran in the caller's transaction; only the status changes.
            }
        }
        changeMessageStatus(message, MessageStatus.Processed);
    }

    private void publishToBroker(PersistMessageEntity message) {
        String exchange = RabbitmqTopology.exchangeName(message.getDataType());
        if (declaredExchanges.add(exchange)) {
            try {
                RabbitmqTopology.declareExchange(rabbitAdmin, message.getDataType());
            } catch (RuntimeException ex) {
                declaredExchanges.remove(exchange);
                throw ex;
            }
        }

        MessageProperties properties = new MessageProperties();
        // The outbox row id is stable across retries, which is what lets consumers deduplicate.
        properties.setMessageId(message.getId().toString());
        properties.setType(message.getDataType());
        properties.setCorrelationId(UuidCreator.getTimeOrderedEpoch().toString());
        properties.setHeader("occurredOn", message.getCreated().toString());
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.setContentEncoding(StandardCharsets.UTF_8.name());
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        Message amqpMessage = new Message(message.getData().getBytes(StandardCharsets.UTF_8), properties);

        try {
            rabbitTemplate.invoke(operations -> {
                operations.send(exchange, "", amqpMessage);
                // Throws if the broker nacks or does not confirm in time, so the message stays pending.
                operations.waitForConfirmsOrDie(PUBLISHER_CONFIRM_TIMEOUT_MILLIS);
                return null;
            });
        } catch (RuntimeException ex) {
            // The exchange may have been deleted behind our back; declare it again on the next attempt.
            declaredExchanges.remove(exchange);
            throw ex;
        }

        logger.info("Outbox message {} of type {} published to exchange {}.", message.getId(), message.getDataType(), exchange);
    }

    private void executeInternalCommand(PersistMessageEntity message) {
        // The type name was written by this service when the command was stored, so loading it is safe.
        Class<?> dataType = ReflectionUtils.findClassFromName(message.getDataType());
        Object data = JsonConverterUtils.deserialize(message.getData(), dataType);

        if (!(data instanceof InternalCommand && data instanceof ICommand<?> command)) {
            throw new IllegalStateException(
                    "Persist message " + message.getId() + " of type " + message.getDataType() + " is not an internal command.");
        }

        mediator.send(command);
        logger.info("Internal command {} of type {} executed.", message.getId(), message.getDataType());
    }

    private void recordFailure(UUID id, RuntimeException ex) {
        try {
            newTransaction.executeWithoutResult(status -> {
                PersistMessageEntity message = entityManager.find(PersistMessageEntity.class, id);
                if (message != null) {
                    message.recordFailedAttempt(ex.toString(), LocalDateTime.now());
                }
            });
        } catch (RuntimeException recordEx) {
            logger.error("Could not record the failure of persist message {}.", id, recordEx);
        }
    }

    private PersistMessageEntity savePersistMessage(PersistMessageEntity persistMessageEntity) {
        entityManager.persist(persistMessageEntity);
        entityManager.flush();

        logger.debug("Message {} with delivery type {} saved in the persist message store.",
                persistMessageEntity.getId(), persistMessageEntity.getDeliveryType());
        return persistMessageEntity;
    }

    private void changeMessageStatus(PersistMessageEntity message, MessageStatus status) {
        queryFactory
                .update(qPersistMessageEntity)
                .set(qPersistMessageEntity.messageStatus, status)
                .where(qPersistMessageEntity.id.eq(message.getId()))
                .execute();
        entityManager.flush();
    }
}
