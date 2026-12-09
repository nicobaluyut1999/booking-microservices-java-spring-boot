package io.bookingmicroservices.flight.data.jpa.repositories;

import io.bookingmicroservices.flight.airports.features.Mappings;
import io.bookingmicroservices.flight.airports.models.Airport;
import io.bookingmicroservices.flight.data.jpa.entities.AirportEntity;
import io.bookingmicroservices.flight.airports.valueobjects.Code;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.UUID;


@Repository
public interface AirportRepository extends JpaRepository<AirportEntity, UUID> {
  // code is an embedded value object, so the query parameter must be one too.
  AirportEntity findAirportByCodeAndIsDeletedFalse(Code code);
}
