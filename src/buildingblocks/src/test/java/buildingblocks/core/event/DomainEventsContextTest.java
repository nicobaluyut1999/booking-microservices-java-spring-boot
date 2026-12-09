package buildingblocks.core.event;

import buildingblocks.core.model.AggregateRoot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class DomainEventsContextTest {

    record SomethingHappened(String name) implements DomainEvent {
    }

    static class TestAggregate extends AggregateRoot<UUID> {
        TestAggregate() {
            this.id = UUID.randomUUID();
        }

        void raise(String name) {
            addDomainEvent(new SomethingHappened(name));
        }
    }

    @AfterEach
    void clearContext() {
        DomainEventsContext.clear();
    }

    @Test
    void collectsEventsOfEveryAggregateInRegistrationOrder() {
        TestAggregate first = new TestAggregate();
        TestAggregate second = new TestAggregate();

        first.raise("a");
        second.raise("b");
        first.raise("c");

        assertThat(DomainEventsContext.getDomainEvents()).containsExactly(
                new SomethingHappened("a"), new SomethingHappened("c"), new SomethingHappened("b"));
    }

    @Test
    void anAggregateRaisingSeveralEventsIsTrackedOnce() {
        TestAggregate aggregate = new TestAggregate();

        aggregate.raise("a");
        aggregate.raise("b");

        assertThat(DomainEventsContext.getDomainEvents()).hasSize(2);
    }

    @Test
    void clearRemovesEventsFromTrackedAggregates() {
        TestAggregate aggregate = new TestAggregate();
        aggregate.raise("a");

        DomainEventsContext.clear();

        assertThat(DomainEventsContext.getDomainEvents()).isEmpty();
        assertThat(aggregate.getDomainEvents()).isEmpty();
    }

    @Test
    void eventsRaisedOnAnotherThreadAreNotVisible() throws Exception {
        CountDownLatch raised = new CountDownLatch(1);
        CountDownLatch checked = new CountDownLatch(1);

        CompletableFuture<List<DomainEvent>> otherThread = CompletableFuture.supplyAsync(() -> {
            try {
                new TestAggregate().raise("other-thread");
                raised.countDown();
                checked.await(5, TimeUnit.SECONDS);
                return DomainEventsContext.getDomainEvents();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            } finally {
                DomainEventsContext.clear();
            }
        });

        assertThat(raised.await(5, TimeUnit.SECONDS)).isTrue();
        new TestAggregate().raise("this-thread");

        assertThat(DomainEventsContext.getDomainEvents()).containsExactly(new SomethingHappened("this-thread"));
        checked.countDown();
        assertThat(otherThread.get(5, TimeUnit.SECONDS)).containsExactly(new SomethingHappened("other-thread"));
    }

    @Test
    void aggregatesDoNotShareEvents() {
        TestAggregate first = new TestAggregate();
        TestAggregate second = new TestAggregate();

        first.raise("a");

        assertThat(first.getDomainEvents()).hasSize(1);
        assertThat(second.getDomainEvents()).isEmpty();
    }
}
