package buildingblocks.outboxprocessor;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.springframework.scheduling.TaskScheduler;

import java.time.Duration;
import java.util.concurrent.ScheduledFuture;

/**
 * Polls the persist message store and processes pending outbox messages and internal commands.
 *
 * <p>Runs with a fixed delay, so a slow run is never overlapped by the next one. Transactions are managed per message
 * by {@link PersistMessageProcessor#processAll()}.
 */
public class PersistMessageBackgroundJob {

    static final Duration POLLING_DELAY = Duration.ofSeconds(1);

    private final TaskScheduler taskScheduler;
    private final PersistMessageProcessor persistMessageProcessor;
    private final Logger logger;
    private ScheduledFuture<?> scheduledTask;

    public PersistMessageBackgroundJob(
            TaskScheduler taskScheduler, PersistMessageProcessor persistMessageProcessor, Logger logger) {
        this.taskScheduler = taskScheduler;
        this.persistMessageProcessor = persistMessageProcessor;
        this.logger = logger;
    }

    @PostConstruct
    public void startBackgroundJob() {
        scheduledTask = taskScheduler.scheduleWithFixedDelay(() -> {
            try {
                persistMessageProcessor.processAll();
            } catch (Exception ex) {
                logger.error("Error in persistent message processing", ex);
            }
        }, POLLING_DELAY);
    }

    @PreDestroy
    public void stopBackgroundJob() {
        if (scheduledTask != null) {
            scheduledTask.cancel(false);
        }
    }
}
