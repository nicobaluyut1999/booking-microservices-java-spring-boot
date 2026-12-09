package io.bookingmicroservices.booking.bookings.features.createbooking;

import org.junit.jupiter.api.Test;
import org.springframework.validation.BindingResult;
import org.springframework.validation.DataBinder;
import org.springframework.validation.FieldError;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Validates commands the same way the mediator's ValidationPipelineBehavior does (a DataBinder over the record).
 */
class CreateBookingCommandValidatorTest {

    private final CreateBookingCommandValidator validator = new CreateBookingCommandValidator();

    @Test
    void acceptsACompleteCommand() {
        assertThat(validate(new CreateBookingCommand(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "aisle"))
                .hasErrors()).isFalse();
    }

    @Test
    void rejectsMissingFlightPassengerAndDescription() {
        BindingResult errors = validate(new CreateBookingCommand(UUID.randomUUID(), null, null, " "));

        assertThat(errors.getFieldErrors()).extracting(FieldError::getField)
                .containsExactlyInAnyOrder("flightId", "passengerId", "description");
    }

    private BindingResult validate(CreateBookingCommand command) {
        DataBinder binder = new DataBinder(command);
        binder.setValidator(validator);
        binder.validate();
        return binder.getBindingResult();
    }
}
