package buildingblocks.outboxprocessor;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PersistMessageEntityTest {

    @Test
    void newMessageIsPendingWithoutRetrySchedule() {
        UUID id = UUID.randomUUID();

        PersistMessageEntity message = PersistMessageEntity.create(id, "type", "{}", MessageDeliveryType.Inbox);

        assertThat(message.getId()).isEqualTo(id);
        assertThat(message.getMessageStatus()).isEqualTo(MessageStatus.InProgress);
        assertThat(message.getRetryCount()).isZero();
        assertThat(message.getNextRetryAt()).isNull();
    }

    @Test
    void retryDelayGrowsExponentiallyAndIsCapped() {
        assertThat(PersistMessageEntity.retryDelay(0)).isEqualTo(Duration.ZERO);
        assertThat(PersistMessageEntity.retryDelay(1)).isEqualTo(Duration.ofSeconds(2));
        assertThat(PersistMessageEntity.retryDelay(2)).isEqualTo(Duration.ofSeconds(4));
        assertThat(PersistMessageEntity.retryDelay(8)).isEqualTo(Duration.ofSeconds(256));
        assertThat(PersistMessageEntity.retryDelay(9)).isEqualTo(PersistMessageEntity.MAX_RETRY_DELAY);
        assertThat(PersistMessageEntity.retryDelay(Integer.MAX_VALUE)).isEqualTo(PersistMessageEntity.MAX_RETRY_DELAY);
    }

    @Test
    void failedAttemptSchedulesNextRetryAndKeepsTheError() {
        PersistMessageEntity message = PersistMessageEntity.create("type", "{}", MessageDeliveryType.Outbox);
        LocalDateTime now = LocalDateTime.of(2026, 1, 1, 12, 0);

        message.recordFailedAttempt("broker unavailable", now);
        message.recordFailedAttempt("broker unavailable", now);

        assertThat(message.getRetryCount()).isEqualTo(2);
        assertThat(message.getNextRetryAt()).isEqualTo(now.plusSeconds(4));
        assertThat(message.getLastError()).isEqualTo("broker unavailable");
        assertThat(message.getMessageStatus()).isEqualTo(MessageStatus.InProgress);
    }

    @Test
    void longErrorsAreTruncatedToTheColumnLength() {
        PersistMessageEntity message = PersistMessageEntity.create("type", "{}", MessageDeliveryType.Outbox);

        message.recordFailedAttempt("x".repeat(5000), LocalDateTime.now());

        assertThat(message.getLastError()).hasSize(PersistMessageEntity.MAX_ERROR_LENGTH);
    }
}
