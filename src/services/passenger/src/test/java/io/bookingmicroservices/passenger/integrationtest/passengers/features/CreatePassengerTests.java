package io.bookingmicroservices.passenger.integrationtest.passengers.features;

import buildingblocks.contracts.passenger.PassengerCreated;
import buildingblocks.testbase.TestBase;
import io.bookingmicroservices.passenger.passengers.dtos.PassengerDto;
import io.bookingmicroservices.passenger.passengers.enums.PassengerType;
import io.bookingmicroservices.passenger.passengers.exceptions.PassengerAlreadyExistException;
import io.bookingmicroservices.passenger.passengers.features.createpassenger.CreatePassengerCommand;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class CreatePassengerTests extends TestBase {

    @Test
    void should_create_passenger_and_publish_passenger_created() {
        CreatePassengerCommand command = command("P1234567");

        PassengerDto result = fixture.send(command);

        assertThat(result.id()).isEqualTo(command.id());
        assertThat(fixture.messageIsPublished(PassengerCreated.class)).isTrue();
    }

    @Test
    void should_reject_a_second_passenger_with_the_same_passport_number() {
        fixture.send(command("P1234567"));

        assertThatThrownBy(() -> fixture.send(command("P1234567")))
                .isInstanceOf(PassengerAlreadyExistException.class);
        assertThat(fixture.jdbcTemplate().queryForObject(
                "SELECT count(*) FROM passengers WHERE passport_number = ?", Integer.class, "P1234567")).isEqualTo(1);
    }

    private static CreatePassengerCommand command(String passportNumber) {
        return new CreatePassengerCommand(UUID.randomUUID(), "Jane Doe", passportNumber, PassengerType.Female, 30);
    }
}
