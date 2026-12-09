package io.bookingmicroservices.flight.data.jpa.repositories;

import io.bookingmicroservices.flight.aircrafts.features.Mappings;
import io.bookingmicroservices.flight.aircrafts.models.Aircraft;
import io.bookingmicroservices.flight.data.jpa.entities.AircraftEntity;
import io.bookingmicroservices.flight.aircrafts.valueobjects.Model;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface AircraftRepository extends JpaRepository<AircraftEntity, UUID> {
  // model is an embedded value object, so the query parameter must be one too.
  AircraftEntity findAircraftByModelAndIsDeletedFalse(Model model);
}
