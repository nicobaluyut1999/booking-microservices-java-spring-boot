package io.bookingmicroservices.booking.bookings.valueobjects;

import buildingblocks.utils.validation.ValidationUtils;
import jakarta.persistence.Embeddable;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Snapshot of the passenger at booking time. {@code passengerId} identifies the passenger in the passenger service and,
 * together with {@link Trip#getFlightId()}, makes a booking unique.
 */
@Embeddable
@EqualsAndHashCode
@NoArgsConstructor // Required by JPA
@Getter
public class PassengerInfo {
    private UUID passengerId;
    private String name;

    public PassengerInfo(UUID passengerId, String name) {
        ValidationUtils.notBeNullOrEmpty(passengerId);
        ValidationUtils.notBeNullOrEmpty(name);
        this.passengerId = passengerId;
        this.name = name;
    }
}
