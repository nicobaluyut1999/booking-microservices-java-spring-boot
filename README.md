<div align="center">
  <img src="assets/logo.png" alt="booking-microservices-java-spring-boot" />

  <a href="https://github.com/nicobaluyut1999/booking-microservices-java-spring-boot/actions/workflows/ci.yml"><img alt="CI" src="https://github.com/nicobaluyut1999/booking-microservices-java-spring-boot/actions/workflows/ci.yml/badge.svg"/></a>
  <a href="LICENSE"><img alt="License: MIT" src="https://img.shields.io/github/license/nicobaluyut1999/booking-microservices-java-spring-boot?style=flat-square"/></a>
  <img alt="Java 21" src="https://img.shields.io/badge/Java-21-blue?style=flat-square"/>
  <img alt="Spring Boot 3.4" src="https://img.shields.io/badge/Spring%20Boot-3.4-6db33f?style=flat-square"/>
</div>

# Booking Microservices (Java, Spring Boot)

A flight-booking back end built as three Spring Boot microservices behind an API gateway. It demonstrates
vertical slice architecture, domain-driven design, CQRS with a mediator, a transactional outbox and inbox over
RabbitMQ, gRPC between services, Keycloak-based security and OpenTelemetry instrumentation.

## Table of contents

- [Purpose](#purpose)
- [Architecture overview](#architecture-overview)
- [Microservices](#microservices)
- [Technology stack](#technology-stack)
- [Architectural patterns](#architectural-patterns)
- [Repository structure](#repository-structure)
- [System requirements](#system-requirements)
- [Installation](#installation)
- [Local development](#local-development)
- [Docker Compose environment](#docker-compose-environment)
- [Database configuration](#database-configuration)
- [Authentication setup](#authentication-setup)
- [API documentation](#api-documentation)
- [Example requests and responses](#example-requests-and-responses)
- [Testing](#testing)
- [Observability](#observability)
- [Configuration and environment variables](#configuration-and-environment-variables)
- [Troubleshooting](#troubleshooting)
- [Security](#security)
- [Project status and known limitations](#project-status-and-known-limitations)
- [Contributing](#contributing)
- [License](#license)
- [Maintainer](#maintainer)

## Purpose

The project is a reference implementation for building a small distributed system on the JVM. It is meant for
learning and experimentation: each pattern is implemented in plain code in the `buildingblocks` module, so it can be
read, debugged and changed. It is not deployed anywhere and has not been verified for production use; see
[Project status](#project-status-and-known-limitations).

## Architecture overview

```mermaid
flowchart LR
    client([Client]) -- token --> kc[Keycloak :8080]
    client -- Bearer JWT --> gw[API gateway :8081]
    gw --> flight[Flight service<br/>REST :8082, gRPC :9092]
    gw --> passenger[Passenger service<br/>REST :8083, gRPC :9093]
    gw --> booking[Booking service<br/>REST :8084]
    booking -- gRPC --> flight
    booking -- gRPC --> passenger
    flight & passenger & booking --> pg[(PostgreSQL<br/>write models)]
    flight & passenger & booking --> mongo[(MongoDB<br/>read models)]
    flight & passenger & booking -- outbox and inbox --> mq{{RabbitMQ}}
    flight & passenger & booking -. OTLP .-> otel[OpenTelemetry Collector]
    otel -.-> obs[Jaeger · Tempo · Prometheus · Loki · Grafana]
```

- Every request goes through the gateway, which validates the JWT and routes by path.
- Commands change the PostgreSQL write model in one transaction, which also stores outbox records (integration
  events) and internal records (read-model updates).
- A background job publishes outbox records to RabbitMQ and applies internal records to MongoDB, so queries read an
  eventually consistent model.
- The booking service reads flights, passengers and seats over gRPC, then reserves the seat.

More detail: [system overview](docs/architecture/system-overview.md) and the [documentation index](docs/README.md).

## Microservices

| Service | Responsibility | Publishes | Consumes |
|---|---|---|---|
| **Flight** | Aircraft, airports, flights, seats, seat reservation; gRPC server for booking | `FlightCreated`, `FlightUpdated`, `FlightDeleted`, `AircraftCreated`, `AirportCreated`, `SeatCreated`, `SeatReserved` | |
| **Passenger** | Passenger registration and lookup; gRPC server for booking | `PassengerCreated` | `FlightUpdated` |
| **Booking** | Creates bookings: checks for duplicates, reads flight and passenger, books the first free seat | `BookingCreated` | |
| **API gateway** | Spring Cloud Gateway: JWT validation and routing | | |
| **Building blocks** | Shared library: mediator, outbox/inbox, RabbitMQ, JPA, MongoDB, Keycloak, OpenTelemetry, problem details, test base | | |

See [microservices architecture](docs/architecture/microservices-architecture.md) for the endpoint list and
boundaries.

## Technology stack

| Concern | Technology |
|---|---|
| Language and runtime | Java 21 |
| Framework | Spring Boot 3.4, Spring Cloud Gateway 4.2 (WebFlux) |
| Write model | PostgreSQL 17, Spring Data JPA (Hibernate 6), Flyway, QueryDSL, HikariCP |
| Read model | MongoDB 8.0, Spring Data MongoDB |
| Messaging | RabbitMQ 4.0, Spring AMQP |
| Synchronous calls | gRPC (grpc-java 1.57, grpc-spring-boot-starter 3.1), Protocol Buffers |
| Security | Keycloak 26, Spring Security OAuth 2.0 resource server (JWT) |
| API documentation | springdoc-openapi (Swagger UI) |
| Observability | OpenTelemetry SDK and Spring Boot starter, OpenTelemetry Collector, Jaeger, Tempo, Prometheus, Loki, Grafana |
| Testing | JUnit 5, AssertJ, Mockito, Spring Boot Test, Testcontainers |
| Build and CI | Maven (wrapper), GitHub Actions, CodeQL, Dependabot |

## Architectural patterns

| Pattern | Where | Documentation |
|---|---|---|
| Vertical slice architecture | One folder per feature (`flights/features/createflight/...`) | [vertical-slice-architecture.md](docs/architecture/vertical-slice-architecture.md) |
| Domain-driven design | Aggregates, value objects, domain events per service | [domain-driven-design.md](docs/architecture/domain-driven-design.md) |
| CQRS with a mediator | `IMediator`, commands/queries, pipeline behaviors (logging, validation, transaction) | [cqrs-and-mediator.md](docs/architecture/cqrs-and-mediator.md) |
| Transactional outbox and inbox | `persist_messages` table, background processor, deduplication by message id | [event-driven-architecture.md](docs/architecture/event-driven-architecture.md) |
| Event-driven integration | Fanout exchange per contract, queue per consuming service, dead-letter queues | [event-driven-architecture.md](docs/architecture/event-driven-architecture.md) |
| Synchronous request/response | gRPC with deadlines and status mapping | [synchronous-communication.md](docs/architecture/synchronous-communication.md) |
| Database per service | Separate PostgreSQL and MongoDB databases per service | [database-design.md](docs/architecture/database-design.md) |
| API gateway | Spring Cloud Gateway with token validation | [microservices-architecture.md](docs/architecture/microservices-architecture.md) |
| Problem details (RFC 7807) | Uniform error responses | [authentication-and-authorization.md](docs/architecture/authentication-and-authorization.md) |

## Repository structure

```text
.
├── pom.xml                         # aggregator: builds all modules
├── mvnw, mvnw.cmd, .mvn/           # Maven Wrapper
├── src/
│   ├── buildingblocks/             # shared library (mediator, outbox, messaging, security, test base, ...)
│   ├── apigateway/                 # Spring Cloud Gateway
│   └── services/
│       ├── flight/                 # flight service (REST + gRPC server)
│       ├── passenger/              # passenger service (REST + gRPC server)
│       └── booking/                # booking service (REST + gRPC clients)
├── deployments/
│   ├── docker-compose/             # infrastructure compose file and .env.example
│   └── configs/                    # Keycloak realm, Postgres init, OTel Collector, Prometheus, Grafana, Loki, Tempo
├── docs/                           # architecture, development and operations documentation
├── booking.rest                    # sample HTTP requests
└── .github/                        # CI, CodeQL, Dependabot, release drafter, CODEOWNERS
```

Inside a service, code is grouped by feature:

```text
flights/
├── dtos/  enums/  exceptions/  models/  valueobjects/
└── features/
    ├── createflight/       # controller, command, validator, handler, domain event, Mongo command + handler
    ├── getflightbyid/
    └── ...
```

## System requirements

- JDK 21
- Docker Engine 24 or later with Docker Compose v2 (for the infrastructure and for the tests)
- About 6 GB of free memory for the infrastructure containers and four JVMs
- Free ports: 5432, 5672, 15672, 27017, 8080–8084, 9092–9094, 4317/4318, 16686, 3000, 9090, 3100, 3200

Maven does not need to be installed; the wrapper downloads it.

## Installation

```bash
git clone https://github.com/nicobaluyut1999/booking-microservices-java-spring-boot.git
cd booking-microservices-java-spring-boot
./mvnw -B -DskipTests install       # Windows: mvnw.cmd -B -DskipTests install
```

## Local development

1. Start the infrastructure (next section) and wait until it is healthy.
2. Start the services, each in its own terminal or from your IDE:

   ```bash
   ./mvnw -f src/services/flight/pom.xml spring-boot:run
   ./mvnw -f src/services/passenger/pom.xml spring-boot:run
   ./mvnw -f src/services/booking/pom.xml spring-boot:run
   ./mvnw -f src/apigateway/pom.xml spring-boot:run
   ```

3. Request a token and call the API (see [example requests](#example-requests-and-responses)).

The services run with the `dev` profile by default. On first start they apply the Flyway migrations, and the flight
and passenger services insert sample data. Details: [local development](docs/development/local-development.md).

## Docker Compose environment

```bash
docker compose -f deployments/docker-compose/docker-compose.infrastructure.yaml up -d
docker compose -f deployments/docker-compose/docker-compose.infrastructure.yaml ps
```

This starts PostgreSQL, MongoDB, RabbitMQ, Keycloak (with the realm imported), the OpenTelemetry Collector, Jaeger,
Tempo, Loki, Prometheus, postgres-exporter and Grafana. Host-level metrics (node-exporter, cAdvisor) are in the
optional `host-metrics` profile. The Java services are not containerized. Credentials can be overridden in a
git-ignored `.env` file (see `deployments/docker-compose/.env.example`).
Details: [Docker environment](docs/development/docker-environment.md).

## Database configuration

| Service | PostgreSQL (write) | MongoDB (read) |
|---|---|---|
| Flight | `flight_write` | `flight_read` |
| Passenger | `passenger_write` | `passenger_read` |
| Booking | `booking_write` | `booking_read` |

The PostgreSQL databases are created by `deployments/configs/postgres/init-databases.sql` when the container starts
with an empty volume. Schemas are managed by Flyway (`src/main/resources/db/migration`), and Hibernate only validates
them. Unique indexes enforce one active booking per passenger and flight, unique seat numbers per flight, and unique
passport numbers and airport codes. Details: [database design](docs/architecture/database-design.md).

## Authentication setup

Keycloak imports `deployments/configs/keycloak/keycloak-realm.json` on first start:

| Item | Value |
|---|---|
| Realm | `keycloak-realm` |
| Client | `booking-client-credentials` (confidential, client-credentials grant) |
| Client secret | `secret` (development only) |
| Role | `ADMIN` (realm role, granted to the client's service account) |
| Admin console | http://localhost:8080 (`admin` / `admin` by default) |

The gateway and the services validate the JWT signature against Keycloak's JWKS endpoint. All API endpoints require
the `ADMIN` authority. Requests without a valid token get `401`, requests without the role get `403`.
Details: [authentication and authorization](docs/architecture/authentication-and-authorization.md).

## API documentation

Each service serves Swagger UI and its OpenAPI document (no token required):

| Service | Swagger UI |
|---|---|
| Flight | http://localhost:8082/swagger-ui/index.html |
| Passenger | http://localhost:8083/swagger-ui/index.html |
| Booking | http://localhost:8084/swagger-ui/index.html |

[`booking.rest`](booking.rest) has a request for every endpoint (VS Code REST Client or JetBrains HTTP Client).
The gRPC contracts are in `src/services/*/src/main/proto`.

## Example requests and responses

Get a token:

```bash
TOKEN=$(curl -s -X POST http://localhost:8080/realms/keycloak-realm/protocol/openid-connect/token \
  -d grant_type=client_credentials -d client_id=booking-client-credentials -d client_secret=secret \
  | jq -r .access_token)
```

Book the seeded passenger on the seeded flight `BD467`:

```bash
curl -s -X POST http://localhost:8081/api/v1/booking \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"passengerId":"4c5c0000-97c6-fc34-a0cb-08db322230c0",
       "flightId":"3c5c0000-97c6-fc34-2eb9-08db322230c9",
       "description":"Window seat if possible"}'
```

Response `200 OK` (ids and dates abbreviated):

```json
{
  "id": "0193f7a2-...",
  "passengerId": "4c5c0000-97c6-fc34-a0cb-08db322230c0",
  "name": "test-passenger",
  "flightId": "3c5c0000-97c6-fc34-2eb9-08db322230c9",
  "flightNumber": "BD467",
  "price": 8000.0,
  "seatNumber": "12A",
  "description": "Window seat if possible",
  "...": "..."
}
```

The same request again returns `409 Conflict` as a problem detail:

```json
{
  "type": "https://problems/bookingalreadyexistexception",
  "title": "BookingAlreadyExistException",
  "status": 409,
  "detail": "Booking already exists!"
}
```

## Testing

```bash
./mvnw -B verify
```

The build runs unit tests and Testcontainers-based integration and end-to-end tests (PostgreSQL, RabbitMQ and MongoDB
in Docker). They cover the mediator pipeline, the outbox and inbox against a real broker, the booking workflow, seat
reservation, uniqueness constraints, validation, error mapping, and 401/403 handling. The same command runs in CI on
every push and pull request. Details and gaps: [testing strategy](docs/development/testing-strategy.md).

## Observability

| Signal | Path | Where to look |
|---|---|---|
| Traces | Services → OTLP → Collector → Jaeger and Tempo | Jaeger http://localhost:16686, Grafana http://localhost:3000 |
| Metrics | Services → Collector → Prometheus; RabbitMQ and PostgreSQL exporters | Prometheus http://localhost:9090, Grafana |
| Logs | Console; Services → Collector → Loki | Grafana *Explore* |
| Messaging state | `persist_messages` table, RabbitMQ management UI | http://localhost:15672 |

Traces are not propagated across gRPC calls or RabbitMQ messages. Details: [observability](docs/architecture/observability.md)
and [monitoring](docs/operations/monitoring.md).

## Configuration and environment variables

Configuration is in each module's `application.yml` and `application-dev.yml`. Any property can be overridden with an
environment variable using Spring Boot's relaxed binding, for example:

```bash
SPRING_DATASOURCE_URL=jdbc:postgresql://db:5432/flight_write
SPRING_RABBITMQ_HOST=rabbitmq
SPRING_OTEL_COLLECTOR_ENDPOINT=http://otel-collector:4317
GRPC_CLIENT_FLIGHTSERVICE_ADDRESS=static://flight:9092
BOOKING_GRPC_DEADLINE=3s
```

The full list of properties and ports is in [configuration](docs/development/configuration.md).

## Troubleshooting

Common issues (ports in use, missing databases on an old volume, Flyway constraint failures on old data, 401/403,
messages in dead-letter queues, Docker for tests) are listed in [troubleshooting](docs/operations/troubleshooting.md).

## Security

- Report vulnerabilities privately; see [security](docs/operations/security.md#reporting-a-vulnerability). Please do not
  open public issues for them.
- The credentials in this repository (database, broker, Keycloak client secret, Grafana) are for local development only.
- Known gaps: gRPC between services is plaintext and unauthenticated, and the JWT issuer and audience are not
  validated. See [security](docs/operations/security.md).

## Project status and known limitations

The code builds and its test suite passes on Java 21 with Docker. It has been run locally against the Compose
infrastructure, but it is not deployed anywhere and has not been load-tested. Notable limitations:

- No compensation (saga) if the booking commit fails after the seat was reserved.
- No Dockerfiles, Kubernetes manifests or health endpoints for the services.
- No trace propagation across gRPC or RabbitMQ.
- Spring Boot 3.4 is outside open-source support; an upgrade is planned.

The [repository audit](docs/audit/repository-audit-2026-12.md) lists every finding with its status.

## Contributing

Contributions are welcome. Please read [CONTRIBUTION.md](CONTRIBUTION.md) for the workflow, commit conventions and
the checks a pull request must pass.

## License

Released under the [MIT License](LICENSE). The original copyright notice is retained.

## Maintainer

**Nico Baluyut** ([@nicobaluyut1999](https://github.com/nicobaluyut1999)) maintains this repository: reviewing changes,
keeping dependencies and documentation current, and triaging issues. Use
[GitHub Issues](https://github.com/nicobaluyut1999/booking-microservices-java-spring-boot/issues) for bugs and questions.
