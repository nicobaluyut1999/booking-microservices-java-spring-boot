# Local development

## Prerequisites

| Tool | Version | Notes |
|---|---|---|
| JDK | 21 | The build targets Java 21 (`maven.compiler.release`). Any distribution works, e.g. Eclipse Temurin 21. |
| Maven | 3.9 (wrapper included) | Use `./mvnw` (Linux/macOS) or `mvnw.cmd` (Windows); no separate install needed |
| Docker | Docker Engine 24+ with Compose v2 | Runs the infrastructure and the Testcontainers-based tests |
| Free ports | 5432, 5672, 15672, 27017, 8080–8084, 9092–9094, 4317, 16686, 3000, 9090 | See [System overview](../architecture/system-overview.md) |

## Build

From the repository root, the aggregator POM builds every module in dependency order:

```bash
./mvnw -B verify                 # compile, run all tests (needs Docker), package
./mvnw -B -DskipTests package    # compile and package only
./mvnw -B -pl src/services/flight -am verify   # one service and the modules it depends on
```

The build compiles the `.proto` files (protobuf-maven-plugin) and generates QueryDSL `Q` classes; both appear under
`target/generated-sources`.

## Start the infrastructure

```bash
cp deployments/docker-compose/.env.example deployments/docker-compose/.env   # optional, defaults are the same
docker compose -f deployments/docker-compose/docker-compose.infrastructure.yaml up -d
docker compose -f deployments/docker-compose/docker-compose.infrastructure.yaml ps
```

Wait until `postgres`, `mongo`, `rabbitmq` and `keycloak` are `healthy`. Keycloak imports the
`keycloak-realm` realm on its first start. Details: [Docker environment](docker-environment.md).

## Run the services

Run each in its own terminal (or as run configurations in your IDE, main classes `FlightApplication`,
`PassengerApplication`, `BookingApplication`, `ApiGatewayApplication`):

```bash
./mvnw -pl src/buildingblocks install -DskipTests    # once, so the services can resolve the library

./mvnw -f src/services/flight/pom.xml spring-boot:run
./mvnw -f src/services/passenger/pom.xml spring-boot:run
./mvnw -f src/services/booking/pom.xml spring-boot:run
./mvnw -f src/apigateway/pom.xml spring-boot:run
```

On first start, Flyway creates the schemas and the flight and passenger services seed sample data (flight `BD467`
with seats `12A`–`12F`, and one passenger).

## First requests

Get a token from Keycloak (client-credentials grant; the service account has the `ADMIN` role):

```bash
TOKEN=$(curl -s -X POST http://localhost:8080/realms/keycloak-realm/protocol/openid-connect/token \
  -d grant_type=client_credentials \
  -d client_id=booking-client-credentials \
  -d client_secret=secret | jq -r .access_token)
```

Create a booking for the seeded passenger on the seeded flight, through the gateway:

```bash
curl -s -X POST http://localhost:8081/api/v1/booking \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{
        "passengerId": "4c5c0000-97c6-fc34-a0cb-08db322230c0",
        "flightId": "3c5c0000-97c6-fc34-2eb9-08db322230c9",
        "description": "Window seat if possible"
      }'
```

A successful response is the created booking (`BookingDto`):

```json
{
  "id": "01a258f7-d402-7f68-b960-8db904156c62",
  "passengerId": "4c5c0000-97c6-fc34-a0cb-08db322230c0",
  "name": "test-passenger",
  "flightId": "3c5c0000-97c6-fc34-2eb9-08db322230c9",
  "flightNumber": "BD467",
  "aircraftId": "3c5c0000-97c6-fc34-fcd3-08db322230c8",
  "price": 8000.0,
  "flightDate": "2022-01-31T13:00:00",
  "seatNumber": "12A",
  "departureAirportId": "3c5c0000-97c6-fc34-a0cb-08db322230c8",
  "arriveAirportId": "3c5c0000-97c6-fc34-fc3c-08db322230c8",
  "description": "Window seat if possible"
}
```

Sending the same request again returns `409 Conflict` (one booking per passenger and flight). With the `dev`
profile the problem detail also carries the exception text, which is omitted in other profiles:

```json
{
  "type": "https://problems/bookingalreadyexistexception",
  "title": "BookingAlreadyExistException",
  "status": 409,
  "detail": "Booking already exists!",
  "instance": "/api/v1/booking",
  "timestamp": "2026-12-09T04:02:48.186613700Z",
  "exception": "io.bookingmicroservices.booking.bookings.exceptions.BookingAlreadyExistException: Booking already exists!"
}
```

Other quick checks: the seat you got (`12A`) disappears from
`GET http://localhost:8081/api/v1/flight/get-available-seats/3c5c0000-97c6-fc34-2eb9-08db322230c9` a moment later
(read model), and the `BookingCreated` exchange appears in the RabbitMQ UI.

[`booking.rest`](../../booking.rest) contains ready-made requests for every endpoint (VS Code REST Client or
JetBrains HTTP Client format). Swagger UI is available on each service, e.g.
`http://localhost:8082/swagger-ui/index.html`.

## Run the tests

```bash
./mvnw -B verify                                       # all modules
./mvnw -B -pl src/services/flight -am verify           # one service
./mvnw -B -pl src/services/booking -am verify -Dtest=CreateBookingCommandHandlerTest -Dsurefire.failIfNoSpecifiedTests=false
```

Integration and end-to-end tests start PostgreSQL, RabbitMQ and MongoDB in Docker through Testcontainers; the first
run downloads the images. See [Testing strategy](testing-strategy.md).

## Resetting local data

```bash
docker compose -f deployments/docker-compose/docker-compose.infrastructure.yaml down -v
```

This deletes the PostgreSQL, MongoDB and RabbitMQ volumes; the next start recreates the databases and imports the
Keycloak realm again.
