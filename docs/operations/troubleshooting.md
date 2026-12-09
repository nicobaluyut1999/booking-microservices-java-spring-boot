# Troubleshooting

## Infrastructure

| Symptom | Cause | Fix |
|---|---|---|
| `port is already allocated` on `docker compose up` | Another process uses the port (often a local PostgreSQL on 5432 or something on 8080) | Stop it, or change the host side of the port mapping in the compose file |
| `keycloak` stays `starting` | Keycloak takes 30–60 s on first start (realm import) | Wait; check `docker compose ... logs keycloak` |
| `FATAL: database "flight_write" does not exist` | The Postgres volume was created before `init-databases.sql` existed; init scripts only run on an empty volume | `docker compose ... down -v` and start again, or create the databases by hand |
| `cadvisor` / `node-exporter` not running | They are in the optional `host-metrics` profile | `docker compose ... --profile host-metrics up -d` |

## Service startup

| Symptom | Cause | Fix |
|---|---|---|
| `Connection to localhost:5432 refused` | Infrastructure not running or not healthy yet | Start it and wait for `healthy` |
| Flyway `Migration V2__... failed` mentioning a unique index | The development database contains duplicates (e.g. two seats with the same number on one flight) created before the constraints existed | Remove the duplicates, or reset with `down -v` |
| `Missing property grpc.client.flight-service.address` (booking) | Started without the `dev` profile and without the gRPC client properties | Run with the `dev` profile or set the properties (see [Configuration](../development/configuration.md)) |
| `Failed to export spans ... 4317` in the logs | OpenTelemetry Collector not running | Harmless; start the collector to get telemetry |
| `Port 9092 already in use` | Another instance of the service is still running | Stop it |

## Requests

| Response | Meaning | What to check |
|---|---|---|
| `401` with `WWW-Authenticate: Bearer` | No token, or the token is invalid or expired | Request a new token; tokens are short-lived |
| `401` from every request although the token is new | The service cannot fetch Keycloak's keys, or the token was issued by another Keycloak | `jwk-set-uri` must point at the Keycloak that issued the token |
| `403` | The token has no `ADMIN` authority | The service account of `booking-client-credentials` must have the realm role `ADMIN` |
| `404 Flight not found!` on booking | The flight id does not exist in the flight service's read model | Check `GET /api/v1/flight/{id}`; the read model is updated a moment after the write |
| `404 SeatNumber is not available!` | No free seat on the flight | Create seats (`POST /api/v1/flight/seat`) |
| `409 Booking already exists!` | The passenger already has an active booking on this flight | Expected behavior |
| `409` with title `ConcurrencyConflict` | The resource was changed concurrently | Retry |
| `503` from booking | The flight or passenger service is down or did not answer within `booking.grpc.deadline` | Start it, or check its logs |
| `500` with a generic message | Unexpected error; the response does not contain details | Find the request in the service logs; with the `dev` profile the response includes an `exception` field |

## Messaging

| Symptom | Cause | Fix |
|---|---|---|
| Read model (`GET` endpoints) does not reflect a change | Internal command still pending or failing | Query `persist_messages` for `InProgress` records and their `last_error` ([Monitoring](monitoring.md)) |
| Messages pile up in a `.dlq` queue | The consumer threw three times | Fix the handler, then move the messages back |
| Queues named `<type>_queue` from earlier versions | Old topology; no longer used | Delete them in the RabbitMQ UI, or reset with `down -v` |

## Tests

| Symptom | Cause | Fix |
|---|---|---|
| `Could not find a valid Docker environment` | Docker is not running or not reachable | Start Docker; on Windows/macOS make sure Docker Desktop is running |
| `client version 1.32 is too old` | An old Testcontainers version with Docker Engine 29+ | The build uses Testcontainers 1.21.x, which supports it; check `testcontainers.version` was not overridden |
| First test run is slow | Testcontainers pulls `postgres:17`, `rabbitmq:4.0-management`, `mongo:8.0` | Pull them once with `docker pull` |
