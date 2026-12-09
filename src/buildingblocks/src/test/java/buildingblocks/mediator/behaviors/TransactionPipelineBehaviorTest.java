package buildingblocks.mediator.behaviors;

import buildingblocks.core.event.DomainEvent;
import buildingblocks.core.event.EventDispatcher;
import buildingblocks.mediator.abstractions.requests.IRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransactionPipelineBehaviorTest {

    record TestCommand() implements IRequest<String> {
    }

    record TestEvent() implements DomainEvent {
    }

    private PlatformTransactionManager transactionManager;
    private EventDispatcher eventDispatcher;
    private TransactionStatus status;
    private TransactionPipelineBehavior<TestCommand, String> behavior;

    @BeforeEach
    void setUp() {
        transactionManager = mock(PlatformTransactionManager.class);
        eventDispatcher = mock(EventDispatcher.class);
        status = new SimpleTransactionStatus();
        when(transactionManager.getTransaction(any())).thenReturn(status);
        behavior = new TransactionPipelineBehavior<>(
                transactionManager, LoggerFactory.getLogger(getClass()), eventDispatcher);
    }

    @Test
    void storesDomainEventsOnceBeforeCommitting() {
        List<DomainEvent> events = List.of(new TestEvent(), new TestEvent());
        when(eventDispatcher.getDomainEvents()).thenReturn(events);

        String result = behavior.handle(new TestCommand(), () -> "done");

        assertThat(result).isEqualTo("done");
        InOrder order = inOrder(eventDispatcher, transactionManager);
        order.verify(eventDispatcher).send(events, TestCommand.class);
        order.verify(transactionManager).commit(status);
        order.verify(eventDispatcher).clearDomainEvents();
        verify(eventDispatcher).send(anyList(), any());
    }

    @Test
    void doesNotDispatchWhenNoEventsWereRaised() {
        when(eventDispatcher.getDomainEvents()).thenReturn(List.of());

        behavior.handle(new TestCommand(), () -> "done");

        verify(eventDispatcher, never()).send(anyList(), any());
        verify(transactionManager).commit(status);
        verify(eventDispatcher).clearDomainEvents();
    }

    @Test
    void handlerFailureRollsBackAndClearsEvents() {
        IllegalStateException failure = new IllegalStateException("boom");

        assertThatThrownBy(() -> behavior.handle(new TestCommand(), () -> {
            throw failure;
        })).isSameAs(failure);

        verify(transactionManager).rollback(status);
        verify(transactionManager, never()).commit(any());
        verify(eventDispatcher, never()).send(anyList(), any());
        verify(eventDispatcher).clearDomainEvents();
    }

    @Test
    void outboxFailureRollsBackTheStateChange() {
        when(eventDispatcher.getDomainEvents()).thenReturn(List.of(new TestEvent()));
        IllegalStateException failure = new IllegalStateException("outbox insert failed");
        doThrow(failure).when(eventDispatcher).send(anyList(), any());

        assertThatThrownBy(() -> behavior.handle(new TestCommand(), () -> "done")).isSameAs(failure);

        verify(transactionManager).rollback(status);
        verify(transactionManager, never()).commit(any());
        verify(eventDispatcher).clearDomainEvents();
    }
}
