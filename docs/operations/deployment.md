# Deployment

## Current status

This repository is a **reference implementation for local development and learning**. It has not been deployed to a
shared or production environment, and nothing in it has been load-tested or hardened for one.

What exists today:

| Capability | Status |
|---|---|
| Build all modules with one command (`./mvnw verify`) | Yes, root aggregator POM |
| Automated build and tests on every push and pull request | Yes, [`.github/workflows/ci.yml`](../../.github/workflows/ci.yml) |
| Static security analysis | Yes, CodeQL ([`.github/workflows/codeql.yml`](../../.github/workflows/codeql.yml)) |
| Dependency update PRs | Yes, Dependabot ([`.github/dependabot.yml`](../../.github/dependabot.yml)) |
| Draft release notes | Yes, Release Drafter on pushes to `main`; publishing a release is manual |
| Executable JARs | Yes, `spring-boot-maven-plugin` produces `target/<service>-1.0.0.jar` for the gateway and each service |
| Infrastructure for local development | Yes, [Docker Compose](../development/docker-environment.md) |
| Container images for the services | **No Dockerfiles yet** |
| Kubernetes / Helm / Terraform manifests | **No** |
| Environment-specific configuration (staging, production profiles) | **No**; only `dev` and `test` profiles |

## Running the packaged services

```bash
./mvnw -DskipTests package

java -jar src/services/flight/target/flight-1.0.0.jar
java -jar src/services/passenger/target/passenger-1.0.0.jar
java -jar src/services/booking/target/booking-1.0.0.jar
java -jar src/apigateway/target/apigateway-1.0.0.jar
```

Every property can be overridden with environment variables (relaxed binding), for example:

```bash
SPRING_PROFILES_ACTIVE=dev \
SPRING_DATASOURCE_URL=jdbc:postgresql://db.internal:5432/flight_write \
SPRING_DATASOURCE_PASSWORD=... \
SPRING_RABBITMQ_HOST=rabbitmq.internal \
SPRING_DATA_MONGODB_URI=mongodb://mongo.internal:27017/flight_read \
SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_JWKSETURI=https://idp.example.com/realms/booking/protocol/openid-connect/certs \
SPRING_OTEL_COLLECTOR_ENDPOINT=http://otel-collector.internal:4317 \
java -jar src/services/flight/target/flight-1.0.0.jar
```

See [configuration](../development/configuration.md) for the full list.

## What a production deployment would need

The list below is the work required, not a description of something that exists.

1. **Container images**: one image per service, built with `spring-boot:build-image` or a multi-stage Dockerfile, running as a non-root user.
2. **Externalised configuration and secrets**: no default credentials; secrets from the platform (Kubernetes Secrets, Vault, ...).
3. **Health probes**: add `spring-boot-starter-actuator` and expose `/actuator/health/liveness` and `/readiness`.
   Actuator is not on the classpath today.
4. **Identity provider in production mode**: Keycloak `start` with TLS and a persistent database; issuer and audience validation in the services.
5. **Secured service-to-service traffic**: TLS or mTLS for gRPC and AMQP.
6. **Messaging operations**: dead-letter queues, consumer retry backoff and publisher confirms already exist (see
   [event-driven architecture](../architecture/event-driven-architecture.md)). Still missing: alerting on dead-letter
   queue depth and on outbox rows whose `retry_count` keeps growing, and a procedure for replaying dead-lettered messages.
7. **Database operations**: managed PostgreSQL and MongoDB with backups. Flyway runs at startup today; in production
   consider running migrations as a separate step.
8. **Horizontal scaling**: the outbox processor locks rows with `SELECT ... FOR UPDATE SKIP LOCKED`, so several instances
   of a service can run without publishing a message twice from the outbox. This has not been exercised under load.
9. **Observability backends** sized for retention, and alerts on error rate, latency and queue depth.
