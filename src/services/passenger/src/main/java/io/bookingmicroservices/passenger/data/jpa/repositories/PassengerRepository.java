package io.bookingmicroservices.passenger.data.jpa.repositories;

import io.bookingmicroservices.passenger.data.jpa.entities.PassengerEntity;
import io.bookingmicroservices.passenger.passengers.valueobjects.PassportNumber;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.UUID;


@Repository
public interface PassengerRepository extends JpaRepository<PassengerEntity, UUID> {
    // passportNumber is an embedded value object, so the query parameter must be one too.
    PassengerEntity findPassengerByPassportNumberAndIsDeletedFalse(PassportNumber passportNumber);
}
