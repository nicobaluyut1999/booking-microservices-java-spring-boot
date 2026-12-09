# Observability

The flight, passenger and booking services emit traces, metrics and logs with OpenTelemetry and send them over
OTLP/gRPC to an OpenTelemetry Collector, which fans them out to the back ends in the Compose environment. The API
gateway is not instrumented.

The statements on this page were checked against a local run of the Compose infrastructure and the four
applications (December 2026).

## Components

| Part | Code / config | Role |
|---|---|---|
| SDK setup | [`OtelCollectorConfiguration`](../../src/buildingblocks/src/main/java/buildingblocks/otel/collector/OtelCollectorConfiguration.java) | Builds the `OpenTelemetry` SDK with OTLP/gRPC exporters for spans, metrics and logs; resource attributes from `spring.otel.collector.service-name` and `service-version` |
| Instrumentation | `opentelemetry-spring-boot-starter` 2.12 | Uses that SDK; instruments Spring MVC (HTTP server spans and metrics), JDBC (statement spans) and Logback (log export) |
| Collector | [`otel-collector-config.yaml`](../../deployments/configs/otel-collector-config.yaml) | Receives OTLP on 4317/4318; batches; exports traces to Jaeger and Tempo, metrics to Prometheus (remote write and a scrape endpoint on 8889), logs to Loki |
| Back ends | Compose file | Jaeger (16686), Tempo (3200), Prometheus (9090), Loki (3100), Grafana (3000) |

## Distributed tracing

```mermaid
sequenceDiagram
    autonumber
    participant B as Booking service
    participant F as Flight service
    participant C as OTel Collector
    participant J as Jaeger / Tempo

    Note over B: trace A: POST /api/v1/booking<br/>spans: HTTP server, JDBC statements
    B->>F: gRPC GetById / GetAvailableSeats / ReserveSeat<br/>(no trace context propagated)
    Note over F: separate traces: JDBC statements<br/>(no gRPC server span)
    B-->>C: OTLP spans (batched)
    F-->>C: OTLP spans (batched)
    C-->>J: export
```

What a trace contains today:

- an HTTP server span per incoming REST request (`POST /api/v1/booking`, `GET /api/v1/flight/{id}`, ...);
- child spans for JDBC statements and connection acquisition (`INSERT booking_write.bookings`,
  `HikariDataSource.getConnection`).

What it does not contain:

- **gRPC calls.** No gRPC instrumentation is configured, so the booking service's calls to flight and passenger
  have no client spans, and the work they trigger in the flight and passenger services appears as unrelated traces.
- **RabbitMQ.** Publishing from the outbox and consuming in the inbox are not traced, and no trace context travels
  in the message headers.
- **MongoDB** queries.

Because the outbox processor queries `persist_messages` every second, each service also produces a short trace per
poll (`SELECT <db>.persist_messages`). Filter by operation (for example `POST /api/v1/booking`) when searching.

Closing the gaps would mean adding gRPC instrumentation (client and server interceptors from
`opentelemetry-grpc-1.6`) and injecting/extracting the W3C `traceparent` header in the outbox publisher and the
RabbitMQ listener.

## Metrics

| Metric | Source | Labels |
|---|---|---|
| `http_server_request_duration_seconds` (histogram) | Services, via the collector | `job` (service name), `http_route`, `http_request_method`, `http_response_status_code` |
| `rabbitmq_*` | RabbitMQ Prometheus plugin (scraped on 15692) | queue, vhost, ... |
| `pg_*` | postgres-exporter (scraped on 9187) | database, ... |
| `otelcol_*` | Collector's own metrics (scraped on 8888) | |

JVM, connection-pool and outbox metrics are not exported by the services. The application metrics reach Prometheus
twice: by remote write (label `job="<service>"`) and through the collector's scrape endpoint (label
`job="otel-collector"`). Filter on `job` to avoid double counting.

## Logs

Application logs go to the console and, through the Logback instrumentation, to the collector and on to Loki,
labeled `service_name` (`flight`, `passenger`, `booking`). In Grafana, *Explore* → Loki →
`{service_name="booking"}`.

## Behavior without the collector

If nothing listens on the OTLP endpoint, the services keep running; the exporters drop the data and log
`Failed to export spans/metrics/logs` (rate-limited to about once a minute). This is what happens in the
integration tests.

See [Monitoring](../operations/monitoring.md) for how to use these tools day to day.
