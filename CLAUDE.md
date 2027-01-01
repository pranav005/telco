# telco

Two Spring Boot microservices for a telecom shop. Read `Architecture.md` for the target system;
only catalog-service and order-service exist today.

| Service | Port | Database | Owns |
|---|---|---|---|
| `catalog-service` | 8080 | Postgres `catalog` (compose: `catalog-db`) | packages, bundles, products, prices |
| `order-service` | 8081 | Postgres `orders` (compose: `order-db`, host port 5433) | orders; publishes order events to Kafka through a transactional outbox |

Each service is its own Maven project. There is no parent POM.

## Current work

The catalog-service redesign on the `catalog-redesign` branch. `docs/catalog-redesign.md` is the
source of truth for it: tables, rules S1-S10, APIs and implementation steps. Follow it exactly.
If it's ambiguous, contradicts itself, or the code disagrees with it, stop and ask instead of
guessing. Don't change the design document unless asked.

## Build and test

- Run from inside a service directory: `./mvnw -B verify` (compile, all tests, package).
  CI (`.github/workflows/ci.yml`) runs exactly this for both services.
- Tests need only Docker. Integration tests start their own Postgres and Kafka with
  Testcontainers (`@Container` + `@ServiceConnection`). Never write a test that depends on the
  compose databases or a fixed port.
- `docker compose up -d --build` from the repo root runs the full stack for manual checks.

## Stack and versions

- Java 21, Spring Boot 4.2, Maven wrapper per service, Flyway, JPA/Hibernate with
  `ddl-auto=validate` (the schema comes only from migrations), Postgres 17, Kafka 4.
- Jackson 3: use `tools.jackson.*` (for example `tools.jackson.databind.json.JsonMapper`), not
  `com.fasterxml.jackson.databind`. The annotation package `com.fasterxml.jackson.annotation` is
  unchanged.
- Spring Boot 4 test packages: `org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest`,
  `org.springframework.test.context.bean.override.mockito.MockitoBean` / `MockitoSpyBean`.

## Conventions

- **Migrations are append-only.** Never edit a migration that is on `main`; add the next
  `V<n>__<description>.sql`. An unmerged migration on a feature branch may still be edited.
- Enumerations are `varchar` with a `CHECK` constraint and a Java enum (`@Enumerated(STRING)`).
- Money is `numeric(12,2)` / `BigDecimal`, never floating point. Currencies are ISO codes.
- Timestamps are `timestamptz` / `Instant`.
- Catalog identifiers: every catalog table's primary key is a database-generated numeric `id`
  (identity, 1000000-99999999, so 7 or 8 digits, also enforced by a `CHECK` on every table).
  Numeric ids are internal: never put them in API requests or responses, orders or events.
  Business IDs (`PKG_...`, `BND_...`, `PO_...`, release IDs such as `1.3`)
  are columns, not keys, but every reference between tables uses them (`package_id`,
  `bundle_id`, `product_id`, `release_id`), never the numeric ids. Business IDs are permanent
  once their release is rolled out.
- Error responses: `404` unknown, `409` conflict with current state, `422` well-formed request
  that breaks a business rule (with every violation listed), `400` malformed request, `503` a
  dependency is down.
- In order-service, `createOrder` deliberately isn't `@Transactional`: remote calls (catalog) run
  first, and only saving the order and writing its outbox event share a transaction
  (`TransactionOperations`). Keep remote calls out of database transactions.

## Tests

- Reproduce a bug with a failing test before fixing it.
- Test behaviour through public interfaces, against an independent expectation: a spec, a worked
  example, or a database constraint. Never test that source code contains certain text.
- Database constraints get integration tests that insert bad rows and expect the database to
  reject them.
- Name tests after the behaviour, with the rule ID when one exists
  (`rolloutFailsWhenS6PaymentProductHasNoPrice`).

## Workflow

- Work in your own treehouse worktree (`/treehouse`), not in the main checkout.
- Ship through `/no-mistakes`; don't push directly to `main`.
- Catalog redesign steps branch from `catalog-redesign` (`treehouse get ... --base catalog-redesign
  -b <step-branch>`) and ship with base branch `catalog-redesign`
  (`no-mistakes axi run --base-branch catalog-redesign`), so their PRs target `catalog-redesign`,
  not `main`. Only the final PR, from `catalog-redesign` itself, targets `main`.
