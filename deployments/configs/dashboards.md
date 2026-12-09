# Dashboards

Grafana loads the dashboards in [`grafana/dashboards`](grafana/dashboards) at startup
(see [`grafana/provisioning/dashboards/dashboard.yml`](grafana/provisioning/dashboards/dashboard.yml)):

| File | Source | Needs |
|---|---|---|
| `postgresql.json` | [PostgreSQL Exporter Quickstart and Dashboard](https://grafana.com/grafana/dashboards/14114-postgres-overview/) | `postgres-exporter` (default) |
| `rabbitmq.json` | [RabbitMQ-Overview](https://grafana.com/grafana/dashboards/10991-rabbitmq-overview/) | RabbitMQ Prometheus plugin on port 15692 (default) |
| `node-exporter.json` | [Node Exporter Quickstart and Dashboard](https://grafana.com/grafana/dashboards/13978-node-exporter-quickstart-and-dashboard/) | `node-exporter`, started only with the `host-metrics` Compose profile |

There is no dashboard for the Java services yet. Their HTTP server metrics are in Prometheus as
`http_server_request_duration_seconds` (labels include `job` = service name, `http_route`, `http_response_status_code`);
traces are in Jaeger and Tempo, and logs in Loki.
