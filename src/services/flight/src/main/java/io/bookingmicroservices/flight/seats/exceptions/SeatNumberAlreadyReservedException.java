package io.bookingmicroservices.flight.seats.exceptions;

import buildingblocks.core.exception.ConflictException;

public class SeatNumberAlreadyReservedException extends ConflictException {
  public SeatNumberAlreadyReservedException() {
    super("Seat number already reserved!");
  }
}

