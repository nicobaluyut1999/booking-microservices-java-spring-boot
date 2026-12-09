# Domain-driven design

Each service models its domain with aggregates and value objects that are separate from the persistence model. The
domain types live under the feature folders (`models`, `valueobjects`, `enums`, `exceptions`); the JPA entities and
MongoDB documents live under `data/`. Explicit `Mappings` classes convert between them.

## Aggregates and value objects

| Service | Aggregate root | Value objects | Invariants enforced in code |
|---|---|---|---|
| Flight | `Aircraft` | `AircraftId`, `Name`, `Model`, `ManufacturingYear` | Non-empty values |
| Flight | `Airport` | `AirportId`, `Name`, `Code`, `Address` | Non-empty values; airport code unique among active airports (database) |
| Flight | `Flight` | `FlightId`, `FlightNumber`, `DepartureDate`, `ArriveDate`, `FlightDate`, `DurationMinutes`, `Price` | Non-empty values, non-negative price and duration |
| Flight | `Seat` | `SeatId`, `SeatNumber`, `FlightId` | Seat number unique per flight (handler check and database index); a reserved seat cannot be reserved again |
| Passenger | `Passenger` | `PassengerId`, `Name`, `PassportNumber`, `Age` | Passport number unique among active passengers (handler check and database index) |
| Booking | `Booking` | `BookingId`, `PassengerInfo`, `Trip` | One active booking per passenger and flight (handler check and database index) |

Value objects validate their input in the constructor with
[`ValidationUtils`](../../src/buildingblocks/src/main/java/buildingblocks/utils/validation/ValidationUtils.java), so an
invalid value cannot be constructed. They are JPA `@Embeddable`s, which means repository queries must pass the value
object, not its raw value (for example `findPassengerByPassportNumberAndIsDeletedFalse(PassportNumber)`).

## Domain events

Aggregates record what happened through domain events, for example `Seat.reserveSeat()`:

```java
public void reserveSeat() {
    this.isDeleted = true;
    this.addDomainEvent(new SeatReservedDomainEvent(...));
}
```

[`AggregateRoot`](../../src/buildingblocks/src/main/java/buildingblocks/core/model/AggregateRoot.java) keeps the events
per instance and registers the aggregate with
[`DomainEventsContext`](../../src/buildingblocks/src/main/java/buildingblocks/core/event/DomainEventsContext.java), a
per-thread registry. The mediator's transaction behavior collects the events from that registry when the handler
returns, and each service's `EventMapper` turns every domain event into:

- an **integration event** (contract in `buildingblocks.contracts`), stored as an outbox record and later published
  to RabbitMQ, and/or
- an **internal command** (for example `ReserveSeatMongoCommand`), stored as an internal record and later executed to
  update the MongoDB read model.

Both are written in the same database transaction as the aggregate change, so they are never lost or published for a
change that was rolled back. See [Event-driven architecture](event-driven-architecture.md).

## Soft deletes and reservation state

Entities inherit `isDeleted` from `BaseEntity`. Deleting a flight sets the flag rather than removing the row. The
`Seat` aggregate reuses the same flag to mean *reserved*: a reserved seat is a seat with `isDeleted = true`, and the
available-seats query filters on `isDeleted = false`. This is inherited from the original design; a dedicated
`reserved` state would be clearer and is listed as technical debt in the audit.

## Concurrency

`BaseEntity` carries a JPA `@Version` column, so concurrent updates of the same aggregate fail with an optimistic
locking exception instead of overwriting each other. Two concurrent reservations of the same seat therefore cannot
both succeed: the second one fails with a conflict (HTTP 409, or gRPC `ABORTED` to the booking service).
Uniqueness rules that span aggregates (one booking per passenger and flight, one seat number per flight, one active
passenger per passport) are enforced by unique indexes, because a check-then-insert in the handler alone is not
safe under concurrency.
