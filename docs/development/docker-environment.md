# Docker environment

The repository ships one Compose file, [`deployments/docker-compose/docker-compose.infrastructure.yaml`](../../deployments/docker-compose/docker-compose.infrastructure.yaml).
It starts the **infrastructure** the services depend on. The Java services themselves are not containerised; you run
them from your IDE or with Maven (see [local development](local-development.md)).

## Start and stop

```bash
# from the repository root
docker compose -f deployments/docker-compose/docker-compose.infrastructure.yaml up -d

# check status and health
docker compose -f deployments/docker-compose/docker-compose.infrastructure.yaml ps

# stop (keeps volumes)
docker compose -f deployments/docker-compose/docker-compose.infrastructure.yaml down

# stop and delete all data (PostgreSQL, MongoDB, RabbitMQ volumes)
docker compose -f deployments/docker-compose/docker-compose.infrastructure.yaml down -v
```

Wait until `postgres`, `rabbitmq`, `mongo` and `keycloak` report `healthy` before starting the services:
the services run Flyway migrations at startup and validate JWTs against Keycloak.

## Services

| Service | Image | Host port(s) | Purpose |
|---|---|---|---|
| `postgres` | `postgres:17` | 5432 | Write-side databases `flight_write`, `passenger_write`, `booking_write` |
| `mongo` | `mongo:8.0` | 27017 | Read-side databases `flight_read`, `passenger_read`, `booking_read` |
| `rabbitmq` | `rabbitmq:4.0-management` | 5672, 15672 (UI), 15692 (metrics) | Integration events between services |
| `keycloak` | `quay.io/keycloak/keycloak:26.0` | 8080 | OpenID Connect provider, realm `keycloak-realm` |
| `otel-collector` | `otel/opentelemetry-collector-contrib:0.118.0` | 4317 (OTLP gRPC), 4318 (OTLP HTTP), 8888 (own metrics), 8889 (application metrics), 13133 (health) | Receives telemetry from the services |
| `jaeger-all-in-one` | `jaegertracing/all-in-one:1.65.0` | 16686 | Trace UI |
| `tempo` | `grafana/tempo:2.7.0` | 3200 | Trace storage for Grafana |
| `loki` | `grafana/loki:3.3.2` | 3100 | Log storage for Grafana |
| `prometheus` | `prom/prometheus:v3.1.0` | 9090 | Metrics |
| `postgres-exporter` | `quay.io/prometheuscommunity/postgres-exporter:v0.16.0` | 9187 | PostgreSQL metrics |
| `grafana` | `grafana/grafana:11.4.0` | 3000 | Dashboards over Prometheus, Tempo, Loki, Jaeger |
| `node-exporter` | `prom/node-exporter:v1.8.2` | 9101 | Host metrics (profile `host-metrics`) |
| `cadvisor` | `gcr.io/cadvisor/cadvisor:v0.49.1` | 8088 | Container metrics (profile `host-metrics`) |

All images are pinned to explicit versions so that a fresh checkout behaves the same as the one that was tested.
Dependabot (`.github/dependabot.yml`) proposes version bumps.

Enable the optional host metrics with:

```bash
docker compose -f deployments/docker-compose/docker-compose.infrastructure.yaml --profile host-metrics up -d
```

## What is provisioned automatically

| What | How |
|---|---|
| Write-side databases | [`configs/postgres/init-databases.sql`](../../deployments/configs/postgres/init-databases.sql) runs once, when the `postgres-data` volume is first created. Tables are created by each service's Flyway migrations. |
| Keycloak realm, client and role | [`configs/keycloak/keycloak-realm.json`](../../deployments/configs/keycloak/keycloak-realm.json) is imported on every start (`start-dev --import-realm`). |
| Grafana data sources and dashboards | [`configs/grafana/provisioning`](../../deployments/configs/grafana/provisioning) and [`configs/grafana/dashboards`](../../deployments/configs/grafana/dashboards). |
| RabbitMQ exchanges, queues, bindings | Consumers declare their exchanges, queues and dead-letter queues at startup; publishers declare an exchange before its first message (see [event-driven architecture](../architecture/event-driven-architecture.md)). |
| MongoDB collections | Created on first write by Spring Data MongoDB. |

> If you created the `postgres-data` volume with an older version of this file, the init script did not run and the
> `*_write` databases do not exist. Run `docker compose ... down -v` once, or create them manually:
> `docker exec -it postgres psql -U postgres -c "CREATE DATABASE flight_write"` (and the same for `passenger_write`, `booking_write`).

## Credentials

Defaults are development-only and can be overridden through environment variables or a `.env` file placed next to the
compose file. Copy [`deployments/docker-compose/.env.example`](../../deployments/docker-compose/.env.example) to `.env`;
`.env` is git-ignored.

| Variable | Default | Used by |
|---|---|---|
| `POSTGRES_USER` / `POSTGRES_PASSWORD` | `postgres` / `postgres` | PostgreSQL, postgres-exporter |
| `RABBITMQ_USER` / `RABBITMQ_PASSWORD` | `guest` / `guest` | RabbitMQ |
| `KEYCLOAK_ADMIN_USER` / `KEYCLOAK_ADMIN_PASSWORD` | `admin` / `admin` | Keycloak admin console (http://localhost:8080/admin) |
| `GRAFANA_ADMIN_USER` / `GRAFANA_ADMIN_PASSWORD` | `admin` / `admin` | Grafana |

If you change PostgreSQL or RabbitMQ credentials, override them for the services too, for example
`SPRING_DATASOURCE_PASSWORD` and `SPRING_RABBITMQ_PASSWORD` (see [configuration](configuration.md)).

## Keycloak in development mode

Keycloak runs with `start-dev`: HTTP only, in-container H2 storage, and the realm is re-imported on start. Changes made
in the admin console are lost when the container is recreated; put lasting changes into `keycloak-realm.json`.
This mode is not suitable for anything other than local development.

The container also runs with `--features-disabled=organization`. Keycloak 26.0.x (the `26.0` tag resolves to 26.0.8)
aborts the realm import with `Session not bound to a realm` when the realm contains a client service account and the
organization feature is enabled. The project does not use organizations. The flag can be dropped after upgrading to
a Keycloak version where the import succeeds; check by starting the container and requesting a token.

## Validate the file

```bash
docker compose -f deployments/docker-compose/docker-compose.infrastructure.yaml config -q
```

The `validate-infrastructure` job in [`.github/workflows/ci.yml`](../../.github/workflows/ci.yml) runs the same check on
every pull request.
