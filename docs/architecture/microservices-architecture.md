# Microservices architecture

## Service boundaries

| Service | Owns | Write model (PostgreSQL) | Read model (MongoDB) | Publishes | Consumes |
|---|---|---|---|---|---|
| Flight | Aircraft, airports, flights, seats | `flight_write` | `flight_read` | `AircraftCreated`, `AirportCreated`, `FlightCreated`, `FlightUpdated`, `FlightDeleted`, `SeatCreated`, `SeatReserved` | none |
| Passenger | Passengers | `passenger_write` | `passenger_read` | `PassengerCreated` | `FlightUpdated` |
| Booking | Bookings | `booking_write` | `booking_read` | `BookingCreated` | none |

The integration-event contracts are Java records in
[`buildingblocks/contracts`](../../src/buildingblocks/src/main/java/buildingblocks/contracts), shared as a library by
all services. Only `FlightUpdated` currently has a consumer (the passenger service logs it); the other events are
published so that new consumers can subscribe without changes to the publisher.

Services never read each other's databases. The booking service gets flight and passenger data through the gRPC
APIs of those services and keeps a copy (flight number, price, seat, passenger name) in its own booking record.

## HTTP API

All endpoints require a JWT with the `ADMIN` authority (see [Authentication and authorization](authentication-and-authorization.md)).

| Method and path | Service | Handler |
|---|---|---|
| `POST /api/v1/flight/aircraft` | Flight | Create aircraft |
| `POST /api/v1/flight/airport` | Flight | Create airport |
| `POST /api/v1/flight` | Flight | Create flight |
| `PUT /api/v1/flight/{id}` | Flight | Update flight |
| `DELETE /api/v1/flight/{id}` | Flight | Delete flight (soft delete) |
| `GET /api/v1/flight` | Flight | Available flights (read model) |
| `GET /api/v1/flight/{id}` | Flight | Flight by id (read model) |
| `POST /api/v1/flight/seat` | Flight | Create seat |
| `GET /api/v1/flight/get-available-seats/{flightId}` | Flight | Available seats (read model) |
| `POST /api/v1/flight/reserve-seat` | Flight | Reserve seat |
| `POST /api/v1/passenger` | Passenger | Create passenger |
| `GET /api/v1/passenger/{id}` | Passenger | Passenger by id (read model) |
| `POST /api/v1/booking` | Booking | Create booking |

Each service also serves Swagger UI at `/swagger-ui/index.html` and the OpenAPI document at `/v3/api-docs`
(springdoc), without authentication.

## gRPC API

| Service | RPC | Used by |
|---|---|---|
| `flight.FlightService` | `GetById`, `GetAvailableSeats`, `ReserveSeat` | Booking |
| `passenger.PassengerService` | `GetById` | Booking |

The `.proto` files live in each service's `src/main/proto`; the booking service keeps its own copies to generate the
client stubs. See [Synchronous communication](synchronous-communication.md).

## API gateway

The gateway ([`application.yml`](../../src/apigateway/src/main/resources/application.yml)) is a Spring Cloud Gateway
(WebFlux) application with three routes:

| Route | Predicate | Target |
|---|---|---|
| `flight-service` | `Path=/api/{version}/flight/**` | `http://localhost:8082` |
| `passenger-service` | `Path=/api/{version}/passenger/**` | `http://localhost:8083` |
| `booking-service` | `Path=/api/{version}/booking/**` | `http://localhost:8084` |

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant GW as API gateway :8081
    participant KC as Keycloak (JWKS)
    participant S as Target service

    C->>GW: POST /api/v1/booking (Authorization: Bearer JWT)
    GW->>KC: fetch signing keys (cached)
    GW->>GW: verify signature and expiry
    alt token missing or invalid
        GW-->>C: 401
    else token valid
        GW->>S: forward request with the Authorization header
        S->>S: verify JWT again, check ADMIN authority
        S-->>GW: response (or 401 / 403 problem details)
        GW-->>C: response
    end
```

Targets are static URLs; there is no service discovery, load balancing, rate limiting or circuit breaking in the gateway.

## Shared building blocks

The services share infrastructure code through the `buildingblocks` module instead of copying it. This is a
deliberate trade-off: upgrading a building block changes every service at once, which keeps the services consistent
but couples their release cycles. The module contains no domain logic.
