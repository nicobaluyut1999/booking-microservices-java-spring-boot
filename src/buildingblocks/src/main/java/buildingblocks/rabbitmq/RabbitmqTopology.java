package buildingblocks.rabbitmq;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.core.RabbitAdmin;

/**
 * Naming and declaration of the RabbitMQ topology shared by publishers and consumers.
 *
 * <ul>
 *   <li><b>One durable fanout exchange per integration-event type</b>, named after the contract's fully qualified class
 *       name (for example {@code buildingblocks.contracts.flight.FlightUpdated}). Publisher and consumers derive the same
 *       name from the contract class, so no exchange name has to be configured in every service.</li>
 *   <li><b>One durable queue per consuming service and event type</b>, named {@code <spring.application.name>.<event type>}.
 *       Every interested service gets its own copy of each event; instances of the same service compete on one queue.</li>
 *   <li><b>A dead-letter queue per consumer queue</b> ({@code <queue>.dlq}), which receives messages the consumer
 *       rejected after its retries were exhausted.</li>
 * </ul>
 */
public final class RabbitmqTopology {

    public static final String DEAD_LETTER_SUFFIX = ".dlq";

    private RabbitmqTopology() {
    }

    public static String exchangeName(String messageTypeName) {
        return messageTypeName;
    }

    public static String queueName(String applicationName, String messageTypeName) {
        return applicationName + "." + messageTypeName;
    }

    public static String deadLetterQueueName(String queueName) {
        return queueName + DEAD_LETTER_SUFFIX;
    }

    /** Declares the exchange for a message type. Idempotent. */
    public static FanoutExchange declareExchange(RabbitAdmin rabbitAdmin, String messageTypeName) {
        FanoutExchange exchange = new FanoutExchange(exchangeName(messageTypeName), true, false);
        rabbitAdmin.declareExchange(exchange);
        return exchange;
    }

    /**
     * Declares the exchange, the consumer queue with its dead-letter queue, and the binding for one consuming service
     * and message type. Idempotent. Returns the consumer queue name.
     */
    public static String declareConsumer(RabbitAdmin rabbitAdmin, String applicationName, String messageTypeName) {
        FanoutExchange exchange = declareExchange(rabbitAdmin, messageTypeName);

        String queueName = queueName(applicationName, messageTypeName);
        String deadLetterQueueName = deadLetterQueueName(queueName);

        rabbitAdmin.declareQueue(QueueBuilder.durable(deadLetterQueueName).build());

        // Rejected messages are routed through the default exchange straight to the dead-letter queue.
        Queue queue = QueueBuilder.durable(queueName)
                .deadLetterExchange("")
                .deadLetterRoutingKey(deadLetterQueueName)
                .build();
        rabbitAdmin.declareQueue(queue);

        Binding binding = BindingBuilder.bind(queue).to(exchange);
        rabbitAdmin.declareBinding(binding);
        return queueName;
    }
}
