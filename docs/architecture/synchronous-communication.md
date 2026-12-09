# Synchronous communication

The booking service calls the flight and passenger services over **gRPC** (grpc-java 1.57 through
`net.devh` grpc-spring-boot-starter 3.1). gRPC is used where the booking service needs an answer before it can
continue: reading the flight, the passenger and the available seats, and reserving a seat.

## Contracts

| Service | Proto | RPCs |
|---|---|---|
| Flight | [`flight.proto`](../../src/services/flight/src/main/proto/flight.proto) | `GetById`, `GetAvailableSeats`, `ReserveSeat` |
| Passenger | [`passenger.proto`](../../src/services/passenger/src/main/proto/passenger.proto) | `GetById` |

The booking service has copies of both files in `src/services/booking/src/main/proto` and generates client stubs
from them at build time. A change to a server's proto file must be copied to the booking service by hand.

## Clients

[`GrpcClientsConfiguration`](../../src/services/booking/src/main/java/io/bookingmicroservices/booking/grpcclient/GrpcClientsConfiguration.java)
creates one `ManagedChannel` per downstream service from `grpc.client.<name>.address`
(`static://localhost:9092` and `static://localhost:9093` in the dev profile) and closes it on shutdown. Every call
gets a **deadline** (`booking.grpc.deadline`, default 5 s), so a slow or hung service fails the request instead of
holding a request thread indefinitely.

## Error mapping

| Where | Mapping |
|---|---|
| Flight / passenger server | [`GrpcExceptionAdvice`](../../src/buildingblocks/src/main/java/buildingblocks/grpc/GrpcExceptionAdvice.java): `NotFoundException` → `NOT_FOUND`, `ConflictException` → `ALREADY_EXISTS`, `BadRequestException` → `INVALID_ARGUMENT`, optimistic locking → `ABORTED`, anything else → `INTERNAL` with a generic description |
| Booking handler | `NOT_FOUND` from `GetById` → `FlightNotFoundException` / `PassengerNotFoundException` (HTTP 404) |
| Booking HTTP API | [`CustomProblemDetailsHandler`](../../src/buildingblocks/src/main/java/buildingblocks/problemdetails/CustomProblemDetailsHandler.java): `ALREADY_EXISTS`/`ABORTED`/`FAILED_PRECONDITION` → 409, `INVALID_ARGUMENT` → 400, `UNAVAILABLE`/`DEADLINE_EXCEEDED` → 503, other codes → 502 |

## Booking creation workflow

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant B as Booking service
    participant DB as booking_write
    participant F as Flight service (gRPC)
    participant P as Passenger service (gRPC)

    C->>B: POST /api/v1/booking (passengerId, flightId, description)
    B->>B: validate command, BEGIN transaction
    B->>DB: active booking for (passengerId, flightId)?
    alt exists
        B-->>C: 409 Booking already exists
    end
    B->>F: GetById(flightId)
    F-->>B: flight (or NOT_FOUND → 404)
    B->>P: GetById(passengerId)
    P-->>B: passenger (or NOT_FOUND → 404)
    B->>F: GetAvailableSeats(flightId)
    F-->>B: seats (empty → 404 no seat available)
    B->>DB: INSERT booking (first available seat, flight price) + flush
    Note over B,DB: unique index ux_bookings_passenger_flight_active<br/>rejects a concurrent duplicate (409)
    B->>F: ReserveSeat(flightId, seatNumber)
    alt reservation fails
        F-->>B: ALREADY_EXISTS / ABORTED / error
        B->>DB: ROLLBACK (booking and outbox records discarded)
        B-->>C: 409 or 5xx
    else reserved
        B->>DB: INSERT outbox (BookingCreated) + internal (read model), COMMIT
        B-->>C: 200 BookingDto
    end
```

The order is deliberate: everything that can be rejected locally or cheaply happens before the only remote side
effect (the reservation), and the reservation is the last step before commit.

## Known gaps

- **No compensation.** If the booking transaction fails to commit after `ReserveSeat` succeeded (for example the
  database connection drops at that moment), the seat stays reserved without a booking. Closing this gap needs a
  saga: either an outbox-driven reservation with a compensating `ReleaseSeat` command, or a reservation with expiry
  that is confirmed by a `BookingCreated` event. Neither is implemented.
- **Seat availability comes from the read model.** `GetAvailableSeats` reads MongoDB, which lags the write model
  slightly. A seat that was just reserved can still be offered; the reservation then fails with a conflict and the
  booking is rolled back, so this costs a retry, not a double booking.
- **No transport security.** Channels use plaintext and the gRPC servers do not authenticate callers. Anyone who can
  reach ports 9092/9093 can call them, including `ReserveSeat`. In a deployment these ports must stay on a private
  network, or TLS and call credentials must be added.
- **No tracing across the call.** No gRPC instrumentation is configured, so the booking trace and the flight trace
  are not linked.
- **No retries or circuit breaker.** A failed call fails the request.
