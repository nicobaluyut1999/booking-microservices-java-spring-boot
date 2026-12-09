# Documentation

Technical documentation for the booking microservices. Everything here describes the code in this repository;
where a capability is partial or missing, the page says so.

## Architecture

| Page | What it covers |
|---|---|
| [System overview](architecture/system-overview.md) | Components, ports, request and event flows at a glance |
| [Microservices architecture](architecture/microservices-architecture.md) | Service boundaries, responsibilities, API gateway routing |
| [Domain-driven design](architecture/domain-driven-design.md) | Aggregates, value objects, domain events, invariants |
| [Vertical slice architecture](architecture/vertical-slice-architecture.md) | Feature folders and the rules the code follows |
| [CQRS and the mediator](architecture/cqrs-and-mediator.md) | Commands, queries, pipeline behaviors, read models |
| [Event-driven architecture](architecture/event-driven-architecture.md) | Outbox, inbox, RabbitMQ topology, delivery guarantees |
| [Synchronous communication](architecture/synchronous-communication.md) | gRPC between booking, flight and passenger |
| [Database design](architecture/database-design.md) | PostgreSQL schemas, Flyway migrations, MongoDB read models |
| [Authentication and authorization](architecture/authentication-and-authorization.md) | Keycloak, JWT validation, roles |
| [Observability](architecture/observability.md) | OpenTelemetry, traces, metrics, logs |

## Development

| Page | What it covers |
|---|---|
| [Local development](development/local-development.md) | Prerequisites, build, run, first requests |
| [Docker environment](development/docker-environment.md) | The infrastructure compose file |
| [Testing strategy](development/testing-strategy.md) | Unit, integration and end-to-end tests |
| [Configuration](development/configuration.md) | Properties, ports and environment-variable overrides |

## Operations

| Page | What it covers |
|---|---|
| [Deployment](operations/deployment.md) | Current deployment status and what production would require |
| [Monitoring](operations/monitoring.md) | Inspecting logs, metrics and traces locally |
| [Troubleshooting](operations/troubleshooting.md) | Common failures and how to fix them |
| [Security](operations/security.md) | Security model, known gaps, reporting vulnerabilities |

## Audit

| Page | What it covers |
|---|---|
| [Repository audit (December 2026)](audit/repository-audit-2026-12.md) | Findings from the code review and their remediation status |
