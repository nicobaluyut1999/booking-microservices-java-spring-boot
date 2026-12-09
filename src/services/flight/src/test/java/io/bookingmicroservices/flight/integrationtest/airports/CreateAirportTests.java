package io.bookingmicroservices.flight.integrationtest.airports;

import buildingblocks.contracts.flight.AirportCreated;
import buildingblocks.testbase.TestBase;
import io.bookingmicroservices.flight.airports.exceptions.AirportAlreadyExistException;
import io.bookingmicroservices.flight.airports.features.createairport.CreateAirportCommand;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class CreateAirportTests extends TestBase {

  @Test
  void should_create_airport_and_publish_airport_created() {
    fixture.send(new CreateAirportCommand(UUID.randomUUID(), "Lisbon Airport", "LIS2", "Lisbon"));

    assertThat(fixture.messageIsPublished(AirportCreated.class)).isTrue();
  }

  @Test
  void should_reject_a_second_airport_with_the_same_code() {
    fixture.send(new CreateAirportCommand(UUID.randomUUID(), "Lisbon Airport", "LIS2", "Lisbon"));

    assertThatThrownBy(() -> fixture.send(new CreateAirportCommand(UUID.randomUUID(), "Other", "LIS2", "Lisbon")))
      .isInstanceOf(AirportAlreadyExistException.class);
  }
}
