package io.bookingmicroservices.flight.integrationtest.aircrafts;

import buildingblocks.contracts.flight.AircraftCreated;
import buildingblocks.testbase.TestBase;
import io.bookingmicroservices.flight.aircrafts.exceptions.AircraftAlreadyExistException;
import io.bookingmicroservices.flight.aircrafts.features.createaircraft.CreateAircraftCommand;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class CreateAircraftTests extends TestBase {

  @Test
  void should_create_aircraft_and_publish_aircraft_created() {
    fixture.send(new CreateAircraftCommand(UUID.randomUUID(), "Airbus 321", "A321", 2015));

    assertThat(fixture.messageIsPublished(AircraftCreated.class)).isTrue();
  }

  @Test
  void should_reject_a_second_aircraft_with_the_same_model() {
    fixture.send(new CreateAircraftCommand(UUID.randomUUID(), "Airbus 321", "A321", 2015));

    assertThatThrownBy(() -> fixture.send(new CreateAircraftCommand(UUID.randomUUID(), "Airbus 321neo", "A321", 2018)))
      .isInstanceOf(AircraftAlreadyExistException.class);
  }
}
