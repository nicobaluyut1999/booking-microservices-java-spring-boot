package io.bookingmicroservices.flight.unittest.seats.features;

import buildingblocks.core.event.DomainEventsContext;
import buildingblocks.testbase.UnitTestBase;
import io.bookingmicroservices.flight.data.jpa.entities.SeatEntity;
import io.bookingmicroservices.flight.data.jpa.repositories.SeatRepository;
import io.bookingmicroservices.flight.seats.dtos.SeatDto;
import io.bookingmicroservices.flight.seats.enums.SeatClass;
import io.bookingmicroservices.flight.seats.enums.SeatType;
import io.bookingmicroservices.flight.seats.exceptions.SeatAlreadyExistException;
import io.bookingmicroservices.flight.seats.exceptions.SeatNumberAlreadyReservedException;
import io.bookingmicroservices.flight.seats.features.createseat.CrateSeatCommandHandler;
import io.bookingmicroservices.flight.seats.features.createseat.CreateSeatCommand;
import io.bookingmicroservices.flight.seats.features.reserveseat.ReserveSeatCommand;
import io.bookingmicroservices.flight.seats.features.reserveseat.ReserveSeatCommandHandler;
import io.bookingmicroservices.flight.seats.features.reserveseat.SeatReservedDomainEvent;
import io.bookingmicroservices.flight.seats.models.Seat;
import io.bookingmicroservices.flight.seats.valueobjects.FlightId;
import io.bookingmicroservices.flight.seats.valueobjects.SeatId;
import io.bookingmicroservices.flight.seats.valueobjects.SeatNumber;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class SeatTests extends UnitTestBase {

  private static final UUID FLIGHT_ID = UUID.randomUUID();

  @Mock
  private SeatRepository seatRepository;

  @AfterEach
  void clearDomainEvents() {
    DomainEventsContext.clear();
  }

  @Test
  void reserving_a_seat_marks_it_unavailable_and_raises_seat_reserved() {
    Seat seat = new Seat(new SeatId(UUID.randomUUID()), new SeatNumber("12A"), SeatType.Window, SeatClass.Economy,
      new FlightId(FLIGHT_ID));

    seat.reserveSeat();

    assertThat(seat.isDeleted()).isTrue();
    assertThat(seat.getDomainEvents()).singleElement().isInstanceOf(SeatReservedDomainEvent.class);
  }

  @Test
  void reserve_seat_saves_the_seat_as_reserved() {
    SeatEntity available = seatEntity("12A", false);
    when(seatRepository.findSeatByFlightIdAndSeatNumberAndIsDeletedFalse(new FlightId(FLIGHT_ID), new SeatNumber("12A")))
      .thenReturn(available);
    when(seatRepository.save(any(SeatEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

    SeatDto result = new ReserveSeatCommandHandler(seatRepository).handle(new ReserveSeatCommand("12A", FLIGHT_ID));

    ArgumentCaptor<SeatEntity> saved = ArgumentCaptor.forClass(SeatEntity.class);
    verify(seatRepository).save(saved.capture());
    assertThat(saved.getValue().isDeleted()).isTrue();
    assertThat(saved.getValue().getVersion()).isEqualTo(available.getVersion());
    assertThat(result.seatNumber()).isEqualTo("12A");
  }

  @Test
  void reserving_an_unavailable_seat_is_rejected() {
    when(seatRepository.findSeatByFlightIdAndSeatNumberAndIsDeletedFalse(any(), any())).thenReturn(null);

    assertThatThrownBy(() -> new ReserveSeatCommandHandler(seatRepository).handle(new ReserveSeatCommand("12A", FLIGHT_ID)))
      .isInstanceOf(SeatNumberAlreadyReservedException.class);
    verify(seatRepository, never()).save(any());
  }

  @Test
  void creating_a_seat_number_that_already_exists_on_the_flight_is_rejected() {
    CreateSeatCommand command = new CreateSeatCommand(UUID.randomUUID(), "12A", SeatType.Window, SeatClass.Economy, FLIGHT_ID);
    when(seatRepository.findSeatByIdAndIsDeletedFalse(command.id())).thenReturn(null);
    when(seatRepository.existsByFlightIdAndSeatNumber(new FlightId(FLIGHT_ID), new SeatNumber("12A"))).thenReturn(true);

    assertThatThrownBy(() -> new CrateSeatCommandHandler(seatRepository).handle(command))
      .isInstanceOf(SeatAlreadyExistException.class);
    verify(seatRepository, never()).save(any());
  }

  private static SeatEntity seatEntity(String seatNumber, boolean reserved) {
    return new SeatEntity(UUID.randomUUID(), new SeatNumber(seatNumber), SeatType.Window, SeatClass.Economy,
      new FlightId(FLIGHT_ID), LocalDateTime.now(), 1L, null, null, 3L, reserved);
  }
}
