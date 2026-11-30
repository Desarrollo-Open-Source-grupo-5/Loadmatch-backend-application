# Architecture Decision Records (ADRs) — LoadMatch Platform

This document maintains Architecture Decision Records (ADRs) for the **LoadMatch Platform** following the [Michael Nygard format](https://cognitect.com/blog/2011/11/15/documenting-architecture-decisions).

---

## Index

- [ADR-001: Modular Monolith with Layered Architecture and Domain-Driven Design](#adr-001-modular-monolith-with-layered-architecture-and-domain-driven-design)
- [ADR-002: Command Query Responsibility Segregation (CQRS) Pattern](#adr-002-command-query-responsibility-segregation-cqrs-pattern)
- [ADR-003: Anti-Corruption Layer (ACL) and Context Facades for Cross-Context Integration](#adr-003-anti-corruption-layer-acl-and-context-facades-for-cross-context-integration)
- [ADR-004: Decoupling Domain Aggregates from JPA Persistence Entities](#adr-004-decoupling-domain-aggregates-from-jpa-persistence-entities)
- [ADR-005: Functional Error Handling with Sealed Result Type](#adr-005-functional-error-handling-with-sealed-result-type)
- [ADR-006: Stateless JWT Authentication and Spring Security Integration](#adr-006-stateless-jwt-authentication-and-spring-security-integration)
- [ADR-007: Standardized Technology Packaging Taxonomy for Infrastructure](#adr-007-standardized-technology-packaging-taxonomy-for-infrastructure)
- [ADR-008: Aggregate Invariant Encapsulation and Reconstitution Factory Pattern](#adr-008-aggregate-invariant-encapsulation-and-reconstitution-factory-pattern)
- [ADR-009: Standardized Domain Event Dispatching via DomainEventPublisher](#adr-009-standardized-domain-event-dispatching-via-domaineventpublisher)
- [ADR-010: Adoption of RFC 9457 Problem Details for REST Error Responses](#adr-010-adoption-of-rfc-9457-problem-details-for-rest-error-responses)
- [ADR-011: Virtual Threads and Concurrency Optimization via Project Loom](#adr-011-virtual-threads-and-concurrency-optimization-via-project-loom)
- [ADR-012: PostgreSQL as Relational Database](#adr-012-postgresql-as-relational-database)
- [ADR-013: Containerized Deployment on Render](#adr-013-containerized-deployment-on-render)
- [ADR-014: Carrier Document Validation and Automatic Enablement](#adr-014-carrier-document-validation-and-automatic-enablement)

---

## ADR-001: Modular Monolith with Layered Architecture and Domain-Driven Design

### Status
Accepted

### Context
The platform requires clear boundaries between distinct business domains (identity, company and carrier profiles, fleet, freight publishing, matching, and trip execution) while maintaining development velocity for a five-member team, transactional simplicity, and operational manageability without the distributed systems overhead of microservices.

### Decision
We structure the system as a **Modular Monolith** applying **Domain-Driven Design (DDD)** and **Classic 4-Layer Architecture**:
1. **Bounded Contexts**: `iam`, `profiles`, `fleet`, `freight`, `matching`, `trip`, and `shared`.
2. **Layer Separation**: Each context defines `domain`, `application`, `infrastructure`, and `interfaces`.
3. **Dependency Rule**: Dependencies point inward toward the `domain` layer. Domain classes must never depend on application, infrastructure, or interface layers.
4. **Anti-Corruption Layer (ACL)**: Cross-context communication is governed through explicit facades (e.g., `IamContextFacade`, `ProfilesContextFacade`) and domain integration events.

### Consequences
- **Positive**: Strict domain boundaries, high testability of business logic without database dependencies, clean evolution path toward independent services if needed.
- **Negative**: Requires mapping layers (`*PersistenceAssembler`, `*ResourceAssembler`) between domain models, persistence entities, and REST resources.

---

## ADR-002: Command Query Responsibility Segregation (CQRS) Pattern

### Status
Accepted

### Context
Models optimized for state mutation (invariants, validations, transactional consistency) often diverge from models required for presentation and query retrieval. Mixing read and write logic into monolithic service classes leads to bloated controllers and leaked business logic.

### Decision
We implement a lightweight **Command Query Responsibility Segregation (CQRS)** pattern across all bounded contexts:
1. **Command Services**: Dedicated interfaces (`*CommandService`) accepting immutable Java `record` commands (e.g., `SignUpCommand`, `CreateLoadRequestCommand`) for state-changing operations and returning `Result<T, ApplicationError>`.
2. **Query Services**: Dedicated interfaces (`*QueryService`) accepting immutable Java `record` queries (e.g., `GetUserByIdQuery`, `GetLoadRequestsByShipperIdQuery`) for read-only operations and returning domain aggregates or collections.
3. **Immutability**: All commands and queries are immutable Java `record`s.

### Consequences
- **Positive**: Clear separation of side-effecting operations and read operations, easier optimization of query paths, highly testable service contracts.
- **Negative**: Increases the number of interfaces and record types per aggregate root.

---

## ADR-003: Anti-Corruption Layer (ACL) and Context Facades for Cross-Context Integration

### Status
Accepted

### Context
Bounded contexts need to interact (e.g., `profiles` needs to know the user created in `iam`, and `matching` needs carrier data from `profiles` and `fleet`). Allowing direct dependencies between internal aggregate repositories across contexts creates tight coupling and violates bounded context autonomy.

### Decision
We implement **Anti-Corruption Layers (ACL)** and **Context Facades** for cross-context collaboration:
1. **Exposed Facades**: Contexts expose an interface in `interfaces.acl` backed by an internal implementation in `application.acl` that delegates strictly to local command/query services.
2. **Outbound Adapters**: Consuming contexts interact with external facades through outbound adapter services in `application.internal.outboundservices.acl`.
3. **Integration Events**: Asynchronous cross-context notifications are published as integration events.

### Consequences
- **Positive**: Bounded contexts remain autonomous; changes to internal context structures do not break external consumers.
- **Negative**: Requires intermediary facade methods and event translation boilerplate.

---

## ADR-004: Decoupling Domain Aggregates from JPA Persistence Entities

### Status
Accepted

### Context
Using JPA annotations directly on Domain Aggregate Roots couples core business logic and invariants to ORM frameworks, database schema constraints, and no-arg constructor requirements.

### Decision
We strictly separate the **Domain Model** from the **Persistence Model**:
1. **Domain Aggregates**: Pure Java classes extending `AbstractDomainAggregateRoot<T>`, residing in `domain.model.aggregates` with zero JPA annotations.
2. **Persistence Entities**: Reside in `infrastructure.persistence.jpa.entities`, extending `AuditableAbstractPersistenceEntity` and decorated with JPA annotations (`@Entity`, `@Table`, `@Column`).
3. **Persistence Assemblers**: Static assemblers (`*PersistenceAssembler`) in `infrastructure.persistence.jpa.assemblers` translate bi-directionally between domain aggregates and persistence entities.

### Consequences
- **Positive**: Domain models remain pure, expressive, and testable with pure unit tests without Spring or database contexts.
- **Negative**: Requires bidirectional mapping logic and manual sync between persistence entities and domain aggregates.

---

## ADR-005: Functional Error Handling with Sealed Result Type

### Status
Accepted

### Context
Using runtime exceptions for business rule violations and expected domain flow control creates hidden control flow, performance overhead from stack traces, and uncommunicative method signatures.

### Decision
We introduce a functional, sealed `Result<T, E>` algebraic data type in `com.cargolinklabs.loadmatch.platform.shared.application.result`:
1. **Sealed Interface**: `Result<T, E>` with `Success` and `Failure` records, supporting exhaustive Java `switch` pattern matching and record deconstruction.
2. **Standardized ApplicationError**: `ApplicationError(code, message, details)` record captures business failure reasons without throwing exceptions.
3. **Assembly to HTTP**: `ResponseEntityAssembler` and `ProblemDetailFromApplicationErrorAssembler` transform `Result.Failure` into appropriate HTTP responses.

### Consequences
- **Positive**: Explicit error handling in method signatures, exhaustive pattern matching, high performance without unnecessary stack trace generation.
- **Negative**: Service callers must unpack `Result` instances via pattern matching rather than relying on global catch blocks.

---

## ADR-006: Stateless JWT Authentication and Spring Security Integration

### Status
Accepted

### Context
The platform requires secure authentication and role-based authorization for REST endpoints used by its two user roles, shippers (companies) and carriers, while remaining stateless so it can scale horizontally in the cloud. There is no administrator role: carrier and vehicle documents are validated automatically by the platform.

### Decision
We implement stateless JWT (JSON Web Token) authentication integrated with Spring Security:
1. **JWT Generation & Validation**: `TokenService` / `TokenServiceImpl` issues and validates HMAC-SHA signed tokens whose subject is the user email. The secret and the expiration days are read from `authorization.jwt.secret` and `authorization.jwt.expiration.days` (`JWT_SECRET` and `JWT_EXPIRATION_DAYS` environment variables).
2. **Password Hashing**: `HashingService` / `HashingServiceImpl` uses BCrypt password hashing.
3. **Sign In**: `POST /api/v1/tokens` validates the credentials and returns the user id, email, role and bearer token.
4. **Request Filter**: `BearerAuthorizationRequestFilter` reads the `Authorization: Bearer <token>` header, validates the token and loads the user through `UserDetailsServiceImpl`; disabled users are not authenticated.
5. **Security Configuration**: `WebSecurityConfiguration` sets stateless session management (`SessionCreationPolicy.STATELESS`), CORS, public endpoints (sign in, sign up, vehicle types and Swagger UI) and role-based access rules per endpoint with `ROLE_SHIPPER` and `ROLE_CARRIER`. Unauthenticated requests return 401 and requests from the wrong role return 403.
6. **Roles**: Defined by the `Roles` enumeration (`ROLE_SHIPPER`, `ROLE_CARRIER`) and assigned when the account is created.

### Consequences
- **Positive**: Stateless, scalable authentication; standards-compliant Bearer token authorization; endpoint protection centralized in a single security configuration.
- **Negative**: Tokens cannot be revoked before expiration without maintaining a token blacklist; the JWT secret must be configured in every deployment environment.

---

## ADR-007: Standardized Technology Packaging Taxonomy for Infrastructure

### Status
Accepted

### Context
Infrastructure components (persistence, security, concurrency, documentation, internationalization) placed inconsistently across packages make technology-specific configurations difficult to locate.

### Decision
We standardize infrastructure layer packaging following the explicit taxonomy:
`infrastructure.<technology-type>.<manufacturer-technology-name>.configuration`

Examples across contexts:
- `shared.infrastructure.persistence.jpa.configuration` (Jakarta Persistence / Hibernate)
- `shared.infrastructure.documentation.openapi.configuration` (SpringDoc OpenAPI)
- `shared.infrastructure.concurrency.loom.configuration` (Project Loom Virtual Threads)
- `shared.infrastructure.i18n.configuration` (Spring Localization)
- `iam.infrastructure.authorization.sfs.configuration` (Spring Framework Security)

### Consequences
- **Positive**: Predictable, consistent architecture navigation across all bounded contexts and shared modules.
- **Negative**: Deeper package hierarchies.

---

## ADR-008: Aggregate Invariant Encapsulation and Reconstitution Factory Pattern

### Status
Accepted

### Context
Aggregate roots that expose public `@Setter` methods leak encapsulation, allowing callers to mutate internal state directly and bypass critical domain invariants and business rules.

### Decision
1. Eliminate all public setters on Aggregate Roots and inner Entities.
2. Require all state mutations to pass through expressive domain business methods (e.g., `publish()`, `assignCarrier()`, `startTrip()`, `updateInformation()`).
3. Introduce dedicated static `reconstitute(...)` factory methods for persistence assemblers to rehydrate existing state from the database without triggering domain creation invariants or domain events.

### Consequences
- **Positive**: Aggregates strictly protect their transactional and consistency boundaries. Accidental invalid state transitions are eliminated at compile time.
- **Negative**: Persistence assemblers must explicitly pass all persistent fields into reconstitution methods.

---

## ADR-009: Standardized Domain Event Dispatching via DomainEventPublisher

### Status
Accepted

### Context
Domain Aggregate Roots accumulate domain events via `registerDomainEvent(...)` from `AbstractDomainAggregateRoot`. Because domain aggregates are not Spring Data JPA entities, Spring Data's `@DomainEvents` does not fire automatically upon repository `save()`.

### Decision
1. Introduce the `DomainEventPublisher` component in `com.cargolinklabs.loadmatch.platform.shared.infrastructure.events`.
2. Inject `DomainEventPublisher` into all domain repository adapters (`*RepositoryImpl`).
3. Standardize repository `save()` implementations to extract pending events via `aggregate.domainEvents()`, publish them through Spring's `ApplicationEventPublisher`, and clear the aggregate's event collection via `aggregate.clearDomainEvents()`.

### Consequences
- **Positive**: Uniform event dispatching lifecycle across all bounded contexts.
- **Negative**: Repository adapters must coordinate with `DomainEventPublisher` during persistence.

---

## ADR-010: Adoption of RFC 9457 Problem Details for REST Error Responses

### Status
Accepted

### Context
Modern cloud-native APIs and Spring Boot 4 provide native support for **RFC 9457 Problem Details for HTTP APIs** (superseding RFC 7807), improving interoperability with API gateways and client applications such as the LoadMatch web application.

### Decision
1. Use `ProblemDetailFromApplicationErrorAssembler` in `shared.interfaces.rest.transform` to build error responses.
2. Map application error codes to standardized type URIs under `/api/v1/errors/{error-slug}` (e.g., `/api/v1/errors/not-found`, `/api/v1/errors/validation-error`).
3. `GlobalExceptionHandler` returns `ResponseEntity<ProblemDetail>` with localized `detail` strings (English `en_US` and Latin American Spanish `es_419`, English by default) and structured `invalidParams` arrays for validation errors.
4. Align assembler naming with codebase conventions: `[Target]From[Source]Assembler`.

### Consequences
- **Positive**: Strict adherence to IETF standards, seamless integration with Spring's native `ProblemDetail`, rich localized diagnostic information for clients.
- **Negative**: API consumers must parse standard RFC 9457 fields (`type`, `title`, `status`, `detail`, `code`, `invalidParams`).

---

## ADR-011: Virtual Threads and Concurrency Optimization via Project Loom

### Status
Accepted

### Context
Synchronous I/O operations (blocking database queries and REST processing) on standard platform threads can lead to thread pool starvation under high concurrency. Java 27 and Spring Boot 4 offer production-ready Project Loom Virtual Threads.

### Decision
1. Enable `spring.threads.virtual.enabled=true` in `application.properties` for virtual thread request dispatching in embedded Tomcat.
2. Introduce `VirtualThreadsConfiguration` in `com.cargolinklabs.loadmatch.platform.shared.infrastructure.concurrency.loom.configuration`.
3. Configure `@EnableAsync` with a virtual-thread-backed `applicationTaskExecutor` bean for asynchronous operations.

### Consequences
- **Positive**: High concurrency throughput and lower memory footprint per request without adopting complex reactive paradigms (WebFlux).
- **Negative**: Database connection pool capacity (HikariCP) must be sized appropriately to avoid connection pool contention.

---

## ADR-012: PostgreSQL as Relational Database

### Status
Accepted

### Context
The platform stores relational data with strong consistency requirements (users, profiles, vehicles, load requests, and trips) and must run both locally and on a managed cloud service available to the team.

### Decision
1. Use **PostgreSQL 16** as the relational database, accessed through Spring Data JPA / Hibernate.
2. Use **UUID** primary keys assigned by the domain model through typed identity value objects (e.g., `UserId`, `ShipperId`, `LoadRequestId`), so the identifier exists before the aggregate is persisted and sequential volumes are not exposed in URLs. `AuditableAbstractPersistenceEntity` provides the `id` together with `created_at` and `updated_at` audit columns.
3. Give **each bounded context its own PostgreSQL schema** (`iam`, `profiles`, `fleet`, `freight`, `trip`), created automatically through `hibernate.hbm2ddl.create_namespaces`, as defined in the Database Design section of the project report.
4. Name tables in pluralized snake case through `SnakeCaseWithPluralizedTablePhysicalNamingStrategy` (e.g., `LoadRequest` → `load_requests`).
5. Use a **Render PostgreSQL** managed instance in production, with SSL required.

### Consequences
- **Positive**: Consistency between the domain model, the database design of the report, and the implementation; identifiers can be generated without a database round trip; physical isolation of bounded contexts.
- **Negative**: UUID keys use more storage than numeric keys, and saving an aggregate with an assigned identifier requires an extra lookup by Spring Data to decide between insert and update.

---

## ADR-013: Containerized Deployment on Render

### Status
Accepted

### Context
The Web Services must be publicly deployed so the LoadMatch web application can consume them, with a repeatable build that does not depend on each developer's machine.

### Decision
1. Package the application with a multi-stage **Dockerfile** (Maven build stage and Eclipse Temurin 27 JRE runtime stage).
2. Deploy the container as a **Render Web Service** built from the Dockerfile, using the `prod` profile and reading database settings from environment variables (`DATABASE_URL`, `DATABASE_PORT`, `DATABASE_NAME`, `DATABASE_USER`, `DATABASE_PASSWORD`).
3. Bind the application to the port injected by the platform through `server.port=${PORT:8080}`, and set `JWT_SECRET` in the Render environment.

### Consequences
- **Positive**: Reproducible builds, environment parity, and managed hosting without server administration.
- **Negative**: On the free plan the service sleeps after a period of inactivity, so the first request after idle time is slow, and the free PostgreSQL instance has a limited lifetime.

---

## ADR-014: Carrier Document Validation and Automatic Enablement

### Status
Accepted

### Context
A carrier must provide a driver's license, SOAT insurance, and a vehicle registration card before accepting a load. Documents owns the submitted evidence, Fleet owns vehicle registrations, and Profiles owns the carrier's enablement status. The release uses the carrier's declared document dates and Fleet records for validation. Verification against Peru's MTC registry remains outside the scope of this release.

### Decision
1. Accept PDF, JPEG, and PNG uploads as Base64 in `POST /api/v1/documents`. `FileStorageService` decodes the file, enforces a limit of 5 MiB (5,242,880 bytes), and checks that the file signature matches the declared media type. Store the metadata in `documents.carrier_documents` and the decoded bytes in a PostgreSQL `bytea` column in `documents.document_files`. The owner can download the evidence through `GET /api/v1/documents/{documentId}/file`.
2. Require an expiration date for the driver's license and SOAT. Reject a document if a supplied date is in the past. For SOAT and vehicle registration, use `FleetContextFacade.hasActivePlate` to confirm that the plate belongs to an active vehicle registered to the carrier. Record the reason when a document fails a business rule.
3. At upload time, evaluate the latest submission for each mandatory document type. Profiles handles `DocumentValidatedEvent` and enables the carrier when all three are approved and current. This replaces the manual `POST /api/v1/carriers/{carrierId}/enablement` endpoint.
4. When a carrier accepts a load through `POST /api/v1/trips`, Trip checks ownership and enablement with Profiles. A carrier whose profile is still disabled receives `403 Forbidden`.

### Consequences
- Document status can be listed without loading file contents. Keeping the evidence in PostgreSQL also increases database and backup size with each upload.
- Clients can rely on a single trip acceptance rule. A carrier who completes the required documents can accept a load without an additional enablement request.
