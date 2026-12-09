package buildingblocks.rabbitmq;

import buildingblocks.outboxprocessor.MessageDeliveryType;
import buildingblocks.outboxprocessor.PersistMessageProcessor;
import buildingblocks.utils.reflection.ReflectionUtils;
import org.slf4j.Logger;
import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.AsyncRabbitTemplate;
import org.springframework.amqp.rabbit.config.RetryInterceptorBuilder;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.amqp.rabbit.retry.RejectAndDontRequeueRecoverer;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.amqp.RabbitProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * RabbitMQ connection, publishing and consumption for a service.
 *
 * <p>Every {@link MessageHandler} bean in the application context becomes a consumer: its message type is inferred from
 * the generic parameter, and the matching exchange, queue, dead-letter queue and binding are declared at startup (see
 * {@link RabbitmqTopology}). Received messages go through the inbox: a message whose AMQP {@code messageId} was already
 * received is acknowledged and skipped, so redeliveries and outbox re-publishes are handled once.
 */
@Configuration
public class RabbitmqConfiguration {

    static final int MAX_DELIVERY_ATTEMPTS = 3;

    private final RabbitProperties rabbitProperties;
    private final TransactionTemplate transactionTemplate;
    private final Logger logger;
    private final String applicationName;

    public RabbitmqConfiguration(
            RabbitProperties rabbitProperties,
            PlatformTransactionManager platformTransactionManager,
            Logger logger,
            @Value("${spring.application.name}") String applicationName) {
        this.rabbitProperties = rabbitProperties;
        this.transactionTemplate = new TransactionTemplate(platformTransactionManager);
        this.logger = logger;
        this.applicationName = applicationName;
    }

    @Bean
    public ConnectionFactory connectionFactory() {
        CachingConnectionFactory connectionFactory = new CachingConnectionFactory(rabbitProperties.getHost());
        connectionFactory.setPort(rabbitProperties.getPort());
        connectionFactory.setUsername(rabbitProperties.getUsername());
        connectionFactory.setPassword(rabbitProperties.getPassword());
        // Lets the outbox wait for the broker's confirmation before marking a message as published.
        connectionFactory.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.SIMPLE);
        return connectionFactory;
    }

    @Bean
    public RabbitAdmin rabbitAdmin(ConnectionFactory connectionFactory) {
        return new RabbitAdmin(connectionFactory);
    }

    @Bean
    public AsyncRabbitTemplate asyncTemplate(ConnectionFactory connectionFactory) {
        return new AsyncRabbitTemplate(new RabbitTemplate(connectionFactory));
    }

    @Bean
    public RabbitTemplate template(ConnectionFactory connectionFactory) {
        return new RabbitTemplate(connectionFactory);
    }

    @Bean
    public SimpleMessageListenerContainer addListeners(
            ConnectionFactory connectionFactory,
            PersistMessageProcessor persistMessageProcessor,
            RabbitAdmin rabbitAdmin,
            ApplicationContext applicationContext) {

        Map<String, MessageHandler<?>> handlersByMessageType = new HashMap<>();
        List<String> queueNames = new ArrayList<>();

        @SuppressWarnings("rawtypes")
        Map<String, MessageHandler> handlers = applicationContext.getBeansOfType(MessageHandler.class);
        for (MessageHandler<?> handler : handlers.values()) {
            Class<?> messageType = ReflectionUtils.getGenericTypeParameter(AopUtils.getTargetClass(handler), MessageHandler.class);
            String typeName = messageType.getTypeName();

            MessageHandler<?> existing = handlersByMessageType.putIfAbsent(typeName, handler);
            if (existing != null) {
                throw new IllegalStateException(String.format(
                        "Multiple message handlers registered for type '%s': %s and %s",
                        typeName, existing.getClass().getName(), handler.getClass().getName()));
            }
            queueNames.add(RabbitmqTopology.declareConsumer(rabbitAdmin, applicationName, typeName));
        }

        SimpleMessageListenerContainer container = new SimpleMessageListenerContainer(connectionFactory);
        container.setAcknowledgeMode(AcknowledgeMode.AUTO);
        // After MAX_DELIVERY_ATTEMPTS failed attempts the message is rejected without requeue and RabbitMQ moves it
        // to the queue's dead-letter queue instead of redelivering it forever.
        container.setDefaultRequeueRejected(false);
        container.setAdviceChain(RetryInterceptorBuilder.stateless()
                .maxAttempts(MAX_DELIVERY_ATTEMPTS)
                .backOffOptions(1_000, 2.0, 10_000)
                .recoverer(new RejectAndDontRequeueRecoverer())
                .build());

        if (queueNames.isEmpty()) {
            container.setAutoStartup(false);
            logger.info("No message handlers registered; the RabbitMQ listener container is not started.");
        } else {
            container.setQueueNames(queueNames.toArray(String[]::new));
            logger.info("Consuming RabbitMQ queues: {}", queueNames);
        }

        container.setMessageListener(message -> onMessage(message, handlersByMessageType, persistMessageProcessor));
        return container;
    }

    private void onMessage(
            Message message,
            Map<String, MessageHandler<?>> handlersByMessageType,
            PersistMessageProcessor persistMessageProcessor) {

        String messageType = message.getMessageProperties().getType();
        MessageHandler<?> handler = messageType == null ? null : handlersByMessageType.get(messageType);
        if (handler == null) {
            // Only types with a registered handler are ever resolved to classes; anything else is dropped.
            logger.warn("Discarding message {} with unexpected type '{}'.",
                    message.getMessageProperties().getMessageId(), messageType);
            return;
        }

        UUID messageId = resolveMessageId(message);

        transactionTemplate.executeWithoutResult(status -> {
            if (persistMessageProcessor.inboxMessageExists(messageId)) {
                logger.info("Message {} of type {} was already received; skipping duplicate delivery.", messageId, messageType);
                return;
            }

            persistMessageProcessor.addReceivedMessage(messageId, messageType, message.getBody());
            handler.onMessage(message);
            persistMessageProcessor.process(messageId, MessageDeliveryType.Inbox);
        });
    }

    private UUID resolveMessageId(Message message) {
        String messageId = message.getMessageProperties().getMessageId();
        if (messageId != null) {
            try {
                return UUID.fromString(messageId);
            } catch (IllegalArgumentException ignored) {
                // fall through
            }
        }
        UUID generated = UUID.randomUUID();
        logger.warn("Message of type {} has no valid messageId ('{}'); it cannot be deduplicated. Using {}.",
                message.getMessageProperties().getType(), messageId, generated);
        return generated;
    }
}
