# Testing strategy

Tests use JUnit 5, AssertJ and Mockito; integration and end-to-end tests use Spring Boot Test with real PostgreSQL,
RabbitMQ and MongoDB containers started by Testcontainers. Docker must be running for those.

```bash
./mvnw -B verify                                  # everything (about 5 minutes; the first run pulls images)
./mvnw -B -pl src/buildingblocks verify           # unit tests of the shared library only, no Docker needed
./mvnw -B -pl src/services/flight -am verify -Dtest='ReserveSeatTests' -Dsurefire.failIfNoSpecifiedTests=false
```

## Test types

| Type | Location | Runs against | Purpose |
|---|---|---|---|
| Unit | `*/src/test/.../unittest`, `buildingblocks/src/test`, `booking/.../features` | Mocks, no Spring context | Domain rules, handler decisions, error mapping, retry policy |
| Integration | `*/src/test/.../integrationtest` | Full Spring context + containers, commands sent through the mediator | Persistence, constraints, outbox and inbox against a real broker, read model updates |
| End-to-end | `*/src/test/.../endtoendtest` | Full Spring context + containers, requests through MockMvc | HTTP contract, security (401/403), serialization |

Integration and end-to-end tests extend
[`TestBase`](../../src/buildingblocks/src/main/java/buildingblocks/testbase/TestBase.java), which starts the containers
once per JVM, wires their addresses into the Spring context, activates the `test` profile, runs as a user with the
`ADMIN` authority by default, and after each test truncates all tables, drops the MongoDB database and purges all
queues. [`TestFixture`](../../src/buildingblocks/src/main/java/buildingblocks/testbase/TestFixture.java) sends commands
through the mediator, waits for asynchronous conditions (`waitFor`, `messageIsPublished`, `messageIsDelivered`), and
exposes `JdbcTemplate` and `RabbitAdmin` for assertions.

## What is covered

| Area | Tests |
|---|---|
| Mediator pipeline (validation before transaction, transaction around handler) | `MediatorPipelineTest`, `TransactionPipelineBehaviorTest` |
| Domain events isolated per request thread | `DomainEventsContextTest` |
| Outbox retry policy | `PersistMessageEntityTest` |
| Outbox publishing to the contract exchange, message id = outbox id, poison record does not block others | `OutboxPublishingTests` (flight) |
| Consuming an event published by another service; redelivered message processed once | `FlightUpdatedConsumerTests` (passenger) |
| Booking workflow: duplicate before remote calls, price from flight, first free seat, save before reserve, not-found mapping, no seat, concurrent duplicate, reservation failure | `CreateBookingCommandHandlerTest` |
| Booking uniqueness in the database (index, soft-deleted bookings) | `BookingRepositoryTests` |
| Seat reservation: success publishes `SeatReserved`, double reservation rejected, duplicate seat number rejected, read model drops reserved seat | `ReserveSeatTests`, `SeatTests` |
| Flight, airport, aircraft, passenger creation and duplicate detection | `CreateFlightTests`, `CreateAirportTests`, `CreateAircraftTests`, `CreatePassengerTests` |
| Command validation | `CreateBookingCommandValidatorTest`, aircraft year rule in `CreateAircraftTests` |
| Authentication and authorization: 401 without token, 403 without `ADMIN` | `AuthorizationTests`, `CustomAuthenticationEntryPointTest` |
| HTTP and gRPC error mapping, no internal details in 5xx | `CustomProblemDetailsHandlerTest`, `GrpcExceptionAdviceTest` |

## Not covered

- The gRPC transport between booking and flight/passenger (the handler test mocks the stubs). An in-process gRPC
  test would need the `grpc-inprocess` artifact.
- The API gateway (no tests in the module).
- Real Keycloak tokens: tests use Spring Security's mock users, so token parsing and the Keycloak claim converters are
  not exercised.
- Concurrency of two simultaneous requests (the database constraints that protect against it are tested directly).
- Load, performance and failure injection (broker or database outages).

## Writing tests

- Prefer asserting on observable outcomes (database rows, published messages, HTTP status) over interactions.
- Read-model and messaging assertions are asynchronous; use `fixture.waitFor(...)` instead of `Thread.sleep`.
- Use random ids per test; tables are truncated after each test, but the Spring context and containers are shared.
- Unit tests that create aggregates should call `DomainEventsContext.clear()` in `@AfterEach`, because aggregates
  register their events on the current thread.
