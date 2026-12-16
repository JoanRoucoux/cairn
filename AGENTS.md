# AGENTS.md

Guidance for AI coding agents working in this repository. See the [README](README.md) for the project overview, and [docs/development.md](docs/development.md), [docs/operations.md](docs/operations.md) and [docs/portfolio-import.md](docs/portfolio-import.md) for the how-to guides.

## Project

Cairn is a Spring Boot 4.1 / Java 25 backend in hexagonal architecture, with these modules: **api, domain, adapter, schema, batch, kafka, events**. Base package: `com.roucoux.cairn`.

**There is no parent pom.** The root `pom.xml` is an aggregator (`<modules>` only) and no module declares it as a `<parent>`; each module is parented by `spring-boot-starter-parent` with an empty `<relativePath/>` and carries its own dependencies, versions and quality plugins. The duplication of the quality block (Spotless, JaCoCo, Failsafe) across modules is **deliberate**. Keep the copies in sync; do not factor them out into the root.

## Commands

| Command                                        | Purpose                                                   |
| ---------------------------------------------- | --------------------------------------------------------- |
| `./mvnw verify`                                | Build, unit + integration tests, ArchUnit, coverage check |
| `./mvnw verify -DskipITs`                      | Everything except the Testcontainers tests (no Docker)    |
| `./mvnw spotless:check` / `spotless:apply`     | Formatting check / fix (palantir-java-format)             |
| `./mvnw spring-boot:run -pl cairn-api -Dspring-boot.run.profiles=local` | Run the API locally over `compose.local.yaml` (PostgreSQL + migration), Swagger UI on `/swagger-ui.html` |

Before considering a change done, run the same pipeline as CI: `spotless:check` then `verify` (needs Docker for the `*IT` tests).

## Architecture

- `cairn-domain` — **zero compile-scope dependencies**: pure Java, no Spring, no JPA — a Maven guarantee, not just a convention. `model/`, `exception/` (`business/` holds the abstract `BusinessException` base — extending `RuntimeException` — alongside its concrete subclasses; `technical/` holds `TechnicalException` the same way), `port/in/`, `port/out/`, `service/`. Domain services are plain classes, instantiated by the composition roots in the application modules. A port and its failure contract live together — the quote ports (`FetchQuotePort` and friends) and `MarketDataUnavailableException` are both here; the adapters raise the latter.
- `cairn-adapter` — outbound adapters, each split by role (`properties/`, `config/`, `adapter/` for a client; `entity/`, `repository/`, `adapter/` for persistence — even where it means an `adapter.adapter` package name), depending on `cairn-domain` at **compile scope**. `ArchitectureTest` checks the same boundaries again once the application is assembled.
- `cairn-api` — Spring Boot main, `application/` (`controller/` = controllers implementing the **generated** interfaces, `mapper/` = domain↔DTO mapping — **one class per resource, never a shared mapper**, `exception/` = the `@RestControllerAdvice`), `infrastructure/config/` (**one `XxxDomainConfig` per slice**), `infrastructure/auth/` (security: `WebAuthnConfig` and the passkey and CSRF classes) and `infrastructure/transaction/` (the transaction wrappers, see Portfolio import, which also capture the `PortfolioAdjusted` delta of a manual edit: `HoldingTransaction`, `CashBalanceTransaction`, `AccountDeletionTransaction` and `PortfolioImportTransaction`; a first quote of an instrument is an adjustment too, through `QuoteSavingService`, which the worker refresh, the batch jobs and the manual quote use instead of `SaveQuotePort`; `HoldingService` keeps `SaveQuotePort` for the MANUAL instrument creation quote, already inside the measured edit, and wrapping it would publish the line twice). Depends on `cairn-adapter` at **runtime scope only** — adapters are wired into the context but invisible at compile time. The advice maps `BusinessException` → 422 and `TechnicalException` → 502; 401/403 are left to Spring Security. The OpenAPI contract lives in this module, not at the repository root. In the `local` profile only, springdoc serves Swagger UI at `/swagger-ui.html` over that committed contract, copied to `static/openapi.yaml` at build time; springdoc's own code scan points at an empty package (`springdoc.packages-to-scan`) because the generated interfaces carry no annotations, and disabling `api-docs` instead would switch the UI off too.
- `cairn-events`: the event contract, a plain Maven module (no Spring) parented like the others: the `.avsc` schemas in `src/main/avro` (`RefreshCompletedEvent`, `ValuationRecordedEvent`, `PortfolioAdjustedEvent`, the three alert events `DayMoveAlertEvent`, `AllTimeHighAlertEvent` and `DrawdownAlertEvent`, `EventMetadata` and the enums), compiled by `avro-maven-plugin` into `com.roucoux.cairn.events` (build output, never edited, excluded from Spotless and JaCoCo), plus `Topics` and `TrustedEventClasses`. `cairn-adapter` and `cairn-kafka` depend on it at **compile scope** through `cairn-events.version`; `cairn-domain` does not know it. The schemas evolve BACKWARD only: change the `.avsc` and keep `SchemaCompatibilityTest` green, which checks it against the released copies in `src/test/resources/avro/released/`; once a change has shipped, update the released copy to match. Never rename or remove a field, add one with a default.
- `cairn-schema` — Liquibase changelogs only, no Java code. Owns the schema and is applied out-of-band, by ops or a pipeline (`./mvnw liquibase:update -pl cairn-schema`) — **no running application ever migrates the database**. The application modules depend on it at **test scope only** (never widen, never add it to `cairn-adapter`), purely so their integration tests can migrate their own throwaway Testcontainers database against the real changelog before `ddl-auto: validate` checks it. The fictional demo portfolio (`012-seed-demo`, context `demo`) is excluded everywhere by default; `-Dliquibase.contexts=demo` applies it.
- `cairn-batch` — second Spring Boot application over the same `cairn-domain`/`cairn-adapter`: `BatchApplication` (in the base package, so the component scan reaches the adapters), `batch/job/` (`refreshQuotesJob` and `backfillQuotesJob`, chunk-oriented, and `snapshotJob`, a tasklet, with their listeners: `JobOutcomeListener`, `QuoteAnnouncementListener`, `QuoteFailureSkipListener`) and `batch/config/` (its composition root, where the refresh job's `quoteWriter` lives because `BatchArchitectureTest` forbids job code depending on domain services). Depends on `cairn-adapter` at **runtime scope**, exactly like `cairn-api`. Its job repository is in memory (Spring Boot 4.1's `spring-boot-starter-batch` has no JDBC one): the `batch_*` metadata tables created by changeset 002 are dropped by 022, and a run leaves no job metadata in the database.
- `cairn-kafka`: third entry point over the same hexagon: `KafkaWorkerApplication` (base package, same reason as `cairn-batch`), `kafka/config/` (`TopicsConfig` declares `cairn.portfolio`, `cairn.alerts` and `cairn.alerts.DLT` as `NewTopic` beans, `WorkerDomainConfig` is its composition root). It has no web server (`spring.main.web-application-type: none`) and stays up (`keep-alive: true`) to host the `KafkaAdmin` that creates the topics on startup, the intraday refresh scheduler (EQUITY+ETF every 15 min Mon-Fri 9:00-17:45, CRYPTO every 15 min at minutes 7, 22, 37 and 52, Europe/Paris) and three consumers in `kafka/consumer/`, each a class-level `@KafkaListener`: `ValuationConsumer` on `cairn.portfolio` (group `cairn-valuation`), whose `RefreshCompletedEvent` handler records a valuation point; `AlertConsumer` on `cairn.portfolio` (group `cairn-alerts`), whose `ValuationRecordedEvent` handler maps the record to the domain event (`AlertEventMapper`) and calls `EvaluateAlertsUseCase`, and whose `PortfolioAdjustedEvent` handler calls `AdjustPeakUseCase` to scale the stored peak by the edit (total before and delta); and `AlertNotificationConsumer` on `cairn.alerts` (group `cairn-alert-notifier`), one handler per alert record calling `NotifyAlertUseCase`. The first two ignore any other record through a default handler. An `ErrorHandlingDeserializer` turns a poison record into an error instead of a loop, on every topic; the global handler logs and skips it, while on `cairn.alerts` the notifier uses its own container factory `alertDeliveryContainerFactory` (`AlertDeliveryErrorHandlingConfig`), whose `DefaultErrorHandler` retries a failed delivery 4 times (2 s, then times 3, `app.alerts.delivery.*`) and then publishes the record to `cairn.alerts.DLT` (partition 0) through a `DeadLetterPublishingRecoverer`, Avro value as is, raw bytes for a deserialization failure, which is not retried (dead-lettered, not logged and skipped). The global `errorHandler` bean serves the other listeners, so the delivery handler is never exposed as a bean (a second `CommonErrorHandler` bean would make Boot drop the global one). Nothing consumes the DLT. Delivery is at-least-once: a redelivered alert can be sent twice. `SchemaRegistrar` (`kafka/config/`, with `SchemaRegistrationConfig`) registers the event schemas (six) in Apicurio on startup (group `com.roucoux.cairn.events`, artifact = record name, `FIND_OR_CREATE_VERSION`, content from `getClassSchema().toString()`) and **fails fast** when the registry refuses one, so the worker never runs with an unregistered contract. In the worker, the CoinGecko adapter is wired as a plain prototype rather than a scoped proxy: a scoped proxy over a prototype target makes a new adapter per method call, which would lose the one grouped call per refresh. Depends on `cairn-adapter` at **runtime scope**, exactly like `cairn-api`/`cairn-batch`. The `adapter/messaging/` package (`cairn-adapter`) is where the actual publishing lives: `adapter/` (`KafkaEventPublisher` over a `KafkaTemplate<String, SpecificRecord>`, which sends any event published inside an actual transaction only after it has committed (after-commit synchronization, nothing from a rolled-back edit) and sends immediately otherwise, `EventRecordMapper`, whose parity test guards the domain enums against the Avro ones) and `config/` (`KafkaMessagingConfig`, which calls `TrustedEventClasses.register()`). The producers (`api`, `batch`, `worker`) never register a schema: they look it up by their own content (auto-register and find-latest off) and cache the resolved id, so a registry outage after a first publish changes nothing, while a publish before the worker has registered is dropped and logged like an event published before topic creation.
- `com.roucoux.cairn.generated.*` is build output of openapi-generator: never edit it, edit the spec and rebuild. Contract-first: the spec changes before the code.
- The hexagonal rules are law, enforced by the ArchUnit tests in the application modules. The real features (accounts, holdings, instruments, quotes, portfolio, history) are full hexagonal slices: model new features on them.

## Conventions

- Commits follow [Conventional Commits](https://www.conventionalcommits.org). What is enforced is the **pull request title**, which the squash merge turns into the commit on main (`pr.yml`).
- **Comments are the exception, not the norm**, in code and in configuration alike. Write one only for a trap that no test and no error message would catch. If a failing test would catch the edit the comment warns about, or if the sentence belongs in this file, it does not belong in the file it annotates.
- Quantities, quote prices and average costs are `numeric(28,12)` columns (prices and average costs since changeset 023), so a Bitcoin holding's quantity or a sub-cent token's price is not rounded.
- Inputs are bounded. Any number the API reads (JSON through `BoundedDecimalDeserializer`, the CSV through the same `DecimalBounds`) must fit `numeric(28,12)` and carry a sane raw scale: at most 12 significant decimals, 16 integer digits, and a scale between -16 and 32 as written, so `1e999999999` and `0E-999999999` are a 400 (a `NOT_A_NUMBER` line in a CSV) before any arithmetic. Account names and institutions are capped at 80 characters in the JSON contract only (the CSV reader does not check them), and Caddy's 1 MB body limit bounds a file.
- `GET /history` refuses a `from` before 1900-01-01 (the web app sends exactly that for its `max` range), reads a `to` in the future as today, answers an empty series when `from` is after today, and answers 400 for an unknown `mode`. `HoldingCsvWriter` prefixes a text cell starting with `=`, `+`, `-`, `@`, tab or CR with `'` so a spreadsheet never runs it as a formula. A 502 detail names the source only, never the upstream message, which stays in the log.
- A day change runs from 00:00 Europe/Paris: a line compares its latest quote with the previous one when that quote is dated today, or first arrived today while the previous one was already known (`quotes.first_fetched_at`, never overwritten by the upsert, unlike `fetched_at`), so a fund's NAV move counts on the day the FUND batch brings it and a history backfilled today moves nothing; otherwise its day change is zero (`HoldingValuationService`). The 1D figures and the start of today's intraday curve (total minus day change) agree, weekends included; the constant-mix daily history still places a NAV on its NAV date. `GET /history/intraday` without `date` returns today.
- Every error body is a problem detail (`application/problem+json`): `spring.mvc.problemdetails.enabled` covers the framework errors (wrong type, unreadable body, missing parameter) and `ApiExceptionHandler` covers the rest, never `sendError`.
- Formatting is Spotless/palantir; records for immutable data; constructor injection without Lombok. A [lefthook](https://lefthook.dev) pre-commit hook runs `spotless:apply` and re-stages the result automatically (`lefthook install` once after cloning).
- Sibling modules are depended on through an explicit version property (`cairn-domain.version` and friends), never `${project.version}`: no module inherits the aggregator, so `${project.version}` would be the module's own version, not the sibling's.
- Schema changes only through `cairn-schema`'s Liquibase changesets (`ddl-auto: validate` will fail otherwise). Changeset ids are sequential and descriptive (`003-add-index`). New changesets are Liquibase formatted SQL (`changesets/0NN-name.sql`, starting with `--liquibase formatted sql` and `--changeset cairn:0NN-name`), picked up by the same `includeAll`. Every changeset is a formatted SQL file, author `cairn` (one exception, see Gotchas), ids sequential; only `changelog-master.xml` stays XML.
- Dependabot runs monthly with a 7-day cooldown. Minor and patch updates merge themselves through `.github/workflows/dependabot-auto-merge.yml` once the required checks pass, and majors are reviewed by hand. The README names major versions only, since the exact ones live in the manifests Dependabot bumps.

## Testing

- Naming drives the phase: `*Test` = surefire (unit, no Docker), `*IT` = failsafe (integration, Testcontainers).
- Controllers: `@WebMvcTest` + `@Import(WebAuthnConfig.class)` (plus the controller's mapper) + `@MockitoBean` ports + `spring-security-test`'s `user()` post-processor (session-based, see Security).
- Persistence: `@DataJpaTest` + `@ServiceConnection` PostgreSQL container, schema generated from the JPA mapping (`spring.jpa.hibernate.ddl-auto=create-drop`, set locally on the test). `cairn-adapter` has a test-only `TestApplication` (`@SpringBootConfiguration`) because it contains no Spring Boot app.
- Full boot: the `*IT` tests of the application modules migrate their Testcontainers database with the real `cairn-schema` changelog before `ddl-auto: validate` runs.
- Business scenarios: `CucumberIT` (`cairn-api`, `cucumber/` package) runs every `.feature` file under `src/test/resources/features/` over real HTTP through the full Spring context (`CucumberSpringConfiguration`), security opened up via `app.security.permit-all`. It is a `*IT` like any other. Add a feature by adding a `.feature` file plus a step-definition class in `cucumber/`; each step class resets its own state in its own `@Before`. Cucumber glue classes must be `public`, unlike the rest of this test suite.
- Bean-wiring code (`@Bean` methods) is unit-tested by calling those methods directly, so the coverage gate does not depend on Docker being available.
- External clients: WireMockServer without any Spring context.
- `@Tag("external")` tests run against the real upstream providers (Yahoo Finance, CoinGecko, Societe Generale Sirius, Amundi) through the `external` Maven profile (`cairn-adapter`) and the nightly `nightly-external.yml` job. They are the only tests that catch a provider changing its response format; everything else runs against WireMock. A failing contract test is rerun twice before it counts (providers have one-off blips); the nightly then opens or updates one `nightly-external` issue listing the failing tests, and closes it on the next green run.
- ArchUnit rules are plain JUnit `@Test` methods over a static `ClassFileImporter` on purpose — do not migrate them to `@AnalyzeClasses`/`@ArchTest`. A rule whose subject matches nothing fails, so keep rules next to the code they constrain.
- Tests that would otherwise need a live broker replace `PublishEventPort` with a stub/mock (`QuoteAnnouncementService` and its callers depend only on the port), exactly like `FetchQuotePort` and the other outbound ports: `RefreshQuotesJobIT` mocks `AnnounceQuotesUseCase`, `CucumberSpringConfiguration` mocks `PublishEventPort` because the manual quote publishes, `ManualEditAdjustmentTransactionIT` and `PortfolioImportTransactionIT` mock the `KafkaTemplate` because the API publishes a `PortfolioAdjusted` after each manual edit, and the other API and batch full-context ITs build the real publisher but never publish. Only `cairn-adapter`'s `KafkaEventPublisherIT` and `cairn-kafka`'s `KafkaWorkerApplicationIT`, `ValuationRoundTripIT`, `AlertRoundTripIT` (a refresh in, a `DrawdownAlert` at a mocked `SendNotificationPort`, the `alert_state` tier advanced) and `AlertDeadLetterIT` (five attempts then `cairn.alerts.DLT`, a poison record after one, back-off shortened through `app.alerts.delivery.*`) exercise the real Kafka wiring, through a Testcontainers broker and an Apicurio registry container (`apicurio/apicurio-registry`, same tag as production). Dependabot bumps the compose files only: when it moves Kafka or Apicurio, move the tags in these five tests with it.
- Coverage gate: 70% lines per module (JaCoCo, merged unit+IT data).

## Logging

- Every call to an inbound port is logged once by `UseCaseLoggingPostProcessor` (`cairn-adapter`, `adapter/logging/`), which wraps each `..domain.service..` bean in a class-based proxy. Logger `cairn.usecase`, INFO on success, WARN without stack on failure, with the fields `useCase`, `method`, `outcome`, `durationMs` and `exception`. The failure line carries the exception class only, never its message: a domain message can hold a quantity. Do not add a log line that only repeats it.
- The domain logs through `java.lang.System.Logger`, which keeps it free of dependencies; `slf4j-jdk-platform-logging` routes it to Logback in the three applications. Build the message before the call: the `log(Level, String, Object...)` overload goes through `MessageFormat` and breaks on braces and quotes. The `cairn-domain` test run silences JUL through `src/test/resources/logging.properties`, wired by surefire.
- A stack trace is logged once, at the exit point: `ApiExceptionHandler` for a 502, the batch skip listener, the synchronous failure path of `KafkaEventPublisher`, the Kafka consumer, the schedulers. A business refusal never carries a stack. An asynchronous Kafka send failure is logged by Spring Kafka's `LoggingProducerListener`, not by the publisher. `JobOutcomeListener` logs a failed batch job once at ERROR without stack, because Spring Batch already logs the step failure with it.
- Never log use case arguments, return values, amounts or quantities.
- Prod writes ECS JSON (`LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs` in `compose.prod.yaml`); local stays plain text. Micrometer Tracing over OpenTelemetry (`spring-boot-starter-opentelemetry`, sampling 1.0) puts `traceId` and `spanId` on every line and carries the trace through the Kafka headers. Export is off through `management.tracing.export.otlp.enabled: false` and `management.otlp.metrics.export.enabled: false`, never through `management.tracing.export.enabled: false`, which in Spring Boot 4 also removes the propagator (no `traceparent` header, a new trace in the consumer) and hides the text-format correlation prefix; `logging.expect-correlation-id: true` keeps that prefix. `TraceIdResponseFilter` (`infrastructure/tracing/`, registered by `TracingConfig` rather than as a `@Component`, since a `@WebMvcTest` slice picks up every filter component and has no `Tracer`) answers every API request, a 401 included, with its trace id in `X-Trace-Id`, which `cairn-web` logs next to a failed call; it sits right after Boot's `ServerHttpObservationFilter` (order `HIGHEST_PRECEDENCE + 1`), the only place where the request's span is already current. Batch use case lines carry a trace id per chunk or item, not per job. Scheduler correlation is not covered by any test.

## Security

Authentication is session-based WebAuthn, not a bearer token: the passkey ceremony needs
server-side state to hold the challenge between the registration or assertion options call and its
verification. The session is stored in PostgreSQL by Spring Session JDBC (tables from changeset
013), in a persistent cookie, so a deploy does not sign everyone out. The cookie is `__Host-SESSION`
(`Secure`, no domain, path `/`), and `SESSION` under the `local` profile, which serves plain HTTP.

A session lives 15 minutes (`spring.session.timeout`) until someone signs in, because the anonymous
`POST /webauthn/authenticate/options` stores its challenge in one. `SignedInSessionLifetime`, a
`SessionAuthenticationStrategy` added to the composite Spring builds, stretches it to 30 days
sliding (`app.security.session-lifetime`) on a password or a passkey sign-in. Both sign-ins rotate
the session id: the password form login gets the composite from the shared objects by itself, and
`WebAuthnConfig.rememberingTheCredential` hands the same composite (CSRF strategy included) to the
WebAuthn filter, which Spring builds with a no-op strategy otherwise.

Password guessing is throttled per client address (`getRemoteAddr()`, resolved from the forwarded
headers, see Gotchas), never globally, so a stranger cannot lock the owner out (`PasswordGuessThrottle`,
`PasswordThrottleFilter`). Each `POST /authenticate` is counted atomically on admission, before the
password check, so concurrent guesses cannot slip through: from the 5th attempt on it answers 429
with `Retry-After` for `2^(n-5)` seconds capped at 15 minutes, and a success resets that address.
An address is forgotten 15 minutes after its last block lapsed, so scattered typos never add up.
State is bounded to 10,000 addresses. Passkey sign-in is never throttled. The failed-login log line carries the client
address and the first 32 characters of the username.

CSRF protection is on, because the session rides a cookie, which the browser attaches on its own
(`CsrfCookieFilter`, `SpaCsrfTokenRequestHandler`). Only `app.security.permit-all`, set by the
`local` profile and by `CucumberSpringConfiguration`, switches it off.

`WebAuthnConfig` refuses to boot with the default `CAIRN_PASSWORD` (`app.security.password`)
outside the `local` profile.

Controller tests authenticate with spring-security-test's `user()` post-processor.

## Titles

There is no title management endpoint: a title exists only while a line holds it, created with the
first line (`POST /holdings` with an inline `instrument`, or an `instrumentId` already tracked) and
removed with the last. `GET /instruments/search` queries one price source (`SearchInstrumentsUseCase`,
over the `ResolveInstrumentPort` resolvers, which the import also uses through
`InstrumentResolutionService`) and marks the results already tracked.

## Portfolio import

`POST /portfolio/import` is one of several places where writes must succeed or fail together. Each
has its own transaction boundary in `infrastructure/transaction/`: `PortfolioImportTransaction` for
the import, `AccountDeletionTransaction` for deleting an account, `CashBalanceTransaction` for a cash balance, and `HoldingTransaction` for
creating (with an inline new title), deleting and selling a line, where the title and its quotes go
in the same transaction as the last line that held it (`InstrumentCleanup`, CASH exempt). Each wrapper also measures the edit (`PortfolioAdjustmentService`, net worth before and after) and publishes the `PortfolioAdjusted` once it has committed. All exist
because `cairn-domain` is plain Java and cannot open a transaction itself. All call the use case
rather than implementing it, on purpose: `useCasesAreImplementedByDomainServicesOnly`
rejects an inbound port implemented outside `..domain.service..`, and a wrapper that implemented it
was the first shape tried for the import. The corresponding controller depends on the wrapper class,
not on the port, so the transaction cannot be bypassed by accident.

The import use case has two steps so no connection is held during HTTP: `prepare` validates the rows
and resolves the unknown references through the price-source resolvers, and writes nothing; `apply` takes the
resulting `ImportPlan`, validates again against the database without resolving, and performs every
write. `PortfolioImportTransaction` calls `prepare` outside any transaction and opens one (a
`TransactionTemplate`, not `@Transactional`) only around `apply`.

Validation happens twice on purpose: `PortfolioCsvReader` checks shape, types and enums, the domain
checks business rules. Both refuse with **every** offending row, never just the first, and both
leave the database untouched. The reader throws `ImportFileRejectedException`, whose errors already
carry the one-based file line. The domain throws `PortfolioImportRejectedException`, whose errors
carry a zero-based row index, and the controller places them back on their lines through the
`ImportFile` the reader returned. A row's line is not its index plus a constant: the reader skips
blank lines and lines starting with `#`, which is how the template's commented example rows stay in
the file without ever being imported. The advice only renders the lines as an RFC 9457 `errors`
extension member.

An `ImportError` carries an **`ImportErrorCode` and the offending token, never a sentence**. The
consumer is a bilingual UI whose convention is that error wording comes from its own translation
files, never from the server, so a message built here could not be shown. Adding a failure mode
means adding a code to the enum, to the contract's `ImportErrorResponse`, and to the consumer's
translations — deliberately three visible places rather than one silent string.

An import matches an existing instrument by ISIN **or** source reference before resolving
(several titles may share an ISIN: the one the account holds, else the first EUR Yahoo one, else the
first), which is
what lets `import.feature` exercise the whole HTTP path without calling Yahoo or CoinGecko. Keep
new import scenarios on already-existing instruments for the same reason.

## Deployment

The host runs **several applications**, so Cairn owns neither ports nor host configuration. Both
belong to the `infra` repository: Terraform for the OVH resources, Ansible for the server, the
shared Caddy proxy in `/srv/proxy` and the monitoring. Cairn joins the proxy over the external
`edge` network and drops its own site snippet into `/srv/proxy/sites/`.

**`compose.prod.yaml`** is a standalone file, not a merge target for `compose.yaml`: it pulls
prebuilt images from GHCR and publishes no public port. The only published port is PostgreSQL's,
on the host's loopback (`127.0.0.1:5432`), for a database client through an SSH tunnel (host
`localhost`, port 5432, user and database `app`). The backend images are tagged `${TAG}` and the
frontend `${WEB_TAG}`, deliberately two variables: `cairn-web` is a separate repository with its
own history, and neither half waits on the other to deploy.

`cairn.caddy` is Cairn's own site snippet, deployed into the proxy's `sites/`. Routing is by path,
so no backend hostname is baked into `cairn-web`'s image and both halves share one origin, which
the session cookie requires (`secure`, `SameSite=Strict`). Caddy resolves `api` and `web` over
`edge` per request, not at startup, so the proxy comes up and recovers whether or not Cairn is
running.

**`/api` is a proxy-only prefix and must be stripped.** The contract declares `/session`,
`/portfolio` and the rest at the root; the prefix exists solely to tell the two backends apart at
this one point, and `cairn-web`'s `proxy.conf.json` strips it the same way in development. Hence
`handle_path /api/*`, not `handle`. Forwarded verbatim it 404s every authenticated call while
looking healthy from outside: unauthenticated, Spring answers 401 before routing, so a missing
route is indistinguishable from a guarded one. What Spring Security serves itself is forwarded
unchanged: `/logout*` for sign-out, and the two endpoints the SPA plays the passkey ceremony
against itself: `/webauthn/*` for the registration options and verification, and `/login/webauthn`
for the assertion endpoint (it sits under `/login` rather than `/webauthn`). `/login` itself is
deliberately absent and matched by neither `/webauthn/*` nor `/login/webauthn`: the frontend owns
that path, since Spring's generated sign-in page is switched off.

Only `api` and `web` join `edge`; `web` joins nothing else, since Caddy routes `/api` itself and
nginx proxies nothing. **`postgres` deliberately stays on the default network**, out of
reach of every other application sharing the proxy. So do `kafka`, `registry` and `worker`: nothing outside
this compose project needs to reach any of them.

The three backend images run as the unprivileged `cairn` user, and `api`, `worker` and `batch` run
with `no-new-privileges` and every capability dropped. The snippet caps a request body at 1 MB under
`/api` and strips the `Forwarded`, `X-Forwarded-Prefix`, `X-Forwarded-Port` and `X-Forwarded-Ssl` headers a client could send before they
reach the API (`forward-headers-strategy: framework` trusts them). The `schema` image reads the
database password from `LIQUIBASE_PASSWORD` through a `cairn-schema` Maven profile, never from its
command line. It resolves the Liquibase plugin and the PostgreSQL driver at image build and runs
`mvn -o` at deploy time, so a Maven Central outage cannot fail a deploy.

**`kafka`/`worker`.** `kafka` is a single-node KRaft broker (`apache/kafka`, no ZooKeeper),
`worker` is `cairn-kafka`'s image: it declares the `cairn.portfolio`, `cairn.alerts` and `cairn.alerts.DLT` topics on
startup, runs the intraday refresh scheduler and consumes `RefreshCompletedEvent`, `ValuationRecordedEvent`, `PortfolioAdjustedEvent` and the alert events; it has no web
server (`spring.main.web-application-type: none`). `deploy.sh`'s `up`
argument order (`postgres kafka registry worker api`) is not a start order and `api` does not depend on
`worker`: the worker creates the topics on its first start, and an event published before that is
dropped and logged. `deploy.sh` pulls/prunes the `cairn-kafka` image alongside the other three.

**PostgreSQL first, then the
event**: `QuoteAnnouncementService` publishes only after the caller's transaction has written the
quote/refresh outcome, never before (the API's `QuoteRecordingService` does the same for a manual
quote, announcing a `MANUAL` refresh so the worker records a valuation point), so a broker outage can drop an event but never leaves a
published event pointing at data that was never saved.

**`registry`.** Apicurio Registry 3.3.5 (`apicurio/apicurio-registry`), reachable only inside the compose project at `http://registry:8080`, with SQL storage in the `registry` schema of database `app` (changeset 026). `mem_limit` is 320m in `compose.prod.yaml` (214 MiB measured). The `worker` depends on it being healthy and is the only registrar; `deploy.sh` pulls it and starts it with `postgres kafka registry worker api`. The event payloads are Avro binary, so read them with the commands in [docs/operations.md](docs/operations.md), not a plain console consumer.

`CAIRN_DOMAIN` is set twice, and the two must agree: in `/srv/cairn/.env` (feeding the api
container's `CAIRN_RP_ID`/`CAIRN_ORIGIN`) and in `/srv/proxy/.env`, written by infra's Ansible
(feeding the snippet's site address, since Caddy is what reads it). It should be a subdomain,
never the apex: an apex `rp-id`
would make Cairn's passkeys usable by every other application on the domain. Changing it after the
first passkey registration breaks every existing credential — `rp-id` is bound into them.

Never run `compose.yaml` and `compose.prod.yaml` on the same host: both declare
`postgres`/`api`/`web`/`schema`/`batch`/`kafka`/`worker` against the same `cairn-data` and
`kafka-data` volume names.

**`compose.local.yaml`** is what `spring-boot:run` starts through Spring Boot's Docker Compose
support (`spring.docker.compose.file`), its own `cairn-local` project and volume. `docker compose up
--wait` returns as soon as a one-shot container is running, not when it has finished, so
`schema-applied` exists only to hold `--wait` until the `schema` migration has completed; without it
the application starts against an empty schema and `ddl-auto: validate` fails. `start.skip: never`
makes every application run `up`, because Spring skips it when any service of the project is already
running, which would leave the worker without Kafka whenever the API started first. `start-only`
keeps one application's exit from stopping the database another one is still using.

**Deploying.** `.github/workflows/deploy.yml` runs on every push to `main`: it calls `ci.yml` and,
side by side with it, builds `api`, `schema`, `batch` and `kafka` and pushes them to GHCR as `sha-`
followed by the commit's first 7 characters. Once both are green, the deploy job ships
`compose.prod.yaml`, `cairn.caddy`, `deploy/deploy.sh`, `deploy/run-batch.sh` and
`deploy/cairn.cron` to the server, reloads the shared proxy rather than restarting it so the
other sites keep serving, applies the Liquibase changelog on its own before anything
starts, then brings up `postgres`, `kafka`, `worker` and `api` and waits for `/api/actuator/health`. Rolling back is
running the workflow by hand with the full SHA of an earlier commit: it checks that the images
exist and that the `ci / ci` check passed on that commit, then deploys that commit's files and
images without building. A running deploy is never
cancelled; GitHub keeps only the newest pending run in the `deploy` concurrency group, so a
rollback dispatched while another run waits can be superseded by a later push, and the run list
must be checked after dispatching one. Rolling back to a commit deployed before lot K means
dispatching the Deploy workflow with "Use workflow from" set to the last release tag before lot K,
so the old workflow runs with its old image list; `kafka` and `worker` then keep running untouched
until the next deploy, which is harmless. `cairn-web` has the mirror workflow for `web` alone; both
scripts take `/srv/cairn/.deploy.lock` because both edit `/srv/cairn/.env`, and GitHub concurrency
does not span repositories.

**Scheduled jobs.** `deploy/cairn.cron` holds the batch schedule, in the server's timezone
(Europe/Paris). `deploy.sh` rebuilds the deploy user's crontab from every application's
`/srv/*/*.cron`, so never install a fragment alone. Each line goes through `deploy/run-batch.sh`,
which adds a unique `run.at` job parameter and pings the Uptime Kuma push monitor
named in `/srv/cairn/.env` only when the run succeeds. Each run is its own JVM with an empty in-memory job repository, so nothing refuses a rerun with identical parameters (only a second launch inside one JVM would be refused); `run.at` keeps each run distinct in the logs and the job parameters. Intraday refreshes are not cron jobs: they
live in the worker itself, as a `@Scheduled` method (zone Europe/Paris, EQUITY+ETF every 15 min
Mon-Fri 9:00-17:45, CRYPTO every 15 min at minutes 7, 22, 37 and 52 because CoinGecko's free API times out on round minutes and the two runs no longer start together), which is why `CRYPTO` has left `deploy/cairn.cron`. Its
heartbeat is the `KUMA_PUSH_INTRADAY` push monitor, pinged only when a run refreshed something or
had no failure. `snapshotJob` runs at 23:30 Paris (`30 23 * * *`), recording the day's measured
portfolio value and its `ACCOUNT_TYPE`/`ASSET_CLASS` ventilations; its heartbeat is the
`KUMA_PUSH_SNAPSHOT` push monitor, interval 25 h. The worker's `DailySummaryScheduler`
(`kafka/schedule/`) sends the day's Telegram summary Monday to Friday at 19:45 Paris
(`0 45 19 * * MON-FRI`), reading `GetPerformanceUseCase.performance(D1)` so its numbers match the
dashboard's 1J tile; not on weekends, when a stock's day change would just replay Friday's. Its
heartbeat is the `KUMA_PUSH_SUMMARY` push monitor, interval 73 h (see the push monitors
section of [docs/operations.md](docs/operations.md) for why 25 h does not fit a weekday-only job); a recap skipped because no chat is linked still pings it. The worker's
`PeriodSummaryScheduler` sends three more recaps over calendar periods through `SendPeriodSummaryUseCase`: the
week Monday to Friday on Saturday (`0 0 9 * * SAT`), the previous month on the 1st (`0 0 9 1 * *`) and the
previous year on January 1st (`0 5 9 1 1 *`), all Europe/Paris. They read
`GetPerformanceUseCase.performanceSince(baseline)`, the latest quote on or before the day before the period
starts (clamped to the latest first-quote date) times current quantities: a line sold during the period is
absent from both ends, a line bought during it counts from the period start, not from its purchase. A recap
whose quote history starts after the period is skipped with a WARNING. They have no heartbeat and no env var:
a failure is logged at ERROR like the daily one, and a run missed while the worker is down is never caught up. `TelegramNotificationAdapter`
(`cairn-adapter`'s `client/`) is wired in every application, not the worker alone:
`TelegramClientProperties`' `botToken` carries no validation annotation, so `cairn-api` and
`cairn-batch` start without any `TELEGRAM_*` variable set, and the adapter only checks it when a
send is actually attempted.

**Disk.** `deploy.sh` deletes every Cairn backend image except the deployed tag: `docker image
prune` only removes untagged images, and each deploy leaves three tagged ones behind.

The deploy authenticates as the `deploy` user with the key in the `DEPLOY_SSH_KEY` secret of the
`production` environment, which both repositories need. The host address and its SSH host key sit
in the workflow in clear: neither is a secret, and pinning the fingerprint is what stops a deploy
from trusting whatever answers on that address. Reinstalling the server changes that host key.

Rollback reaches only commits deployed this way: earlier commits have no `sha-` images. Liquibase
never undoes a changeset either, so rolling back across a schema change leaves an older API facing a
newer schema, which `ddl-auto: validate` may refuse.

### Releasing

Work happens on a short branch and lands through a pull request; a squash merge makes the PR title
the commit on main. The merge deploys, and a deploy that worked publishes a CalVer release,
`vYYYY.MM.DD.n`, whose notes git-cliff builds from the commit subjects since the previous one
(`cliff.toml`). The Releases page is therefore the history of what production has run. There is no
CHANGELOG.md: it would mean a bot commit on main per deploy, for content the Releases page already
holds. A rollback redeploys an already released commit and mints no version.

## Gotchas

- **A published port ignores ufw.** Docker writes its own iptables rules ahead of ufw's, so `5432:5432` would open PostgreSQL to the internet although ufw only allows 22, 80 and 443. Every port in `compose.prod.yaml` stays bound to `127.0.0.1`; check with `ss -ltn` on the server after a change.

- **A changeset's identity is id + author + file path, and its checksum is its content.** Renaming a changeset file, changing its extension or reformatting it makes Liquibase see an applied changeset as new (and replay it against production) or fail checksum validation. Any such change needs a `databasechangelog` update on every database first, the way `deploy/liquibase-xml-to-sql.sql` did for the XML to SQL conversion: new `filename`, `md5sum = NULL` (Liquibase recomputes a NULL checksum on the next update). The recorded filename is `src/main/resources/db/changelog/changesets/<name>`, as `mvn liquibase:update` runs it.

- **Apicurio Registry 3.3 spellings differ from its 2.x and operator docs.** The global rules are `APICURIO_RULES_GLOBAL_COMPATIBILITY` and `APICURIO_RULES_GLOBAL_VALIDITY` (checked against `GET /apis/registry/v3/admin/rules`; the operator docs show `REGISTRY_RULES_GLOBAL_*`). Readiness is served on the management port, `http://localhost:9000/health/ready`, not on 8080 and not under `/q`. Its tables live in the `registry` schema (changeset 026) through `currentSchema=registry` in the datasource URL; the `cairn-schema` changelog never creates them, the registry does on first start. Apicurio 3.3.3 exposes no request timeout key, only `retry-count` and `retry-backoff-ms`, so a registry that accepts TCP and never answers is not bounded on the client side.
- **A registry outage after the first record changes nothing, on both sides.** The Apicurio serializer and deserializer keep a resolved schema in a per-instance fast path cache with no expiry, in front of the resolver cache whose `check-period-ms` (30 s) would otherwise force a registry call; `anExpiredCacheEntrySurvivesARegistryOutage` proves it, so no `fault-tolerant-refresh` key is set.
- **The worker's registry `RestClient` is forced to HTTP/1.1** (`SchemaRegistrationConfig`): the JDK HTTP client's HTTP/2 upgrade times out against Apicurio. Do not remove the override.
- **The worker must register byte-identical content.** Producers find a schema by its content, so any difference from `getClassSchema().toString()` (a reformatted or hand-edited copy) makes every producer lookup miss and every publish drop.
- **Avro 1.12 refuses classes it does not trust.** Call `TrustedEventClasses.register()` before any Avro serialization or deserialization in a new entry point or test; production does it from `KafkaMessagingConfig`.
- **The three producers (api, worker, batch) wait up to 2000 ms for metadata (`max.block.ms` in their `application.yml`).** A first send after a deploy needs a metadata fetch that can exceed 250 ms, and each batch run is a fresh JVM whose first send can now be a `PortfolioAdjusted` (a first quote). `PublishEventPort` never throws, so a dropped alert (`alert_state` has already advanced) or a dropped `PortfolioAdjusted` (the peak is not shifted, which recreates a false alert) is lost for good and no test catches it. Do not lower them. With the broker down, an api edit or manual quote can hold its response up to 2 s.
- **The quote upsert must never set `first_fetched_at` on conflict.** `QuoteJpaRepository.upsert` writes it on insert only; updating it would make a fund's NAV look newly arrived on every refresh and replay its move all day.
- **Build with `-am`** (`./mvnw verify -pl cairn-kafka -am`): a stale sibling in `~/.m2` (`cairn-events`, `cairn-adapter`) breaks the Spring context.

- **A killed migration leaves a lock that blocks every later deploy.** Liquibase takes a row in
  `DATABASECHANGELOGLOCK` before applying anything and releases it on exit. A `schema` container
  killed mid-run, by a reboot or a `docker kill`, never releases it: the next deploy waits five
  minutes on `Waiting for changelog lock` and fails with `Could not acquire change log lock`.
  Nothing times out on its own and no retry helps. Clear it on the server, then redeploy:

  ```bash
  docker exec -i cairn-postgres-1 psql -U app -d app -c "update databasechangeloglock set locked = false, lockgranted = null, lockedby = null;"
  ```

  Check first that no migration is genuinely running (`docker ps | grep schema`): releasing the
  lock under a live migration lets a second one run against a half-applied changeset.

- **`deploy.sh` is shipped as a file, never piped into `ssh bash -s`.** `docker compose run`
  attaches the caller's stdin to the container, so a piped script is read and discarded by the
  migration container: the first release migrated the database and then silently never started the
  API.

- **The `local` profile hides the whole security layer.** `app.security.permit-all=true` disables
  CSRF and authentication outright, so nothing that depends on them is exercised until production.
  That is how the CSRF token handler shipped rejecting every write the SPA made: Spring's own forms
  carry an XOR-masked token, Angular echoes the raw cookie value in a header, and only one of the
  two was accepted. Reads were unaffected, which made it look like a loading problem. When touching
  `WebAuthnConfig`, reason about both clients, and check against the deployed application.

- **The client address comes from headers the proxy must sanitise.** `server.forward-headers-strategy: framework` installs Spring's `ForwardedHeaderFilter`, which trusts the RFC 7239 `Forwarded` header over `X-Forwarded-For` and checks no trusted proxy. Unless `cairn.caddy` strips `Forwarded` (and `X-Forwarded-Prefix`, `-Port`, `-Ssl`), a client chooses the address that `getRemoteAddr()` returns, so it picks the key of the password throttle and the address in the sign-in log.

- **A blank string is not a value.** The `(price_source, source_ref)` unique index on `instruments` is partial (`WHERE source_ref IS NOT NULL`), so
  rows without a source reference only coexist while the column is `null`. The web form posts
  `""` for an untouched field, and two of those collide: the second crypto created without a source reference answered
  500. `Instrument` now normalises blanks to `null`. Give any new nullable column the same treatment.
- **A domain invariant throws a `BusinessException`, never an `IllegalArgumentException`**, which the advice
  would not map at all and would surface as a 500. `DataIntegrityViolationException` maps to 409.
- **Changeset `002-spring-batch-metadata` keeps author `starter`**, the one exception to author `cairn`: changing it would make Liquibase run the changeset again in production. It still creates the tables; `022-drop-spring-batch-metadata` drops them.
- **`spring-boot-starter-batch` in Spring Boot 4 has no JDBC job repository**: `spring.batch.jdbc.initialize-schema` is an unknown property there and the repository is in memory. `spring-boot-starter-batch-jdbc` provides the JDBC one, and its schema would have to be the Spring Batch 6 one, not the 5.2.2 tables of changeset 002.
- The aggregator declares the Spotless plugin although it holds no Java: `spotless:check` from the root resolves the plugin prefix per project and fails on any project that lacks it.
- **`cairn-schema` stays a test-scope dependency of the application modules only** — never add it (or `liquibase-core`) to `cairn-domain`/`cairn-adapter`, and never widen its scope past `test`. An application must never be able to migrate the database itself.
- **Without Docker, `cairn-adapter`'s coverage gate fails under `-DskipITs`**: expected, not a regression — its persistence code is only exercised by `*IT` tests.
- **`cucumber-junit-platform-engine` must stay pinned to a version built against the same `junit-jupiter` line Spring Boot manages** (`cucumber.version` in `cairn-api/pom.xml`): a newer Cucumber needs a newer JUnit Platform than this project's dependency management provides, and fails at test discovery with `NoClassDefFoundError`.
- **Spring Boot initializes Logback once per test JVM**: the first context to start sets the log format for every later one, whatever their properties say. `StructuredLoggingIT` calls `LoggingSystem.cleanUp()` in a static block so its context applies ECS even when Failsafe runs another `*IT` before it.
- **`CucumberIT` always reports "Tests run: 0"** in the Surefire/Failsafe console summary — cosmetic, not a sign the suite didn't run. `cucumber.plugin=pretty,summary` (`junit-platform.properties`) prints the real scenario/step counts right above it.
- **The API is the bot's only `getUpdates` reader.** A webhook set on the bot by hand makes `getUpdates` answer 409 (linking fails with a 502), and any second poller (a debug script calling `getUpdates`) consumes the `/start` messages before the API sees them.
- `mvnw` must stay executable on Linux CI (`git update-index --chmod=+x mvnw` if git loses the mode on Windows). `mvnw.cmd` is `-text`: Dependabot's wrapper bumps commit it with CRLF regardless of `.gitattributes`, and a normalizing rule then shows it modified in every clone.
- GitHub Actions in `.github/workflows/` are pinned by commit SHA — when adding one, pin it the same way.
- The required status check `ci` is the gate job at the end of `ci.yml`: a new CI job must be added to its `needs`, or its failure will not block a merge.
- `ci.yml` splits `verify` over three runners: `api`, `workers` (`cairn-batch`, `cairn-kafka`), and `core`, which is everything else **by exclusion**, so a new module is verified there without any change. Moving a module out of `core` means adding it to a part and to `core`'s exclusion list; forgetting the exclusion only verifies it twice.
- A merge made with `GITHUB_TOKEN` triggers no `push` workflow, which is why `dependabot-auto-merge.yml` uses the `DEPENDABOT_MERGE_TOKEN` secret when it exists. That secret only reaches runs Dependabot itself triggered, so the job checks `github.actor`: a branch update or a fix pushed by anyone else would otherwise re-arm auto-merge with `GITHUB_TOKEN`, and the merge would never build or deploy `main`.
