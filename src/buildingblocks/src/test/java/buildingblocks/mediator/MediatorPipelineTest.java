package buildingblocks.mediator;

import buildingblocks.core.event.EventDispatcher;
import buildingblocks.core.exception.ValidationException;
import buildingblocks.mediator.abstractions.IMediator;
import buildingblocks.mediator.abstractions.commands.ICommand;
import buildingblocks.mediator.abstractions.commands.ICommandHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Runs commands through the real {@link MediatorConfiguration} to check that the pipeline behaviors are registered
 * and applied in order: logging, then validation, then the transaction around the handler.
 *
 * <p>Regression test: with Spring Framework 6.2.15 the behaviors stopped being found by a generic type lookup, so
 * commands ran without validation, without a transaction and without storing their domain events.
 */
class MediatorPipelineTest {

    record PlaceOrder(String name) implements ICommand<String> {
    }

    static class PlaceOrderHandler implements ICommandHandler<PlaceOrder, String> {
        @Override
        public String handle(PlaceOrder command) {
            return "placed " + command.name();
        }
    }

    static class PlaceOrderValidator implements Validator {
        @Override
        public boolean supports(Class<?> clazz) {
            return PlaceOrder.class.equals(clazz);
        }

        @Override
        public void validate(Object target, Errors errors) {
            if (((PlaceOrder) target).name().isBlank()) {
                errors.reject("name.required", "Name is required");
            }
        }
    }

    @Configuration
    @Import(MediatorConfiguration.class)
    static class TestConfiguration {
        static final PlatformTransactionManager TRANSACTION_MANAGER = mock(PlatformTransactionManager.class);
        static final EventDispatcher EVENT_DISPATCHER = mock(EventDispatcher.class);

        @Bean
        PlaceOrderHandler placeOrderHandler() {
            return new PlaceOrderHandler();
        }

        @Bean
        PlaceOrderValidator placeOrderValidator() {
            return new PlaceOrderValidator();
        }

        @Bean
        PlatformTransactionManager transactionManager() {
            return TRANSACTION_MANAGER;
        }

        @Bean
        EventDispatcher eventDispatcher() {
            return EVENT_DISPATCHER;
        }

        @Bean
        Logger logger() {
            return LoggerFactory.getLogger(MediatorPipelineTest.class);
        }
    }

    private AnnotationConfigApplicationContext context;
    private IMediator mediator;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.reset(TestConfiguration.TRANSACTION_MANAGER, TestConfiguration.EVENT_DISPATCHER);
        when(TestConfiguration.TRANSACTION_MANAGER.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(TestConfiguration.EVENT_DISPATCHER.getDomainEvents()).thenReturn(List.of());
        context = new AnnotationConfigApplicationContext(TestConfiguration.class);
        mediator = context.getBean(IMediator.class);
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void validCommandRunsInsideATransaction() {
        String result = mediator.send(new PlaceOrder("book"));

        assertThat(result).isEqualTo("placed book");
        verify(TestConfiguration.TRANSACTION_MANAGER).getTransaction(any());
        verify(TestConfiguration.TRANSACTION_MANAGER).commit(any());
        verify(TestConfiguration.EVENT_DISPATCHER).clearDomainEvents();
    }

    @Test
    void invalidCommandIsRejectedBeforeATransactionStarts() {
        assertThatThrownBy(() -> mediator.send(new PlaceOrder(" ")))
                .isInstanceOf(ValidationException.class)
                .hasMessage("Name is required");

        verify(TestConfiguration.TRANSACTION_MANAGER, never()).getTransaction(any());
    }
}
