package io.bookingmicroservices.passenger.integrationtest.messaging;

import buildingblocks.contracts.flight.FlightUpdated;
import buildingblocks.testbase.TestBase;
import buildingblocks.utils.jsonconverter.JsonConverterUtils;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies consumption against a real broker: the passenger service receives an event published to the contract's
 * exchange (as the flight service's outbox publishes it), records it in the inbox, and handles a redelivered message
 * only once.
 */
public class FlightUpdatedConsumerTests extends TestBase {

    private static final String EXCHANGE = FlightUpdated.class.getTypeName();

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Test
    void should_consume_event_published_to_the_contract_exchange() {
        publish(UUID.randomUUID(), new FlightUpdated(UUID.randomUUID()));

        assertThat(fixture.messageIsDelivered(FlightUpdated.class)).isTrue();
    }

    @Test
    void should_process_a_redelivered_message_only_once() {
        UUID messageId = UUID.randomUUID();
        FlightUpdated event = new FlightUpdated(UUID.randomUUID());

        publish(messageId, event);
        assertThat(fixture.messageIsDelivered(FlightUpdated.class)).isTrue();
        publish(messageId, event);
        UUID marker = UUID.randomUUID();
        publish(marker, new FlightUpdated(UUID.randomUUID()));

        // Messages on one queue are consumed in order; once the marker is stored, the duplicate has been handled.
        assertThat(fixture.waitFor(() -> inboxRows(marker) == 1)).isTrue();
        assertThat(inboxRows(messageId)).isEqualTo(1);
    }

    private void publish(UUID messageId, FlightUpdated event) {
        MessageProperties properties = new MessageProperties();
        properties.setMessageId(messageId.toString());
        properties.setType(FlightUpdated.class.getTypeName());
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        rabbitTemplate.send(EXCHANGE, "", new Message(
                JsonConverterUtils.serializeObject(event).getBytes(StandardCharsets.UTF_8), properties));
    }

    private int inboxRows(UUID messageId) {
        Integer count = fixture.jdbcTemplate().queryForObject(
                "SELECT count(*) FROM persist_messages WHERE id = ? AND delivery_type = 'Inbox'", Integer.class, messageId);
        return count == null ? 0 : count;
    }
}
