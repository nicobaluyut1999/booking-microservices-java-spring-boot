# Monitoring

How to inspect the system locally. Everything below uses the infrastructure from
[`docker-compose.infrastructure.yaml`](../../deployments/docker-compose/docker-compose.infrastructure.yaml). There is no
alerting configuration in the repository.

## Where to look

| Question | Tool | URL |
|---|---|---|
| What did one request do across services? | Jaeger (traces) | http://localhost:16686 |
| Traces, metrics and logs side by side | Grafana | http://localhost:3000 (`admin` / `admin` by default) |
| Raw metrics | Prometheus | http://localhost:9090 |
| Logs from the services | Loki via Grafana *Explore*, or the service console | |
| Queues, consumers, dead letters | RabbitMQ management UI | http://localhost:15672 (`guest` / `guest`) |
| Outbox / inbox state | `persist_messages` table | see queries below |
| Database health | `postgres-exporter` metrics in Prometheus | `pg_up`, `pg_stat_database_*` |

Grafana is provisioned with the Prometheus, Jaeger, Tempo and Loki data sources
([`datasource.yml`](../../deployments/configs/grafana/provisioning/datasources/datasource.yml)) and with dashboards for
PostgreSQL, RabbitMQ and Node Exporter ([dashboards.md](../../deployments/configs/dashboards.md)). In Prometheus
(*Status → Targets*), the `node-exporter` target is down unless the `host-metrics` profile is running; that is
expected.

## Telemetry pipeline

```mermaid
flowchart LR
    svc[Flight / Passenger / Booking<br/>OpenTelemetry SDK] -- "OTLP gRPC :4317" --> col[OpenTelemetry Collector]
    col -- traces --> jaeger[Jaeger]
    col -- traces --> tempo[Tempo]
    col -- "metrics (remote write)" --> prom[Prometheus]
    col -- "logs (OTLP HTTP)" --> loki[Loki]
    prom -- "scrape :8889 and :8888" --> col
    prom -- scrape --> rmq[RabbitMQ :15692]
    prom -- scrape --> pgx[postgres-exporter :9187]
    grafana[Grafana] --> prom & jaeger & tempo & loki
```

The services export to `spring.otel.collector.endpoint` (default `http://localhost:4317`). If the collector is not
running, the services keep working and log export failures (`Failed to export spans`) about once a minute.
The API gateway does not export telemetry.

## Traces

In Jaeger, choose the service (`flight`, `passenger` or `booking`), pick an operation such as
`POST /api/v1/booking`, and *Find Traces*. A trace starts at the incoming HTTP request and contains its JDBC
statements. Calls between services are **not** linked into one trace: no gRPC or RabbitMQ instrumentation is
configured, so the booking request and the gRPC handling in the flight service appear as separate traces. Use the
time and the ids in the request to correlate them. Each service also emits a small trace every second for the outbox
poll (`SELECT <db>.persist_messages`); selecting an operation filters them out. See
[Observability](../architecture/observability.md).

## Outbox and inbox

Connect to a service database (`docker exec -it <postgres container> psql -U postgres -d flight_write`) and:

```sql
-- messages waiting to be published or executed
SELECT delivery_type, data_type, retry_count, next_retry_at, left(last_error, 120) AS last_error, created
FROM persist_messages
WHERE message_status = 'InProgress'
ORDER BY created;

-- throughput by type
SELECT delivery_type, data_type, message_status, count(*)
FROM persist_messages
GROUP BY 1, 2, 3
ORDER BY 1, 2, 3;
```

A record with a growing `retry_count` and a `last_error` is failing repeatedly; it is retried with exponential
backoff (capped at 5 minutes) and does not block other records. Processed records are kept; delete old ones manually
if the table grows too large for local use.

## RabbitMQ

In the management UI, *Queues and Streams* lists one queue per consuming service and contract type, e.g.
`passenger.buildingblocks.contracts.flight.FlightUpdated`, and its dead-letter queue (`... .dlq`). Messages in a
`.dlq` queue failed in the consumer three times. Inspect them with *Get messages*; after fixing the cause, move them
back with the *Move messages* (shovel) feature or republish them.

Exchanges are named after the contract type (fanout). An exchange with no bound queue (for example
`buildingblocks.contracts.booking.BookingCreated`) is expected: nothing consumes that event yet.

## Logs

Services log to the console. With the `dev` profile, the application logger is named `<service>-logger`. Logs are
also exported over OTLP to the collector and on to Loki; in Grafana *Explore*, choose Loki and filter by
`service_name`.
