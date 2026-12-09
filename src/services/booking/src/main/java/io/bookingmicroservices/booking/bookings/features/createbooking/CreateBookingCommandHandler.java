package io.bookingmicroservices.booking.bookings.features.createbooking;

import buildingblocks.mediator.abstractions.commands.ICommandHandler;
import buildingblocks.utils.protobuf.ProtobufUtils;
import flight.Flight;
import flight.FlightServiceGrpc;
import io.bookingmicroservices.booking.bookings.dtos.BookingDto;
import io.bookingmicroservices.booking.bookings.exceptions.BookingAlreadyExistException;
import io.bookingmicroservices.booking.bookings.exceptions.FlightNotFoundException;
import io.bookingmicroservices.booking.bookings.exceptions.PassengerNotFoundException;
import io.bookingmicroservices.booking.bookings.exceptions.SeatNumberIsNotAvailableException;
import io.bookingmicroservices.booking.bookings.features.Mappings;
import io.bookingmicroservices.booking.bookings.modles.Booking;
import io.bookingmicroservices.booking.bookings.valueobjects.BookingId;
import io.bookingmicroservices.booking.bookings.valueobjects.PassengerInfo;
import io.bookingmicroservices.booking.bookings.valueobjects.Trip;
import io.bookingmicroservices.booking.data.jpa.entities.BookingEntity;
import io.bookingmicroservices.booking.data.jpa.repositories.BookingRepository;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import passenger.Passenger;
import passenger.PassengerServiceGrpc;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.function.Supplier;

import static io.bookingmicroservices.booking.bookings.features.Mappings.*;

/**
 * Books the first available seat of a flight for a passenger.
 *
 * <p>Runs inside the mediator's transaction. The order of steps is deliberate:
 * <ol>
 *   <li>Reject a duplicate (same passenger, same flight) locally, before any remote call.</li>
 *   <li>Read the flight, the passenger and the available seats from the flight and passenger services (gRPC).</li>
 *   <li>Insert and flush the booking. A concurrent duplicate fails here on the unique index
 *       {@code ux_bookings_passenger_flight_active}, before any remote side effect.</li>
 *   <li>Reserve the seat in the flight service as the last step. If the reservation fails (for example the seat was
 *       taken a moment earlier), the exception rolls back the booking and its outbox records.</li>
 * </ol>
 * The remaining gap is a failure of the local commit after a successful reservation, which would leave the seat
 * reserved without a booking. Closing it needs a compensating action (a saga); see docs/architecture/synchronous-communication.md.
 */
@Service
public class CreateBookingCommandHandler implements ICommandHandler<CreateBookingCommand, BookingDto> {

    private final FlightServiceGrpc.FlightServiceBlockingStub flightServiceBlockingStub;
    private final PassengerServiceGrpc.PassengerServiceBlockingStub passengerServiceBlockingStub;
    private final BookingRepository bookingRepository;

    public CreateBookingCommandHandler(
            FlightServiceGrpc.FlightServiceBlockingStub flightServiceBlockingStub,
            PassengerServiceGrpc.PassengerServiceBlockingStub passengerServiceBlockingStub,
            BookingRepository bookingRepository) {
        this.flightServiceBlockingStub = flightServiceBlockingStub;
        this.passengerServiceBlockingStub = passengerServiceBlockingStub;
        this.bookingRepository = bookingRepository;
    }

    @Override
    public BookingDto handle(CreateBookingCommand command) {
        if (bookingRepository.existsByPassengerInfo_PassengerIdAndTrip_FlightIdAndIsDeletedFalse(
                command.passengerId(), command.flightId())) {
            throw new BookingAlreadyExistException();
        }

        Flight.FlightResponseDto flight = getOrThrowIfNotFound(
                () -> flightServiceBlockingStub.getById(toFlightGetByIdRequestDto(command)),
                FlightNotFoundException::new);

        Passenger.PassengerResponseDto passenger = getOrThrowIfNotFound(
                () -> passengerServiceBlockingStub.getById(toPassengerGetByIdRequestDto(command)),
                PassengerNotFoundException::new);

        Flight.SeatResponseDto seat = flightServiceBlockingStub
                .getAvailableSeats(toGetAvailableSeatsResponseDto(command))
                .getSeatsDtoList()
                .stream()
                .findFirst()
                .orElseThrow(SeatNumberIsNotAvailableException::new);

        Booking booking = Booking.create(
                new BookingId(command.id()),
                new PassengerInfo(command.passengerId(), passenger.getName()),
                new Trip(
                        command.flightId(),
                        flight.getFlightNumber(),
                        UUID.fromString(flight.getAircraftId()),
                        UUID.fromString(flight.getDepartureAirportId()),
                        UUID.fromString(flight.getArriveAirportId()),
                        ProtobufUtils.toLocalDateTime(flight.getFlightDate()),
                        BigDecimal.valueOf(flight.getPrice()),
                        command.description(),
                        seat.getSeatNumber()));

        BookingEntity createdBooking;
        try {
            createdBooking = bookingRepository.saveAndFlush(Mappings.toBookingEntity(booking));
        } catch (DataIntegrityViolationException ex) {
            // Lost the race against a concurrent request for the same passenger and flight.
            throw new BookingAlreadyExistException();
        }

        flightServiceBlockingStub.reserveSeat(toReserveSeatRequestDto(flight.getId(), seat.getSeatNumber()));

        return toBookingDto(createdBooking);
    }

    /**
     * Calls a downstream service and turns its {@code NOT_FOUND} status into this service's own exception, so the
     * client sees "Flight not found" from the booking API rather than a transport-level error.
     */
    private static <T> T getOrThrowIfNotFound(Supplier<T> call, Supplier<? extends RuntimeException> notFound) {
        try {
            return call.get();
        } catch (StatusRuntimeException ex) {
            if (ex.getStatus().getCode() == Status.Code.NOT_FOUND) {
                throw notFound.get();
            }
            throw ex;
        }
    }
}
