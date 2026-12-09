# Security

This page describes the security model as implemented, the development-only shortcuts it takes, and the gaps that
must be closed before the system is exposed beyond a developer machine. See
[authentication and authorization](../architecture/authentication-and-authorization.md) for the token flow.

## Reporting a vulnerability

Please do **not** open a public issue for security problems. Use GitHub's private vulnerability reporting for this
repository (**Security** tab, then **Report a vulnerability**), or contact the maintainer listed in the
[README](../../README.md#maintainer). Include the affected component, a reproduction, and the impact you expect.

## What is in place

| Control | Implementation |
|---|---|
| Authentication | JWT bearer tokens issued by Keycloak, verified against its JWK set by the gateway and by every service |
| Authorization | `@PreAuthorize("hasAuthority('ADMIN')")` on every REST endpoint, with method security enabled |
| Stateless sessions | `SessionCreationPolicy.STATELESS`; no HTTP session and no cookies, so CSRF protection is disabled on purpose |
| Error handling | RFC 7807 problem details. Unexpected (5xx) errors return a generic message; the exception text is only added when the `dev` profile is active |
| Input validation | Spring `Validator`s run in the mediator `ValidationPipelineBehavior`; value objects reject invalid state in their constructors |
| SQL injection | All queries are Spring Data derived queries, QueryDSL or JPQL with bound parameters; there is no string-built SQL in the services. The only exception is the test fixture in `buildingblocks.testbase`, which truncates tables by names read from `pg_tables` |
| Message handling | The inbox deduplicates redelivered messages by AMQP `messageId`. Message types are resolved only to classes that have a registered handler |
| Static analysis | CodeQL (`security-and-quality` suite) on every push and pull request; Dependabot for Maven, GitHub Actions and Compose images |

## Development-only shortcuts

These are intentional so that the project runs with one command. They are **not** acceptable in a shared environment.

| Shortcut | Where | Production alternative |
|---|---|---|
| Default credentials (`postgres/postgres`, `guest/guest`, `admin/admin`) | `docker-compose.infrastructure.yaml`, `application.yml` | Secrets manager or orchestrator secrets, injected as environment variables (`SPRING_DATASOURCE_PASSWORD`, ...) |
| Committed Keycloak client secret `secret` | `keycloak-realm.json`, `booking.rest` | Generated per environment and never committed |
| Keycloak `start-dev` (HTTP, embedded H2) | Compose file | `start` with TLS, a PostgreSQL database and a hostname |
| Plaintext gRPC without authentication | `GrpcClientsConfiguration`, gRPC servers on 9092/9093 | mTLS between services, or call credentials carrying the caller's JWT |
| Unauthenticated management ports (RabbitMQ UI, Grafana, Prometheus, Jaeger, Mongo) | Compose file | Private network only, with authentication enabled |
| `dev` profile active by default (`spring.profiles.active: dev`) | each `application.yml` | Explicit profile per environment; `dev` adds exception text to error responses |
| `clean-disabled: false` for Flyway | `application-dev.yml` | `true` everywhere except throwaway databases |

## Known gaps

| Gap | Risk | Suggested fix |
|---|---|---|
| JWT `iss` and `aud` are not validated, only the signature and expiry | A token issued by the same Keycloak for another client is accepted | Configure `issuer-uri` and add an audience validator |
| Single coarse role (`ADMIN`) for all endpoints | No least privilege | Introduce per-capability roles or scopes |
| Auditing records a fixed user id (`JpaAuditorAwareImpl` returns `1`) | `created_by` / `last_modified_by` are meaningless | Resolve the subject from the `SecurityContext`. This needs a schema change because the columns are `BIGINT` and Keycloak subjects are UUIDs |
| No rate limiting at the gateway | Abuse of public endpoints | Spring Cloud Gateway `RequestRateLimiter` with Redis |
| CORS uses Spring defaults with no allowed origins configured | Browser clients on other origins are rejected (safe by default) | Configure explicit allowed origins when a browser client exists |
| Test infrastructure (`buildingblocks.testbase`, Testcontainers) is on the main classpath of `buildingblocks` | Larger attack surface and artifact size | Move it to a separate test-support module or a `test-jar` |
| Spring Boot 3.4.x is past open-source support | Future CVEs may not be patched in OSS releases | Plan the migration to Spring Boot 4.x (see the audit) |

## Secrets handling for contributors

- Never commit real credentials. `.env` files are git-ignored; use `deployments/docker-compose/.env.example` as a template.
- Spring properties can be overridden with environment variables using relaxed binding. For example,
  `spring.datasource.password` becomes `SPRING_DATASOURCE_PASSWORD`. See [configuration](../development/configuration.md).
