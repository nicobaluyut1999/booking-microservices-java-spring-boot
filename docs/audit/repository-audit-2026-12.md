# Repository audit, December 2026

A review of the code, build, infrastructure and documentation, with the status of each finding after the
remediation work in the same month. Every "Fixed" item is covered by a test or was checked by running the build or
the Compose file, as noted. Nothing here has been verified in a production environment.

**Status values:** Fixed · Mitigated (risk reduced, not removed) · Open (documented, not changed)

## Summary

| Area | Before | After |
|---|---|---|
| Build | Five independent Maven projects, Java 23, no root build, no CI | Aggregator POM with Maven Wrapper, Java 21 LTS, CI on every push and pull request |
| Messaging | Cross-service events could not be delivered; poison messages were requeued forever | Shared topology, publisher confirms, per-message retries with backoff, inbox deduplication, dead-letter queues |
| Consistency | Domain events kept in a static list shared by all requests | Per-request (per-thread) event tracking; outbox written in the command's transaction |
| Data integrity | No uniqueness constraints; booking duplicate check used the wrong key | Unique indexes for bookings, seats, passports, airport codes; concurrent duplicates rejected |
| Error handling | 403 returned for missing tokens, 500 for access denied, internal messages leaked in 500 responses | 401/403/409/503 mapped correctly; generic 5xx bodies |
| Tests | 3 tests in one service, none runnable on current Docker | 78 unit, integration and end-to-end tests across all modules |
| Infrastructure | Keycloak missing from Compose, databases not created, floating `latest` images, port clash | Complete, pinned, health-checked Compose file with realm import and database init |

## Findings

### Messaging and consistency

| # | Finding | Severity | Status |
|---|---|---|---|
| M1 | Domain events were stored in a **static** list on `AggregateRoot`, shared across all aggregates and concurrent requests: one request could dispatch or clear another request's events. | High | Fixed: per-instance events, per-thread `DomainEventsContext`; `DomainEventsContextTest` checks thread isolation |
| M2 | `EventDispatcherImpl` scanned the classpath on every request to find aggregate types. | Medium | Fixed: removed; events come from `DomainEventsContext` |
| M3 | Publishers sent to an exchange nobody declared; consumers bound queues to an exchange named after their own service. **Events never reached other services.** | High | Fixed: `RabbitmqTopology` (one fanout exchange per contract, one queue per consumer); `OutboxPublishingTests`, `FlightUpdatedConsumerTests` |
| M4 | The outbox used `convertSendAndReceive` (RPC with reply timeout) to publish, and processed all records in one transaction: one failure rolled back the whole batch, and a failing record blocked the others forever. | High | Fixed: one transaction per record, `FOR UPDATE SKIP LOCKED`, publisher confirms, exponential backoff with `next_retry_at`/`last_error`; `OutboxPublishingTests` checks a poison record does not block later ones |
| M5 | Inbox deduplication compared a freshly generated id, so it never matched; redelivered messages were processed again. | High | Fixed: the AMQP message id is the outbox record id; the consumer skips known ids; `FlightUpdatedConsumerTests` |
| M6 | Only the last listener queue was consumed (the container's queue names were overwritten in a loop). | High | Fixed: one container for all handler queues |
| M7 | A message whose handler always fails was requeued forever (hot loop). | Medium | Fixed: 3 attempts with backoff, then dead-letter queue |
| M8 | Message payload types were loaded with `Class.forName` from the message header. | Medium | Fixed: types are resolved only from registered handlers |
| M9 | After the Spring Boot 3.4.1 → 3.4.13 patch upgrade made in this audit, the mediator no longer found its pipeline behaviors (Spring Framework 6.2.15 stopped matching the generic lookup it used), so commands ran without validation, transaction or outbox. Found by the new integration tests before release. | High | Fixed: raw-type lookup with stable ordering; `MediatorPipelineTest` fails on the old code |
| M10 | No compensation if the booking commit fails after the seat was reserved over gRPC. | Medium | Open: see [Synchronous communication](../architecture/synchronous-communication.md) |
| M11 | Outbox records retry forever; no dead-letter state or retention for `persist_messages`. | Low | Open |

### Booking workflow and data

| # | Finding | Severity | Status |
|---|---|---|---|
| B1 | The duplicate-booking check looked up bookings by **flight id only** (any passenger), and nothing prevented concurrent duplicates. | High | Fixed: `passenger_id`/`flight_id` columns, check by both, unique index `ux_bookings_passenger_flight_active`; `BookingRepositoryTests`, `CreateBookingCommandHandlerTest` |
| B2 | The booking price was hard-coded instead of taken from the flight. | Medium | Fixed: flight price; unit test |
| B3 | gRPC responses were null-checked (generated messages are never null), so "not found" surfaced as `UNKNOWN`/500. | Medium | Fixed: `GrpcExceptionAdvice` on the servers, `NOT_FOUND` mapped to 404 in booking |
| B4 | The seat was reserved before the booking was saved; a duplicate then left an orphaned reservation. | Medium | Fixed: save and flush first, reserve last; unit test checks order and that a constraint violation reserves nothing |
| B5 | gRPC calls had no deadline. | Medium | Fixed: `booking.grpc.deadline` (default 5 s) |
| B6 | Deleting a flight inserted a second read-model document instead of updating the existing one. | Low | Fixed |
| B7 | Seats could be created twice with the same number on a flight; airports with the same code; passengers with the same passport. | Medium | Fixed: handler checks and unique indexes; `ReserveSeatTests`, `CreatePassengerTests` |
| B8 | Duplicate checks passed a `String` to derived queries on embedded value objects (`PassportNumber`, airport `Code`, aircraft `Model`). Hibernate rejects the argument (`Argument [LIS2] of type [java.lang.String] did not match parameter type [Code]`, reproduced in a test), so every create-airport request failed, and the same applies to the other two. | High | Fixed: the queries take the value object; `CreateAirportTests`, `CreateAircraftTests`, `CreatePassengerTests` |
| B13 | The aircraft validator rejected every manufacturing year `>= 1900` (inverted condition), so no aircraft could be created through the API. | Medium | Fixed: rejects years before 1900; `CreateAircraftTests` |
| B9 | Services used `DriverManagerDataSource` (a new connection per use, no pool). | Medium | Fixed: HikariCP from `spring.datasource.*` |
| B10 | Reserved seats are modeled as soft-deleted seats (`is_deleted = true`). | Low | Open: works, but a dedicated state would be clearer |
| B11 | Available seats come from the eventually consistent read model; a just-reserved seat can be offered. | Low | Mitigated: the reservation fails and the booking rolls back (no double booking) |
| B12 | The Hibernate soft-delete filter is defined but not enabled per session; queries rely on `IsDeletedFalse` method names. `JpaAuditorAware` always returns user id 1. | Low | Open |

### Security

| # | Finding | Severity | Status |
|---|---|---|---|
| S1 | Requests without a token got 403 instead of 401; access-denied errors became 500. | Medium | Fixed: `CustomAuthenticationEntryPoint` (401 + `WWW-Authenticate`), 403 mapping; `AuthorizationTests` |
| S2 | 500 responses included the exception message (SQL, hostnames). | Medium | Fixed: generic message, details only with the `dev` profile; `CustomProblemDetailsHandlerTest` |
| S3 | gRPC between services is plaintext and unauthenticated. | High (if ports are reachable) | Open: keep 9092–9094 on a private network |
| S4 | JWT `iss` and `aud` are not validated; only the signature and expiry are. | Medium | Open |
| S5 | Development credentials in configuration (database, broker, Keycloak client secret `secret`). | Medium | Mitigated: Compose reads a git-ignored `.env`; documented as development-only |
| S6 | No dependency or code scanning. | Medium | Fixed: Dependabot (Maven, Actions, Compose images) and CodeQL workflows |

### Build, infrastructure and tests

| # | Finding | Severity | Status |
|---|---|---|---|
| I1 | Java 23 (non-LTS, end of life) required to build. | Medium | Fixed: Java 21 LTS |
| I2 | OpenTelemetry API/SDK version skew (Boot-managed 1.43 vs starter built for 1.46), an alpha logs exporter, duplicate Swagger annotations, unused `reflections` dependency. | Medium | Fixed: aligned versions, removed unused dependencies |
| I3 | Testcontainers 1.20.4 cannot talk to Docker Engine 29 (API 1.32 < 1.40); no test could run. | High | Fixed: 1.21.4; verified with the full test run |
| I4 | Keycloak missing from Compose; service databases never created; `cadvisor` on Keycloak's port 8080; floating `latest` tags; unused EventStoreDB, Redis, Zipkin, Elasticsearch, Kibana. | High | Fixed: realm import, `init-databases.sql`, pinned tags (checked with `docker manifest inspect`), health checks, `host-metrics` profile; `docker compose config` passes |
| I5 | No CI. | Medium | Fixed: build-and-test, Compose validation, CodeQL, release drafter |
| I6 | The test base classes live in `src/main` of building blocks, so test libraries are compile-scope dependencies of every service. | Low | Open |
| I7 | No Dockerfiles, Kubernetes manifests, health endpoints (Actuator) or readiness checks for the services. | Medium | Open: see [Deployment](../operations/deployment.md) |
| I8 | Spring Boot 3.4 is outside open-source support. | Medium | Open: plan an upgrade to a supported Spring Boot line |
| I9 | No trace propagation across gRPC or RabbitMQ. | Low | Open |

### Documentation

| # | Finding | Status |
|---|---|---|
| D1 | The README described components that do not exist in this repository (YARP, MassTransit, Kafka, EventStoreDB, Kibana, `dotnet test`). | Fixed: rewritten from the code |
| D2 | `CONTRIBUTION.md` referred to NuGet packages and semantic-release. | Fixed |
| D3 | `booking.rest` used a non-existent path for available flights. | Fixed |
| D4 | No architecture or operations documentation. | Fixed: this `docs/` directory |
