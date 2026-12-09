# CQRS and the mediator

Every use case is a **command** (changes state) or a **query** (reads state). Controllers, gRPC endpoints and the
outbox processor never call handlers directly: they hand a request object to `IMediator`, which finds the single handler
for that request type and runs it through a pipeline of cross-cutting behaviors.

The mediator is implemented in this repository ([`buildingblocks/mediator`](../../src/buildingblocks/src/main/java/buildingblocks/mediator));
it is not a third-party library.

## Contracts

| Type | Purpose | Example |
|---|---|---|
| `ICommand<TResponse>` | Request that changes state | `CreateBookingCommand implements ICommand<BookingDto>` |
| `ICommandHandler<TCommand, TResponse>` | Exactly one per command type | `CreateBookingCommandHandler` |
| `IQuery<TResponse>` | Request that only reads | `GetAvailableSeatsQuery implements IQuery<List<SeatDto>>` |
| `IQueryHandler<TQuery, TResponse>` | Exactly one per query type | `GetAvailableSeatsQueryHandler` |
| `IPipelineBehavior<TRequest, TResponse>` | Wraps every request | `LogPipelineBehavior`, `ValidationPipelineBehavior`, `TransactionPipelineBehavior` |
| `INotification` / `INotificationHandler` | Fire-and-forget in-process notification | Available, not used by the services today |

Handlers are ordinary Spring beans. The mediator resolves them by generic type with `ResolvableType`, caches the result per
request class, and fails fast with `IllegalStateException` if zero or more than one handler is registered for a command or query.

## Request pipeline

```mermaid
sequenceDiagram
    autonumber
    participant C as Controller / gRPC service / outbox processor
    participant M as Mediator
    participant L as LogPipelineBehavior
    participant V as ValidationPipelineBehavior
    participant T as TransactionPipelineBehavior
    participant H as Command handler
    participant D as EventDispatcher
    participant DB as PostgreSQL

    C->>M: send(command)
    M->>L: handle(command, next)
    L->>V: next()
    V->>V: run matching Spring Validator
    V->>T: next()
    T->>DB: begin transaction
    T->>H: next()
    H->>H: load / create aggregate, raise domain events
    H->>DB: save entity
    H-->>T: response
    T->>D: dispatch domain events raised on this thread
    D->>DB: insert outbox rows (integration events + internal commands)
    T->>DB: commit
    T-->>L: response
    L-->>C: response (elapsed time logged)
```

Behaviors are registered in `MediatorConfiguration` as prototype beans. Unlike handlers, they are generic over every
request type, so the mediator looks them up by raw type (`IPipelineBehavior`) in registration order; a lookup by
`IPipelineBehavior<Object, Object>` silently found nothing on Spring Framework 6.2.15, which disabled the whole
pipeline. `MediatorPipelineTest` guards against that. They execute in this order:

1. **`LogPipelineBehavior`**: logs the request type and elapsed time, and logs and rethrows failures.
2. **`ValidationPipelineBehavior`**: finds the first `org.springframework.validation.Validator` bean that `supports()` the
   request class (for example `CreateBookingCommandValidator`) and throws `ValidationException` (HTTP 400) on the first error.
3. **`TransactionPipelineBehavior`**: runs the handler in a `TransactionTemplate`. After the handler returns, it collects the
   domain events raised by aggregates on the current thread and passes them to the `EventDispatcher` *inside the same
   transaction*. Any exception rolls back the transaction and discards the collected events.

## Write side and read side

| | Write side | Read side |
|---|---|---|
| Store | PostgreSQL (Spring Data JPA, Flyway) | MongoDB (Spring Data MongoDB) |
| Model | JPA entities (`FlightEntity`, `SeatEntity`, ...) mapped from DDD aggregates | Denormalised documents (`FlightDocument`, `SeatDocument`, ...) |
| Updated by | Command handlers | `*MongoCommand` handlers executed by the outbox processor |
| Read by | Command handlers (existence and invariant checks) | Query handlers |

The read model is **eventually consistent**. After a command commits, the matching `*MongoCommand` (for example
`CreateFlightMongoCommand`) is stored as an *internal* message in the `persist_messages` table and executed by the
background processor about a second later. A query issued immediately after a command may not see the change yet.
See [event-driven architecture](event-driven-architecture.md) for the processor itself.

```mermaid
flowchart LR
    subgraph Write["Write side (transaction)"]
        CMD[Command handler] --> AGG[Aggregate raises domain event]
        AGG --> ENT[(PostgreSQL entity)]
        AGG --> MAP[EventMapper]
        MAP --> OUT[(persist_messages<br/>Outbox row)]
        MAP --> INT[(persist_messages<br/>Internal row)]
    end
    subgraph Async["Background processor (every second)"]
        INT --> MC[*MongoCommand handler]
        OUT --> RMQ[[RabbitMQ]]
    end
    MC --> DOC[(MongoDB document)]
    Q[Query handler] --> DOC
```

## Domain events to integration events and internal commands

Each service provides an `EventMapper` implementation (`EventMapperImpl`) that turns one domain event into:

- an **integration event** from `buildingblocks.contracts` (for example `FlightCreated`), published to RabbitMQ for other services, and
- an **internal command** (for example `CreateFlightMongoCommand`), executed locally to update the read model.

```java
// flight service, EventMapperImpl (abridged)
case FlightCreatedDomainEvent e -> new FlightCreated(e.id());                 // integration event
case FlightCreatedDomainEvent e -> new CreateFlightMongoCommand(e.id(), ...); // internal command
```

## Adding a feature (vertical slice)

1. Create a package under the aggregate's `features` folder, for example `flights/features/cancelflight`.
2. Add the request DTO, the command or query record, its handler, an optional `Validator`, and the controller.
3. If the aggregate raises a new domain event, map it in the service's `EventMapperImpl`, add the integration-event
   contract to `buildingblocks.contracts.<service>` if other services need it, and add the `*MongoCommand` plus its handler
   if the read model must change.
4. Add a Flyway migration (`V<n>__description.sql`) for any schema change; `ddl-auto` is `validate`.
5. Add unit tests for the handler and an integration test that goes through `fixture.send(...)`.

See [vertical slice architecture](vertical-slice-architecture.md) for the folder layout.
