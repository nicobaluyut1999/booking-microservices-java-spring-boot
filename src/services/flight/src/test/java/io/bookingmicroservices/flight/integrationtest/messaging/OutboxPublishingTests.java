package io.bookingmicroservices.flight.integrationtest.messaging;

import buildingblocks.contracts.flight.FlightCreated;
import buildingblocks.rabbitmq.RabbitmqTopology;
import buildingblocks.testbase.TestBase;
import io.bookingmicroservices.flight.flights.dtos.FlightDto;
import io.bookingmicroservices.flight.integrationtest.fakes.CreateFlightCommandFake;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AnonymousQueue;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the outbox against a real broker: messages reach the exchange that consumers bind to, carry the outbox
 * row id as message id, and a failing message does not block the ones after it.
 */
public class OutboxPublishingTests extends TestBase {

  private static final long RECEIVE_TIMEOUT_MILLIS = 30_000;

  @Autowired
  private RabbitTemplate rabbitTemplate;

  private Queue probeQueue;

  @BeforeEach
  void bindProbeQueue() {
    // Bind a queue the way a consuming service would: to the fanout exchange named after the contract type.
    FanoutExchange exchange = RabbitmqTopology.declareExchange(fixture.rabbitAdmin(), FlightCreated.class.getTypeName());
    probeQueue = new AnonymousQueue();
    fixture.rabbitAdmin().declareQueue(probeQueue);
    fixture.rabbitAdmin().declareBinding(BindingBuilder.bind(probeQueue).to(exchange));
  }

  @AfterEach
  void deleteProbeQueue() {
    fixture.rabbitAdmin().deleteQueue(probeQueue.getName());
  }

  @Test
  void published_message_reaches_consumers_bound_to_the_contract_exchange() {
    FlightDto flight = fixture.send(CreateFlightCommandFake.generate());

    Message message = rabbitTemplate.receive(probeQueue.getName(), RECEIVE_TIMEOUT_MILLIS);

    assertThat(message).isNotNull();
    assertThat(message.getMessageProperties().getType()).isEqualTo(FlightCreated.class.getTypeName());
    assertThat(new String(message.getBody(), StandardCharsets.UTF_8)).contains(flight.id().toString());

    // The AMQP message id is the outbox row id, which stays the same across retries (consumers deduplicate on it).
    UUID messageId = UUID.fromString(message.getMessageProperties().getMessageId());
    Map<String, Object> row = fixture.jdbcTemplate().queryForMap(
      "SELECT data_type, message_status FROM persist_messages WHERE id = ?", messageId);
    assertThat(row.get("data_type")).isEqualTo(FlightCreated.class.getTypeName());
    assertThat(fixture.waitFor(() -> "Processed".equals(fixture.jdbcTemplate().queryForObject(
      "SELECT message_status FROM persist_messages WHERE id = ?", String.class, messageId)))).isTrue();
  }

  @Test
  void failing_message_is_retried_with_backoff_without_blocking_later_messages() {
    UUID poisonId = UUID.randomUUID();
    fixture.jdbcTemplate().update("""
        INSERT INTO persist_messages (id, data_type, data, created, retry_count, message_status, delivery_type, version)
        VALUES (?, 'io.bookingmicroservices.DoesNotExist', '{}', now() - interval '1 minute', 0, 'InProgress', 'Internal', 0)
        """, poisonId);

    fixture.send(CreateFlightCommandFake.generate());

    // The later message is delivered although the poison message is older and keeps failing.
    assertThat(rabbitTemplate.receive(probeQueue.getName(), RECEIVE_TIMEOUT_MILLIS)).isNotNull();

    assertThat(fixture.waitFor(() -> retryCount(poisonId) >= 1)).isTrue();
    Map<String, Object> poison = fixture.jdbcTemplate().queryForMap(
      "SELECT message_status, next_retry_at, last_error FROM persist_messages WHERE id = ?", poisonId);
    assertThat(poison.get("message_status")).isEqualTo("InProgress");
    assertThat(poison.get("next_retry_at")).isNotNull();
    assertThat((String) poison.get("last_error")).contains("DoesNotExist");
  }

  private int retryCount(UUID id) {
    Integer count = fixture.jdbcTemplate().queryForObject(
      "SELECT retry_count FROM persist_messages WHERE id = ?", Integer.class, id);
    return count == null ? 0 : count;
  }
}
