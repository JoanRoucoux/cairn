<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/github/banner-dark.png">
    <img alt="Cairn: Wealth tracking, line by line." src="docs/github/banner-light.png">
  </picture>
</p>

<div align="center">

[![CI](https://github.com/JoanRoucoux/cairn/actions/workflows/ci.yml/badge.svg)](https://github.com/JoanRoucoux/cairn/actions/workflows/ci.yml)
[![Deploy](https://github.com/JoanRoucoux/cairn/actions/workflows/deploy.yml/badge.svg)](https://github.com/JoanRoucoux/cairn/actions/workflows/deploy.yml)
[![Release](https://img.shields.io/github/v/release/JoanRoucoux/cairn)](https://github.com/JoanRoucoux/cairn/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

</div>

Cairn is a single-owner wealth tracker. Every envelope (PEA, PEA-PME, CTO, PER, PEE, life insurance, savings, crypto) is valued line by line, from Yahoo Finance, CoinGecko, SG Sirius, Amundi or a manual quote. A private instance runs at https://cairn.joanroucoux.fr behind passkey sign-in. This repository is the backend; the frontend and the design system live in their own repositories (see [The Cairn repositories](#the-cairn-repositories)).

## Screenshots

The data shown is fictional.

<p align="center">
  <img alt="The dashboard: net worth, day change, unrealized gain, the performance chart over a selectable range and the envelopes" src="docs/github/screenshots/dashboard-dark.png">
</p>

<table>
  <tr>
    <td width="50%"><img alt="Allocation of the portfolio by asset class and by account" src="docs/github/screenshots/allocation-dark.png"></td>
    <td width="50%"><img alt="The holdings list with the detail panel of one holding open" src="docs/github/screenshots/holding-dark.png"></td>
  </tr>
</table>

<p align="center">
  <img alt="Mobile dashboard" src="docs/github/screenshots/mobile-dashboard-dark.png" width="30%">
  <img alt="Mobile holdings list" src="docs/github/screenshots/mobile-holdings-dark.png" width="30%">
  <img alt="Mobile holding detail" src="docs/github/screenshots/mobile-holding-dark.png" width="30%">
</p>

## Features

- **Dashboard**: net worth, day change, unrealized gain, and performance over 1D, 7D, 1M, 1Y, 5Y and max. 5Y and max are rebuilt at constant composition: today's holdings repriced over past quotes.
- **Allocation** by asset class and by account.
- **Holdings**: add a line (an existing title, a new one searched per price source, or priced by hand), buy and sell, cash balance per account, manual quotes. A title lives only while a line holds it.
- **Instrument search**: `GET /instruments/search` queries one price source at a time (Yahoo Finance, CoinGecko, Amundi). There is no title management endpoint.
- **CSV import and export**: the import is all or nothing and reports errors as codes, never sentences. See [docs/portfolio-import.md](docs/portfolio-import.md).
- **Quote refresh**: an intraday refresh every 15 minutes (EQUITY and ETF on weekdays during market hours, CRYPTO around the clock, at minutes 7, 22, 37 and 52) by the worker, and end-of-day batch jobs for equities, ETFs and funds.
- **Daily snapshots** of the measured portfolio value, at 23:30 Paris time.
- **Telegram summary** on weekdays at 19:45 Paris time: net worth, day change and each envelope's change. Recaps of the same layout follow over calendar periods: the week (Saturday 09:00), the month (the 1st, 09:00) and the year (January 1st, 09:05). They apply current quantities to the prices at the start of the period: a line bought during the period counts from the period start, and a line sold during it drops out, so its realized gain is not shown. Recaps follow the owner's language, and the chat is connected from the profile page.
- **Telegram alerts**: a message when the day move crosses a 2 percent tier, on a new all-time high (once a day) and when the portfolio falls by 5 percent tiers from its high; edits made in the app shift the stored high in proportion, so the drawdown ratio is kept, instead of firing them (limits in [docs/operations.md](docs/operations.md)). Detection and delivery are two Kafka consumers, with retries and a dead letter topic on the delivery side.
- **Passkeys** (WebAuthn) with a password fallback, sessions stored in PostgreSQL.
- **Stale-quote detection**: a holding is flagged when its latest quote is older than its asset class allows.

## Architecture

```mermaid
flowchart LR
    browser([Browser]) --> caddy[Caddy<br/>shared proxy]
    caddy -->|"/ (the rest)"| web[web<br/>nginx, cairn-web]
    caddy -->|"/api/* stripped, /webauthn/*,<br/>/login/webauthn, /logout*"| api[api<br/>cairn-api]

    api --> pg[(PostgreSQL 17)]
    batch["batch<br/>cairn-batch, cron"] --> pg
    worker["worker<br/>cairn-kafka"] --> pg

    batch -- publishes --> kafka{{"Kafka<br/>cairn.portfolio"}}
    worker -- publishes --> kafka
    api -- "manual quote, manual edits" --> kafka
    kafka -- "RefreshCompletedEvent" --> worker
    worker -- "ValuationRecordedEvent" --> kafka
    worker -- "alerts" --> alerts{{"Kafka<br/>cairn.alerts"}}
    alerts -- "alert events" --> worker

    api -- "instrument search" --> providers
    batch -- "end-of-day refresh" --> providers
    worker -- "intraday refresh" --> providers
    providers["Price providers<br/>Yahoo Finance, CoinGecko, SG Sirius, Amundi"]
    worker -- "summaries, alerts" --> telegram[Telegram]
```

The API calls the providers only to search a source for an instrument when a line is added. The batch jobs and the worker refresh quotes, and which provider answers depends on the instrument's price source. The batch jobs and the worker publish after a refresh, and a `PortfolioAdjustedEvent` when an instrument gets its first quote. The API publishes in two cases, both on `cairn.portfolio`: a `RefreshCompletedEvent` with the `MANUAL` trigger when a quote is entered by hand, and a `PortfolioAdjustedEvent` after every manual edit (a line, a cash balance, an account deletion or an import) that changes the net worth. The worker consumes `RefreshCompletedEvent` from `cairn.portfolio` to record a valuation point, so a manual quote gets one too. After recording it, the worker publishes a `ValuationRecordedEvent`, evaluates the alert rules on it and publishes any alert on `cairn.alerts`, from which it sends the Telegram message.

### Modules

There is no parent pom: the root `pom.xml` only aggregates, and each module is a standalone Maven project that carries its own dependencies and quality plugins.

| Module | Role | Depends on |
| ------ | ---- | ---------- |
| `cairn-domain` | Model, exceptions, inbound and outbound ports, services. Plain Java. | nothing (JDK only) |
| `cairn-adapter` | Outbound adapters: price providers, Telegram, Kafka publishing, JPA persistence. | `cairn-domain` (compile) |
| `cairn-api` | REST application, generated from the OpenAPI contract, WebAuthn security. | `cairn-domain` (compile), `cairn-adapter` (runtime), `cairn-schema` (test) |
| `cairn-batch` | Spring Batch application: quote refresh, snapshot and backfill jobs. | `cairn-domain` (compile), `cairn-adapter` (runtime), `cairn-schema` (test) |
| `cairn-kafka` | Worker: topic declaration, intraday refresh scheduler, valuation and alert consumers, Telegram summaries and alerts. | `cairn-domain` (compile), `cairn-adapter` (runtime), `cairn-schema` (test) |
| `cairn-schema` | Liquibase changelogs only, no Java. | nothing |

Dependency rules:

- `cairn-domain` has zero compile-scope dependencies, a Maven guarantee and not just a convention.
- The application modules depend on `cairn-adapter` at runtime scope only: adapters are wired into the context but invisible at compile time.
- `cairn-schema` is applied out-of-band by ops or the pipeline, never by a running application, and the application modules depend on it at test scope only, to migrate their throwaway Testcontainers databases.
- ArchUnit tests enforce the hexagon on every build.

## The Cairn repositories

| Repository | Content |
| ---------- | ------- |
| [cairn](https://github.com/JoanRoucoux/cairn) (this one) | Backend: API, batch jobs, Kafka worker, schema |
| [cairn-web](https://github.com/JoanRoucoux/cairn-web) | Angular 22 frontend |
| [cairn-ui](https://github.com/JoanRoucoux/cairn-ui) | Design system, published on npm as `@joanroucoux/cairn-ui`, with a [Storybook](https://joanroucoux.github.io/cairn-ui/) |

The host, the shared proxy and the monitoring are managed in [infra](https://github.com/JoanRoucoux/infra), shared by every application on the server.

## Tech stack

| Tool | Version | Role |
| ---- | ------- | ---- |
| Java | 25 | Language and runtime |
| Spring Boot | 4.1 | Application framework |
| Spring Security WebAuthn, Spring Session JDBC | managed by Spring Boot | Passkey sign-in, sessions stored in PostgreSQL |
| Spring Batch | managed by Spring Boot | Scheduled quote and snapshot jobs |
| Spring for Apache Kafka | managed by Spring Boot | Event publishing and consumption |
| Apache Kafka | 4.3 | Event broker, KRaft (no ZooKeeper) |
| Apache Avro, Apicurio Registry | 1.12, 3.3 | Typed event schemas, registered at worker startup |
| PostgreSQL | 17 | Persistence |
| Liquibase | managed by Spring Boot | Versioned schema, applied out-of-band |
| openapi-generator | 7 | Contract-first interfaces and DTOs |
| springdoc | 3 | Swagger UI, `local` profile only |
| Testcontainers | 1 | PostgreSQL, Kafka and Apicurio in integration tests |
| WireMock | 3 | Tests of the price provider clients |
| ArchUnit | 1 | Architecture enforcement |
| Cucumber | 7 | Business scenarios over real HTTP |
| JaCoCo | 0.8 | Coverage gate |
| Spotless with palantir-java-format | 3 with 2 | Formatting |
| Docker, GHCR | | Images `cairn-api`, `cairn-schema`, `cairn-batch`, `cairn-kafka` |

## Quality and delivery

- **Contract-first**: `cairn-api/openapi/openapi.yaml` is edited first, and the build generates the interfaces and DTOs from it.
- **Test layers**: unit tests (`*Test`), integration tests with Testcontainers (`*IT`), Cucumber scenarios over real HTTP, ArchUnit rules, and a JaCoCo gate of 70 % of lines per module.
- **Nightly contract check**: a scheduled workflow runs the `external` tests against the real price providers and opens an issue when they fail.
- **Continuous deployment**: every push to `main` runs CI, builds the images tagged `sha-xxxxxxx`, applies the Liquibase migration before anything starts, brings the stack up and checks the health endpoint.
- **Releases**: a successful deploy publishes a CalVer release `vYYYY.MM.DD.n`, with notes generated by git-cliff.
- **Dependabot** keeps Maven, GitHub Actions, Docker and Docker Compose dependencies up to date.
- **Monitoring**: each scheduled job pings an Uptime Kuma push monitor. See [docs/operations.md](docs/operations.md).

## Development

Prerequisites: JDK 25 and Docker.

```bash
./mvnw verify
./mvnw spring-boot:run -pl cairn-api -Dspring-boot.run.profiles=local
```

The second command starts PostgreSQL and applies the schema through Docker Compose, then serves the API on `http://localhost:8080` with authentication off. See [docs/development.md](docs/development.md) for the rest.

## Documentation

- [docs/development.md](docs/development.md): local run, Docker Compose, Kafka, contract-first workflow, testing, conventions
- [docs/operations.md](docs/operations.md): production layout, deployment by hand, push monitors, backfilling quotes, Telegram summary
- [docs/portfolio-import.md](docs/portfolio-import.md): CSV import and export
- [AGENTS.md](AGENTS.md): architecture, conventions and gotchas, for contributors and coding agents

## License

[MIT](LICENSE)

<sub>Generated from [java-starter](https://github.com/JoanRoucoux/java-starter).</sub>
