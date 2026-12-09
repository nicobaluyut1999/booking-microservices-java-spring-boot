# Configuration

Each service is configured by `src/main/resources/application.yml` (shared settings) plus a profile file.
`application.yml` activates the `dev` profile by default (`spring.profiles.active: dev`); the integration tests
activate `test` instead.

| File | Purpose |
|---|---|
| `application.yml` | Datasource, MongoDB, RabbitMQ, OpenTelemetry collector, JWT validation |
| `application-dev.yml` | HTTP and gRPC ports, logger name, gRPC client addresses (booking) |
| `application-test.yml` | Test overrides; container addresses are injected by `TestBase` from Testcontainers |

## Ports

| Service | `server.port` | `grpc.server.port` |
|---|---|---|
| API gateway | 8081 | |
| Flight | 8082 | 9092 |
| Passenger | 8083 | 9093 |
| Booking | 8084 | 9094 |

## Properties

| Property | Default (dev) | Used by | Meaning |
|---|---|---|---|
| `spring.datasource.url` | `jdbc:postgresql://localhost:5432/<service>_write` | services | Write database |
| `spring.datasource.username` / `password` | `postgres` / `postgres` | services | Database credentials |
| `spring.datasource.hikari.*` | HikariCP defaults (pool size 10) | services | Connection pool tuning, e.g. `maximum-pool-size`, `connection-timeout` |
| `spring.data.mongodb.uri` | `mongodb://localhost:27017/<service>_read` | services | Read database |
| `spring.rabbitmq.host` / `port` / `username` / `password` | `localhost` / `5672` / `guest` / `guest` | services | Broker connection |
| `spring.otel.collector.endpoint` | `http://localhost:4317` | services | OTLP/gRPC endpoint for traces, metrics and logs |
| `spring.otel.collector.service-name` / `service-version` | service name / `1.0.0` | services | OpenTelemetry resource attributes |
| `spring.security.oauth2.resourceserver.jwt.jwk-set-uri` | `http://localhost:8080/realms/keycloak-realm/protocol/openid-connect/certs` | gateway, services | Keys used to verify JWT signatures |
| `spring.cloud.gateway.routes[*].uri` | `http://localhost:808{2,3,4}` | gateway | Route targets |
| `grpc.client.flight-service.address` | `static://localhost:9092` | booking | Flight gRPC endpoint |
| `grpc.client.passenger-service.address` | `static://localhost:9093` | booking | Passenger gRPC endpoint |
| `booking.grpc.deadline` | `5s` | booking | Deadline for every outgoing gRPC call |
| `logging.name` | `<service>-logger` | services | Name of the injected application logger |

## Overriding with environment variables

Spring Boot's relaxed binding maps environment variables to properties: upper-case the name and replace `.` and
`-` with `_`. Examples:

```bash
SPRING_DATASOURCE_URL=jdbc:postgresql://db.internal:5432/flight_write
SPRING_DATASOURCE_USERNAME=flight
SPRING_DATASOURCE_PASSWORD=...           # never commit real credentials
SPRING_DATASOURCE_HIKARI_MAXIMUMPOOLSIZE=20
SPRING_RABBITMQ_HOST=rabbitmq.internal
SPRING_OTEL_COLLECTOR_ENDPOINT=http://otel-collector:4317
SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_JWKSETURI=https://sso.example.com/realms/keycloak-realm/protocol/openid-connect/certs
GRPC_CLIENT_FLIGHTSERVICE_ADDRESS=static://flight.internal:9092
BOOKING_GRPC_DEADLINE=3s
SPRING_PROFILES_ACTIVE=prod              # a profile without the dev defaults
```

Properties can also be passed on the command line, for example
`java -jar flight.jar --server.port=9082`.

## Infrastructure credentials

The compose file reads credentials from `deployments/docker-compose/.env` (git-ignored); copy
[`.env.example`](../../deployments/docker-compose/.env.example) to start. If you change the Postgres or RabbitMQ
credentials there, change the services' `spring.datasource.*` and `spring.rabbitmq.*` to match.

The Keycloak client secret (`secret`) and the default passwords are development values. See
[Security](../operations/security.md).
