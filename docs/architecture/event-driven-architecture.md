# Event-driven architecture

Services exchange **integration events** through RabbitMQ. Reliability comes from three tables-in-one: every service
has a `persist_messages` table that holds outbox records (to publish), internal records (to execute locally) and
inbox records (received messages), distinguished by `delivery_type`.

The implementation is in
[`buildingblocks/outboxprocessor`](../../src/buildingblocks/src/main/java/buildingblocks/outboxprocessor) and
[`buildingblocks/rabbitmq`](../../src/buildingblocks/src/main/java/buildingblocks/rabbitmq).

## Publishing: the transactional outbox

```mermaid
sequenceDiagram
    autonumber
    participant H as Command handler
    participant T as TransactionPipelineBehavior
    participant DB as PostgreSQL
    participant J as PersistMessageBackgroundJob (every 1 s)
    participant MQ as RabbitMQ

    T->>DB: BEGIN
    T->>H: handle(command)
    H->>DB: INSERT/UPDATE aggregate
    T->>DB: INSERT persist_messages (Outbox + Internal)
    T->>DB: COMMIT
    loop every second
        J->>DB: SELECT pending ids (InProgress, next_retry_at due) ORDER BY created LIMIT 100
        loop each id, own transaction
            J->>DB: SELECT ... FOR UPDATE SKIP LOCKED
            J->>MQ: publish to fanout exchange, wait for publisher confirm
            J->>DB: status = Processed, COMMIT
        end
    end
```

- **Atomicity.** Outbox records are inserted in the transaction that changes the aggregate.
- **Isolation of failures.** Each record is processed in its own transaction. A failure increments `retry_count`,
  stores `last_error`, and sets `next_retry_at` with exponential backoff (2 s, 4 s, 8 s, ... capped at 5 minutes);
  the records after it are still processed.
- **Multiple instances.** `FOR UPDATE SKIP LOCKED` lets several instances of a service run the job without
  processing the same record twice at the same moment.
- **Broker acknowledgement.** The connection factory uses publisher confirms; a record is marked `Processed` only
  after the broker confirmed the message (10 s timeout).
- **Message identity.** The AMQP `messageId` is the outbox record id, which stays the same across retries. The
  message `type` is the contract's fully qualified class name; `correlationId` and an `occurredOn` header are set too.

Delivery is **at least once**: if the process stops after the broker confirmed a message but before the status
update commits, the message is published again. Consumers must deduplicate, which the inbox does.

Records retry indefinitely (at most every 5 minutes); there is no dead-letter state for outbox records. A record
that can never succeed stays `InProgress` with its `last_error` until someone fixes or removes it.

## Topology

[`RabbitmqTopology`](../../src/buildingblocks/src/main/java/buildingblocks/rabbitmq/RabbitmqTopology.java) defines the
naming used by publishers and consumers:

| Object | Name | Declared by |
|---|---|---|
| Exchange (durable fanout) | contract type, e.g. `buildingblocks.contracts.flight.FlightUpdated` | publisher (before first publish) and consumer (at startup) |
| Queue (durable) | `<spring.application.name>.<contract type>`, e.g. `passenger.buildingblocks.contracts.flight.FlightUpdated` | consumer |
| Dead-letter queue | `<queue>.dlq` | consumer |

```mermaid
flowchart LR
    subgraph flight[Flight service]
        fo[(persist_messages<br/>Outbox)]
    end
    ex{{exchange<br/>buildingblocks.contracts.flight.FlightUpdated<br/>fanout}}
    q[[queue<br/>passenger.buildingblocks.contracts.flight.FlightUpdated]]
    dlq[[queue<br/>... .dlq]]
    subgraph passenger[Passenger service]
        l[FlightUpdatedListener]
        pi[(persist_messages<br/>Inbox)]
    end

    fo -- publish --> ex
    ex --> q
    q -- consume --> l
    l --> pi
    q -. rejected after 3 attempts .-> dlq
```

Because exchanges are fanout and each consuming service has its own queue, every interested service receives every
event, and adding a consumer does not affect the others.

## Consuming: the inbox

[`RabbitmqConfiguration`](../../src/buildingblocks/src/main/java/buildingblocks/rabbitmq/RabbitmqConfiguration.java)
finds every `MessageHandler<T>` bean, declares one queue per contract type, and starts a single listener container
for all of them. For each message:

1. The handler is chosen by the message `type`. Messages of an unknown type are logged and dropped; payload types
   are only ever resolved from registered handlers, never loaded from the message.
2. In one transaction: if an inbox record with the message id exists, the message is a redelivery and is skipped;
   otherwise the inbox record is inserted, the handler runs, and the record is marked `Processed`.
3. If the handler throws, the transaction rolls back and the listener retries the message (3 attempts, backoff 1 s,
   2 s, up to 10 s). After the last attempt the message is rejected without requeue and goes to the dead-letter queue.

Messages without a message id get a random one with a warning; such messages cannot be deduplicated.

## Internal commands: updating the read model

Internal records follow the same path as outbox records, but instead of publishing, the job deserializes the record
into its command class (for example `ReserveSeatMongoCommand`) and sends it through the mediator, which updates
MongoDB. The class name stored in the record was written by the service itself. Reads from MongoDB are therefore
**eventually consistent** with the write model.

## Operational notes

- Message processing state is in each service's `persist_messages` table; see
  [Monitoring](../operations/monitoring.md) for queries.
- Dead-lettered messages can be inspected and moved back with the RabbitMQ management UI (`http://localhost:15672`).
- Traces are not propagated through RabbitMQ (no messaging instrumentation is configured).
