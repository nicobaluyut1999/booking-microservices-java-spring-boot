package buildingblocks.outboxprocessor;

import com.github.f4b6a3.uuid.UuidCreator;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A row of the {@code persist_messages} table, which every service uses as its outbox (integration events to publish),
 * internal command queue (read-model projections to run) and inbox (received messages, for deduplication).
 */
@Entity
@Table(name = "persist_messages")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PersistMessageEntity {

    static final int MAX_ERROR_LENGTH = 2000;
    static final Duration MAX_RETRY_DELAY = Duration.ofMinutes(5);

    @Id
    private UUID id;

    @Column(nullable = false)
    private String dataType;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String data;

    @Column(nullable = false)
    private LocalDateTime created;

    @Column(nullable = false)
    private int retryCount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MessageStatus messageStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MessageDeliveryType deliveryType;

    /** Earliest time the outbox processor may try this message again after a failure; {@code null} means "now". */
    private LocalDateTime nextRetryAt;

    /** Message of the last processing failure, truncated; {@code null} if processing never failed. */
    @Column(length = MAX_ERROR_LENGTH)
    private String lastError;

    @Version
    private Long version;

    /** Creates a message with a new time-ordered id. */
    public static PersistMessageEntity create(String dataType, String data, MessageDeliveryType deliveryType) {
        return create(UuidCreator.getTimeOrderedEpoch(), dataType, data, deliveryType);
    }

    /** Creates a message with a caller-supplied id, e.g. the broker message id of a received message. */
    public static PersistMessageEntity create(UUID id, String dataType, String data, MessageDeliveryType deliveryType) {
        PersistMessageEntity message = new PersistMessageEntity();
        message.id = id;
        message.dataType = dataType;
        message.data = data;
        message.deliveryType = deliveryType;
        message.created = LocalDateTime.now();
        message.retryCount = 0;
        message.messageStatus = MessageStatus.InProgress;
        return message;
    }

    /**
     * Records a failed processing attempt and schedules the next one with exponential backoff
     * (2s, 4s, 8s, ... capped at {@link #MAX_RETRY_DELAY}).
     */
    public void recordFailedAttempt(String error, LocalDateTime now) {
        this.retryCount++;
        this.nextRetryAt = now.plus(retryDelay(this.retryCount));
        this.lastError = error == null || error.length() <= MAX_ERROR_LENGTH ? error : error.substring(0, MAX_ERROR_LENGTH);
    }

    static Duration retryDelay(int retryCount) {
        if (retryCount <= 0) {
            return Duration.ZERO;
        }
        // 2^retryCount seconds; the exponent is capped first so the shift cannot overflow.
        Duration delay = Duration.ofSeconds(1L << Math.min(retryCount, 20));
        return delay.compareTo(MAX_RETRY_DELAY) > 0 ? MAX_RETRY_DELAY : delay;
    }
}
