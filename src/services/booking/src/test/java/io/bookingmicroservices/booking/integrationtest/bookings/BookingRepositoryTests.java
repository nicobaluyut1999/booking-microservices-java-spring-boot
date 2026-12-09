package io.bookingmicroservices.booking.integrationtest.bookings;

import buildingblocks.testbase.TestBase;
import io.bookingmicroservices.booking.bookings.valueobjects.PassengerInfo;
import io.bookingmicroservices.booking.bookings.valueobjects.Trip;
import io.bookingmicroservices.booking.data.jpa.entities.BookingEntity;
import io.bookingmicroservices.booking.data.jpa.repositories.BookingRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Duplicate-booking protection at the database level: the unique index on (passenger_id, flight_id) for active
 * bookings catches concurrent requests that both passed the handler's existence check.
 */
public class BookingRepositoryTests extends TestBase {

    private final UUID passengerId = UUID.randomUUID();
    private final UUID flightId = UUID.randomUUID();

    @Autowired
    private BookingRepository bookingRepository;

    @Test
    void should_detect_an_active_booking_for_the_same_passenger_and_flight() {
        bookingRepository.saveAndFlush(booking("12A", false));

        assertThat(bookingRepository.existsByPassengerInfo_PassengerIdAndTrip_FlightIdAndIsDeletedFalse(passengerId, flightId))
                .isTrue();
        assertThat(bookingRepository.existsByPassengerInfo_PassengerIdAndTrip_FlightIdAndIsDeletedFalse(passengerId, UUID.randomUUID()))
                .isFalse();
    }

    @Test
    void should_reject_a_second_active_booking_for_the_same_passenger_and_flight() {
        bookingRepository.saveAndFlush(booking("12A", false));

        assertThatThrownBy(() -> bookingRepository.saveAndFlush(booking("12B", false)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void should_allow_rebooking_after_a_booking_was_deleted() {
        bookingRepository.saveAndFlush(booking("12A", true));

        bookingRepository.saveAndFlush(booking("12B", false));

        assertThat(bookingRepository.existsByPassengerInfo_PassengerIdAndTrip_FlightIdAndIsDeletedFalse(passengerId, flightId))
                .isTrue();
    }

    private BookingEntity booking(String seatNumber, boolean deleted) {
        Trip trip = new Trip(flightId, "BD467", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                LocalDateTime.now().plusDays(7), new BigDecimal("149.50"), "test booking", seatNumber);
        return new BookingEntity(UUID.randomUUID(), new PassengerInfo(passengerId, "Jane Doe"), trip,
                LocalDateTime.now(), null, null, null, null, deleted);
    }
}
