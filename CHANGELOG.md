# Changelog

Notable changes to LoadMatch Platform are documented here.

This changelog follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/)
and the project uses [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [1.4.0] - 2026-11-30

### Added

- Carriers can upload documents. The platform validates them and automatically
  enables carriers who meet the document requirements.
- Carriers can report incidents during a trip and attach photo evidence.
  Shippers can review the incident history.
- Users can view in-app notifications, check their unread count, and mark
  notifications as read.
- The API supports payments and ratings for completed trips.
- Demo accounts for shippers and carriers can be seeded by setting
  `LOADMATCH_SEED_ENABLED=true`.

## Earlier releases

The following features were already present by version 1.3.0.

- Spring Boot 4.1.2 project on Java 27 with Maven.
- PostgreSQL configuration with development and production profiles.
- Shared kernel with a `Result` type, `ApplicationError`, a domain aggregate
  root base class, a domain event publisher, and an auditable persistence entity.
- Snake case and pluralized table physical naming strategy.
- English and Spanish message bundles with locale resolution.
- RFC 9457 `ProblemDetail` error handling.
- Project Loom virtual threads configuration.
- Architecture Decision Records in [`docs/adrs.md`](docs/adrs.md).
- Contributor guidance in [`CONTRIBUTING.md`](CONTRIBUTING.md).
- Changelog documentation in [`CHANGELOG.md`](CHANGELOG.md).

## Release process

For each release, move the completed unreleased entries under a version heading
with its release date. Group changes under `Added`, `Changed`, `Deprecated`,
`Removed`, `Fixed`, and `Security` as applicable. Keep entries concise and
focused on their impact to users or operators.
