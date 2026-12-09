package io.bookingmicroservices.flight.integrationtest.seats.features;

import buildingblocks.contracts.flight.SeatReserved;
import buildingblocks.testbase.TestBase;
import io.bookingmicroservices.flight.seats.dtos.SeatDto;
import io.bookingmicroservices.flight.seats.enums.SeatClass;
import io.bookingmicroservices.flight.seats.enums.SeatType;
import io.bookingmicroservices.flight.seats.exceptions.SeatAlreadyExistException;
import io.bookingmicroservices.flight.seats.exceptions.SeatNumberAlreadyReservedException;
import io.bookingmicroservices.flight.seats.features.createseat.CreateSeatCommand;
import io.bookingmicroservices.flight.seats.features.getavailableseats.GetAvailableSeatsQuery;
import io.bookingmicroservices.flight.seats.features.reserveseat.ReserveSeatCommand;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class ReserveSeatTests extends TestBase {

  private final UUID flightId = UUID.randomUUID();

  @Test
  void should_reserve_seat_and_publish_seat_reserved() {
    createSeat("12A");

    SeatDto reserved = fixture.send(new ReserveSeatCommand("12A", flightId));

    assertThat(reserved.seatNumber()).isEqualTo("12A");
    assertThat(fixture.messageIsPublished(SeatReserved.class)).isTrue();
  }

  @Test
  void should_not_reserve_the_same_seat_twice() {
    createSeat("12A");
    fixture.send(new ReserveSeatCommand("12A", flightId));

    assertThatThrownBy(() -> fixture.send(new ReserveSeatCommand("12A", flightId)))
      .isInstanceOf(SeatNumberAlreadyReservedException.class);
  }

  @Test
  void should_reject_a_duplicate_seat_number_on_the_same_flight() {
    createSeat("12A");

    assertThatThrownBy(() -> createSeat("12A")).isInstanceOf(SeatAlreadyExistException.class);
  }

  @Test
  void should_remove_reserved_seat_from_the_available_seats_read_model() {
    createSeat("12A");
    createSeat("12B");
    // The read model (MongoDB) is updated asynchronously by internal commands.
    assertThat(fixture.waitFor(() -> seatNumbers(availableSeats()).containsAll(List.of("12A", "12B")))).isTrue();

    fixture.send(new ReserveSeatCommand("12A", flightId));

    assertThat(fixture.waitFor(() -> seatNumbers(availableSeats()).equals(List.of("12B")))).isTrue();
  }

  private void createSeat(String seatNumber) {
    fixture.send(new CreateSeatCommand(UUID.randomUUID(), seatNumber, SeatType.Window, SeatClass.Economy, flightId));
  }

  private List<SeatDto> availableSeats() {
    return fixture.send(new GetAvailableSeatsQuery(flightId));
  }

  private static List<String> seatNumbers(List<SeatDto> seats) {
    return seats.stream().map(SeatDto::seatNumber).sorted().toList();
  }
}
