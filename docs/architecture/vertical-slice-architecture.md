# Vertical slice architecture

Code inside each service is organised **by feature, not by technical layer**. A feature (a "slice") owns everything it
needs, from the HTTP endpoint down to the handler, so a change to one use case touches one folder.

![Vertical slice architecture](../../assets/vertical-slice-architecture.png)

## Layout of a service

Taken from the flight service (`src/services/flight/src/main/java/io/bookingmicroservices/flight`):

```text
flight/
├── FlightApplication.java          # Spring Boot entry point
├── FlightConfigurations.java       # @Import of the building blocks this service uses
├── EventMapperImpl.java            # domain event -> integration event / internal command
├── grpcserver/
│   └── FlightServiceGrpcImpl.java  # gRPC endpoint used by the booking service
├── data/
│   ├── jpa/entities, repositories, seeds   # write model (PostgreSQL)
│   └── mongo/documents, repositories       # read model (MongoDB)
├── flights/                        # one folder per aggregate
│   ├── models/Flight.java          # aggregate root (DDD)
│   ├── valueobjects/               # FlightId, FlightNumber, Price, ...
│   ├── exceptions/                 # FlightNotFoundException, FlightAlreadyExistException
│   ├── dtos/, enums/
│   └── features/
│       ├── Mappings.java           # mapping between aggregate, entity, document and DTOs
│       ├── createflight/           # one folder per use case
│       │   ├── CreateFlightController.java
│       │   ├── CreateFlightRequestDto.java
│       │   ├── CreateFlightCommand.java
│       │   ├── CreateFlightCommandValidator.java
│       │   ├── CreateFlightCommandHandler.java
│       │   ├── FlightCreatedDomainEvent.java
│       │   ├── CreateFlightMongoCommand.java          # read-model projection
│       │   └── CreateFlightMongoCommandHandler.java
│       ├── updateflight/, deleteflight/
│       ├── getflightbyid/, getavailableflights/
├── aircrafts/, airports/, seats/   # same shape
```

## Rules the code follows

- **One controller per endpoint.** Controllers translate the HTTP request into a command or query and call `IMediator.send`.
  They contain no business logic.
- **One handler per command or query**, discovered by the mediator through its generic type.
- **Aggregates are persistence-ignorant.** `Flight`, `Seat`, `Passenger` and `Booking` extend `AggregateRoot` and are
  mapped to separate JPA entities (`FlightEntity`, ...) and MongoDB documents (`FlightDocument`, ...) by `Mappings`.
- **Shared code lives in `buildingblocks`.** Mediator, outbox/inbox, RabbitMQ topology, security, error handling,
  persistence and test infrastructure are shared libraries, not copied per service.
- **Cross-service contracts are explicit.** Integration events live in `buildingblocks.contracts.<service>`, and gRPC
  contracts are `.proto` files. The booking service keeps its own copy of `flight.proto` and `passenger.proto`.

## Trade-offs

| Benefit | Cost |
|---|---|
| A feature can be read, changed and deleted in one place. | Some duplication between slices (mappings, similar handlers) is accepted on purpose. |
| Handlers can choose their own data access (JPA, QueryDSL, MongoDB). | Conventions must be enforced in code review; there is no layer that forces them. |
| Cross-cutting concerns are added once, as mediator pipeline behaviors. | Debugging goes through the mediator indirection; `LogPipelineBehavior` logs each request type to help. |

## References

- Jimmy Bogard, [Vertical Slice Architecture](https://jimmybogard.com/vertical-slice-architecture/)
- [REPR design pattern](https://deviq.com/design-patterns/repr-design-pattern)
- Kamil Grzybek, [Feature folders](http://www.kamilgrzybek.com/design/feature-folders/)
