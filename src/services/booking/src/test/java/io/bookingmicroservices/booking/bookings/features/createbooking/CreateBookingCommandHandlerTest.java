package io.bookingmicroservices.booking.bookings.features.createbooking;

import buildingblocks.core.event.DomainEvent;
import buildingblocks.core.event.DomainEventsContext;
import com.google.protobuf.Timestamp;
import flight.Flight;
import flight.FlightServiceGrpc;
import io.bookingmicroservices.booking.bookings.dtos.BookingDto;
import io.bookingmicroservices.booking.bookings.exceptions.BookingAlreadyExistException;
import io.bookingmicroservices.booking.bookings.exceptions.FlightNotFoundException;
import io.bookingmicroservices.booking.bookings.exceptions.PassengerNotFoundException;
import io.bookingmicroservices.booking.bookings.exceptions.SeatNumberIsNotAvailableException;
import io.bookingmicroservices.booking.data.jpa.entities.BookingEntity;
import io.bookingmicroservices.booking.data.jpa.repositories.BookingRepository;
import io.grpc.Status;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.DataIntegrityViolationException;
import passenger.Passenger;
import passenger.PassengerServiceGrpc;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the booking workflow. The gRPC stubs and the repository are mocked; the database constraint and the
 * real gRPC transport are covered by integration tests.
 */
class CreateBookingCommandHandlerTest {

    private static final UUID FLIGHT_ID = UUID.randomUUID();
    private static final UUID PASSENGER_ID = UUID.randomUUID();

    private FlightServiceGrpc.FlightServiceBlockingStub flightService;
    private PassengerServiceGrpc.PassengerServiceBlockingStub passengerService;
    private BookingRepository bookingRepository;
    private CreateBookingCommandHandler handler;
    private CreateBookingCommand command;

    @BeforeEach
    void setUp() {
        flightService = mock(FlightServiceGrpc.FlightServiceBlockingStub.class);
        passengerService = mock(PassengerServiceGrpc.PassengerServiceBlockingStub.class);
        bookingRepository = mock(BookingRepository.class);
        handler = new CreateBookingCommandHandler(flightService, passengerService, bookingRepository);
        command = new CreateBookingCommand(UUID.randomUUID(), PASSENGER_ID, FLIGHT_ID, "Window seat please");

        when(bookingRepository.saveAndFlush(any(BookingEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @AfterEach
    void clearDomainEvents() {
        DomainEventsContext.clear();
    }

    @Test
    void booksTheFirstAvailableSeatAtTheFlightPrice() {
        givenFlight(149.5);
        givenPassenger("Jane Doe");
        givenAvailableSeats("12A", "12B");

        BookingDto booking = handler.handle(command);

        assertThat(booking.id()).isEqualTo(command.id());
        assertThat(booking.passengerId()).isEqualTo(PASSENGER_ID);
        assertThat(booking.name()).isEqualTo("Jane Doe");
        assertThat(booking.flightId()).isEqualTo(FLIGHT_ID);
        assertThat(booking.seatNumber()).isEqualTo("12A");
        assertThat(booking.price()).isEqualByComparingTo(new BigDecimal("149.5"));

        ArgumentCaptor<Flight.ReserveSeatRequestDto> reservation = ArgumentCaptor.forClass(Flight.ReserveSeatRequestDto.class);
        verify(flightService).reserveSeat(reservation.capture());
        assertThat(reservation.getValue().getFlightId()).isEqualTo(FLIGHT_ID.toString());
        assertThat(reservation.getValue().getSeatNumber()).isEqualTo("12A");
    }

    @Test
    void raisesBookingCreatedDomainEvent() {
        givenFlight(100);
        givenPassenger("Jane Doe");
        givenAvailableSeats("12A");

        handler.handle(command);

        List<DomainEvent> events = DomainEventsContext.getDomainEvents();
        assertThat(events).singleElement().isInstanceOf(BookingCreatedDomainEvent.class);
    }

    @Test
    void savesTheBookingBeforeReservingTheSeat() {
        givenFlight(100);
        givenPassenger("Jane Doe");
        givenAvailableSeats("12A");

        handler.handle(command);

        InOrder order = inOrder(bookingRepository, flightService);
        order.verify(bookingRepository).saveAndFlush(any(BookingEntity.class));
        order.verify(flightService).reserveSeat(any());
    }

    @Test
    void duplicateBookingIsRejectedBeforeAnyRemoteCall() {
        when(bookingRepository.existsByPassengerInfo_PassengerIdAndTrip_FlightIdAndIsDeletedFalse(PASSENGER_ID, FLIGHT_ID))
                .thenReturn(true);

        assertThatThrownBy(() -> handler.handle(command)).isInstanceOf(BookingAlreadyExistException.class);

        verifyNoInteractions(flightService, passengerService);
        verify(bookingRepository, never()).saveAndFlush(any());
    }

    @Test
    void concurrentDuplicateDetectedByTheUniqueIndexDoesNotReserveASeat() {
        givenFlight(100);
        givenPassenger("Jane Doe");
        givenAvailableSeats("12A");
        when(bookingRepository.saveAndFlush(any(BookingEntity.class)))
                .thenThrow(new DataIntegrityViolationException("ux_bookings_passenger_flight_active"));

        assertThatThrownBy(() -> handler.handle(command)).isInstanceOf(BookingAlreadyExistException.class);

        verify(flightService, never()).reserveSeat(any());
    }

    @Test
    void unknownFlightIsReportedAsFlightNotFound() {
        when(flightService.getById(any())).thenThrow(Status.NOT_FOUND.withDescription("Flight not found").asRuntimeException());

        assertThatThrownBy(() -> handler.handle(command)).isInstanceOf(FlightNotFoundException.class);

        verifyNoInteractions(passengerService);
        verify(bookingRepository, never()).saveAndFlush(any());
    }

    @Test
    void unknownPassengerIsReportedAsPassengerNotFound() {
        givenFlight(100);
        when(passengerService.getById(any())).thenThrow(Status.NOT_FOUND.asRuntimeException());

        assertThatThrownBy(() -> handler.handle(command)).isInstanceOf(PassengerNotFoundException.class);

        verify(bookingRepository, never()).saveAndFlush(any());
        verify(flightService, never()).reserveSeat(any());
    }

    @Test
    void unavailableFlightServiceIsNotMistakenForNotFound() {
        when(flightService.getById(any())).thenThrow(Status.UNAVAILABLE.asRuntimeException());

        assertThatThrownBy(() -> handler.handle(command))
                .isInstanceOf(io.grpc.StatusRuntimeException.class)
                .satisfies(ex -> assertThat(((io.grpc.StatusRuntimeException) ex).getStatus().getCode())
                        .isEqualTo(Status.Code.UNAVAILABLE));
    }

    @Test
    void fullyBookedFlightIsRejected() {
        givenFlight(100);
        givenPassenger("Jane Doe");
        givenAvailableSeats();

        assertThatThrownBy(() -> handler.handle(command)).isInstanceOf(SeatNumberIsNotAvailableException.class);

        verify(bookingRepository, never()).saveAndFlush(any());
        verify(flightService, never()).reserveSeat(any());
    }

    @Test
    void failedSeatReservationPropagatesSoTheTransactionRollsBack() {
        givenFlight(100);
        givenPassenger("Jane Doe");
        givenAvailableSeats("12A");
        when(flightService.reserveSeat(any()))
                .thenThrow(Status.ALREADY_EXISTS.withDescription("Seat already reserved").asRuntimeException());

        assertThatThrownBy(() -> handler.handle(command)).isInstanceOf(io.grpc.StatusRuntimeException.class);
    }

    private void givenFlight(double price) {
        when(flightService.getById(any())).thenReturn(Flight.FlightResponseDto.newBuilder()
                .setId(FLIGHT_ID.toString())
                .setFlightNumber("BD467")
                .setAircraftId(UUID.randomUUID().toString())
                .setDepartureAirportId(UUID.randomUUID().toString())
                .setArriveAirportId(UUID.randomUUID().toString())
                .setFlightDate(Timestamp.newBuilder().setSeconds(1_800_000_000L).build())
                .setPrice(price)
                .build());
    }

    private void givenPassenger(String name) {
        when(passengerService.getById(any())).thenReturn(Passenger.PassengerResponseDto.newBuilder()
                .setId(PASSENGER_ID.toString())
                .setName(name)
                .build());
    }

    private void givenAvailableSeats(String... seatNumbers) {
        Flight.GetAvailableSeatsResponseDto.Builder response = Flight.GetAvailableSeatsResponseDto.newBuilder();
        for (String seatNumber : seatNumbers) {
            response.addSeatsDto(Flight.SeatResponseDto.newBuilder()
                    .setId(UUID.randomUUID().toString())
                    .setFlightId(FLIGHT_ID.toString())
                    .setSeatNumber(seatNumber));
        }
        when(flightService.getAvailableSeats(any())).thenReturn(response.build());
    }
}
