# System overview

The system is a flight-booking back end made of three Spring Boot services behind a Spring Cloud Gateway. Each
service owns its data, exposes a REST API, and talks to the others through gRPC (synchronous reads and the seat
reservation) and RabbitMQ (asynchronous integration events).

## Components

| Component | Port(s) (dev profile) | Responsibility |
|---|---|---|
| API gateway (`src/apigateway`) | HTTP 8081 | Single entry point; validates the JWT and routes `/api/{version}/{flight,passenger,booking}/**` |
| Flight service (`src/services/flight`) | HTTP 8082, gRPC 9092 | Aircraft, airports, flights and seats; seat reservation |
| Passenger service (`src/services/passenger`) | HTTP 8083, gRPC 9093 | Passenger registration and lookup |
| Booking service (`src/services/booking`) | HTTP 8084, gRPC 9094 (no services registered) | Creates bookings by orchestrating flight and passenger over gRPC |
| Building blocks (`src/buildingblocks`) | library | Mediator, outbox/inbox, RabbitMQ, JPA, MongoDB, Keycloak, OpenTelemetry, problem details, test base |
| PostgreSQL 17 | 5432 | Write model: databases `flight_write`, `passenger_write`, `booking_write` |
| MongoDB 8.0 | 27017 | Read model: databases `flight_read`, `passenger_read`, `booking_read` |
| RabbitMQ 4.0 | 5672, 15672 (UI) | Integration events between services |
| Keycloak 26.0 | 8080 | Issues JWT access tokens (realm `keycloak-realm`) |
| OpenTelemetry Collector | 4317 (gRPC), 4318 (HTTP) | Receives traces, metrics and logs and forwards them to Jaeger/Tempo, Prometheus and Loki |
| Jaeger, Tempo, Prometheus, Loki, Grafana | 16686, 3200, 9090, 3100, 3000 | Observability back ends and dashboards |

The infrastructure runs from [`docker-compose.infrastructure.yaml`](../../deployments/docker-compose/docker-compose.infrastructure.yaml);
the Java services run on the host (see [Local development](../development/local-development.md)). The repository
does not contain Dockerfiles or Kubernetes manifests for the services.

## Overall architecture

```mermaid
flowchart LR
    client([Client])
    kc[Keycloak]
    gw[API gateway<br/>:8081]

    subgraph flight[Flight service]
        fapi[REST :8082]
        fgrpc[gRPC :9092]
    end
    subgraph passenger[Passenger service]
        papi[REST :8083]
        pgrpc[gRPC :9093]
    end
    subgraph booking[Booking service]
        bapi[REST :8084]
    end

    pg[(PostgreSQL<br/>write models)]
    mongo[(MongoDB<br/>read models)]
    mq{{RabbitMQ}}
    otel[OpenTelemetry Collector]

    client -- token request --> kc
    client -- Bearer JWT --> gw
    gw --> fapi & papi & bapi
    bapi -- gRPC --> fgrpc
    bapi -- gRPC --> pgrpc
    flight & passenger & booking --> pg
    flight & passenger & booking --> mongo
    flight & passenger & booking -- outbox --> mq
    mq -- FlightUpdated --> passenger
    flight & passenger & booking -. OTLP .-> otel
    gw & flight & passenger & booking -. JWKS .-> kc
```

## Main flows

- **Commands** (create flight, reserve seat, create passenger, create booking) are handled by a mediator pipeline
  that validates the command, runs the handler in a PostgreSQL transaction, and stores the resulting domain events
  as outbox and internal-command records in the same transaction. See [CQRS and the mediator](cqrs-and-mediator.md).
- **Read models** in MongoDB are updated asynchronously from those internal-command records, so reads are eventually
  consistent with writes (typically within a second or two locally).
- **Integration events** are published from the outbox to RabbitMQ fanout exchanges with publisher confirms; consumers
  record each message in an inbox table to ignore redeliveries. See [Event-driven architecture](event-driven-architecture.md).
- **Booking creation** reads the flight, the passenger and the available seats over gRPC, stores the booking, and
  reserves the seat in the flight service. See [Synchronous communication](synchronous-communication.md).

## Current limitations

These are described in detail on the linked pages and in the [audit](../audit/repository-audit-2026-12.md):

- No compensation (saga) if the booking commit fails after the seat was reserved.
- gRPC between services is plaintext and unauthenticated.
- Traces are not propagated across gRPC calls or RabbitMQ messages (no instrumentation for either is configured).
- No health or readiness endpoints (Spring Boot Actuator is not included).
