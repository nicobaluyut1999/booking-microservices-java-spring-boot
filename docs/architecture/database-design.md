# Database design

Each service has its own **write model** in PostgreSQL and its own **read model** in MongoDB. Services never access
another service's databases. The three PostgreSQL databases are created by
[`init-databases.sql`](../../deployments/configs/postgres/init-databases.sql) when the Postgres container starts
with an empty volume.

## Write model (PostgreSQL)

Schemas are managed by Flyway (`src/main/resources/db/migration` in each service); Hibernate only validates them
(`ddl-auto: validate`). Every table inherits the `BaseEntity` columns `id` (UUID), `created_at`, `created_by`,
`last_modified`, `last_modified_by`, `version` (optimistic locking) and `is_deleted` (soft delete).

| Database | Table | Notable constraints and indexes |
|---|---|---|
| `flight_write` | `aircrafts` | |
| | `airports` | `ux_airports_code_active`: unique `code` where not deleted |
| | `flights` | |
| | `seats` | `ux_seats_flight_id_seat_number`: unique (`flight_id`, `seat_number`) |
| `passenger_write` | `passengers` | `ux_passengers_passport_number_active`: unique `passport_number` where not deleted |
| `booking_write` | `bookings` | `passenger_id`, `flight_id` columns; `ux_bookings_passenger_flight_active`: unique (`passenger_id`, `flight_id`) where not deleted |
| all | `persist_messages` | Outbox, internal and inbox records; `ix_persist_messages_pending` on (`created`, `id`) where `message_status = 'InProgress'` |

There are no foreign keys between tables (for example `flights.aircraft_id`); references are validated by the
handlers, not the database.

### Migrations

| Version | Content |
|---|---|
| `V1__Init_*` | Original tables |
| `V2__*` | Uniqueness constraints above, booking identity columns, `persist_messages.next_retry_at` and `last_error`, the pending-message index |

`V2` creates unique indexes. On a database that already contains duplicates (for example two seats `12A` on the
same flight from earlier manual testing) the migration fails and the service does not start. Remove the duplicates
or recreate the volume (`docker compose ... down -v`) before upgrading a development database.

### Connection pool

[`JpaConfiguration`](../../src/buildingblocks/src/main/java/buildingblocks/jpa/JpaConfiguration.java) builds a
HikariCP pool from `spring.datasource.*`; pool settings can be tuned with `spring.datasource.hikari.*`
(see [Configuration](../development/configuration.md)).

## persist_messages

| Column | Meaning |
|---|---|
| `id` | Record id; for outbox records also the AMQP message id; for inbox records the received message id |
| `data_type` | Fully qualified class name of the event or command |
| `data` | JSON payload |
| `delivery_type` | `Outbox`, `Internal` or `Inbox` |
| `message_status` | `InProgress` or `Processed` |
| `retry_count`, `next_retry_at`, `last_error` | Failure tracking for outbox and internal records |
| `created`, `version` | Creation time (processing order), optimistic locking |

Processed records are never deleted; the table grows with traffic. A retention job is not implemented.

## Read model (MongoDB)

| Database | Collections |
|---|---|
| `flight_read` | `aircrafts`, `airports`, `flights`, `seats` |
| `passenger_read` | `passengers` |
| `booking_read` | `bookings` |

Documents are written only by internal commands (`*MongoCommand` handlers) executed from `persist_messages`, and are
read by the query handlers (`GetFlightById`, `GetAvailableFlights`, `GetAvailableSeats`, `GetPassengerById`).

## Data interactions

```mermaid
flowchart LR
    cmd[Command handler] -- "JPA, one transaction" --> w[(PostgreSQL<br/>aggregate tables)]
    cmd -- same transaction --> pm[(persist_messages)]
    job[PersistMessageBackgroundJob] -- "poll (SKIP LOCKED)" --> pm
    job -- "Internal (MongoCommand)" --> r[(MongoDB<br/>read model)]
    job -- Outbox --> mq{{RabbitMQ}}
    q[Query handler] --> r
```

## Seed data

When their tables are empty, the flight and passenger services insert sample data at startup
(`FlightDataSeeder`, `PassengerDataSeeder`): two airports, three aircraft, flight `BD467`
(`3c5c0000-97c6-fc34-2eb9-08db322230c9`) with seats `12A`–`12F`, and a passenger
(`4c5c0000-97c6-fc34-a0cb-08db322230c0`). The seeders run in every profile, including tests.
