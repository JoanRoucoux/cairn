# Operations

## Production layout

Cairn assumes a host shared with other applications. The server, the shared Caddy proxy and the
monitoring are managed in a separate infrastructure repository; Cairn owns `/srv/cairn` only.

```
/srv/proxy/    the shared Caddy, ports 80/443, one snippet per site in sites/
/srv/cairn/    compose.prod.yaml, .env, deploy.sh, run-batch.sh, cairn.cron
```

Every push to `main` deploys, through `.github/workflows/deploy.yml` (the Deployment section of
[AGENTS.md](../AGENTS.md) has the details). Every deploy that works publishes a CalVer release.

The core of what `deploy/deploy.sh` does, by hand, once the images are pulled:

```bash
cd /srv/cairn
sed -i "s|^TAG=.*|TAG=sha-1a2b3c4|" .env
docker compose -f compose.prod.yaml --profile migrate --profile batch pull schema api batch kafka worker registry
docker compose -f compose.prod.yaml --profile migrate run --rm -T schema </dev/null
docker compose -f compose.prod.yaml up -d --wait postgres kafka registry worker api
```

The migration runs first, on purpose: `ddl-auto: validate` means a failed migration must block the
deploy rather than half-start it. The script then rebuilds the deploy user's crontab from every
`/srv/*/*.cron` and removes the Cairn backend images other than the deployed tag.

## Domain and passkeys

`CAIRN_DOMAIN` is set in both `.env` files, `/srv/cairn/.env` and `/srv/proxy/.env`, and the two
must agree, since the api container reads one (as `CAIRN_RP_ID` and `CAIRN_ORIGIN`) and Caddy the
other. Use a subdomain, not the apex: an apex `rp-id` would make Cairn's passkeys usable by any
other application on the domain. Choose it once, too: `rp-id` is bound into every credential
registered against it, so changing the domain later breaks every existing passkey. See the
Deployment section of [AGENTS.md](../AGENTS.md) for the routing details.

## Push monitors

`deploy/run-batch.sh` pings an Uptime Kuma push monitor after each cron-triggered batch run, and
the worker's schedulers ping their own. Each monitor's URL lives in `/srv/cairn/.env`, under the
variable name its heartbeat uses:

| Variable             | Job                                       | Schedule                              |
| -------------------- | ----------------------------------------- | ------------------------------------- |
| `KUMA_PUSH_EQUITY`   | `refreshQuotesJob` (EQUITY)               | cron `0 19 * * 1-5`                   |
| `KUMA_PUSH_ETF`      | `refreshQuotesJob` (ETF)                  | cron `15 19 * * 1-5`                  |
| `KUMA_PUSH_FUND`     | `refreshQuotesJob` (FUND)                 | cron `0 11 * * 2-6`                   |
| `KUMA_PUSH_SNAPSHOT` | `snapshotJob`                             | cron `30 23 * * *`, interval 25 h     |
| `KUMA_PUSH_INTRADAY` | worker's intraday refresh scheduler       | not a cron job                        |
| `KUMA_PUSH_SUMMARY`  | worker's daily Telegram summary scheduler | `0 45 19 * * MON-FRI`, interval 73 h  |

The summary runs Monday to Friday only, so its monitor waits 73 h: a 25 h interval would alert
every weekend. A weekday failure is noticed the same evening anyway, when no message arrives.

## Backfilling quotes

`backfillQuotesJob` loads the daily close history of instruments from their price provider and
upserts it into `quotes`, one row per instrument and day. It has no cron entry and no push monitor:
it is run by hand. Run it after adding a line with a new title whose history you want on the charts, or after
an outage that left gaps in the daily closes. It is idempotent, since an existing day is overwritten
with the provider's close, so running it twice is harmless. Instruments priced by hand (`MANUAL`)
are skipped.

Parameters, all optional:

| Parameter      | Meaning                                                                                 |
| -------------- | --------------------------------------------------------------------------------------- |
| `instrumentId` | UUID of one instrument. Without it, every non-manual instrument is backfilled.          |
| `from`         | First day to keep, `YYYY-MM-DD`. Without it, `2015-01-01`.                              |
| `run.at`       | Unique value that keeps the run distinct in the logs, as for the other jobs.           |

```bash
cd /srv/cairn
docker compose -f compose.prod.yaml --profile batch run --rm -T batch \
  --spring.batch.job.name=backfillQuotesJob instrumentId=<uuid> from=2024-01-01 \
  "run.at=$(date +%Y%m%dT%H%M%S)" </dev/null
```

`deploy/run-batch.sh` is not used here: it insists on a push monitor variable and pings it, and this
job has none. Each instrument goes to the provider that supports its price source, with its own
depth: Yahoo returns its whole series (`range=max`), SG Sirius and Amundi their whole NAV series,
and CoinGecko only the last 90 days, whatever `from` says. `from` only trims what the provider returned. A
provider failure for one instrument fails the step and the job, and the instruments already
processed keep their rows; fix the cause and rerun it.

## Telegram summary

Monday to Friday at 19:45 (Europe/Paris), the worker sends net worth, the day's change and each
envelope's change to Telegram, with the dashboard's 1D figures. To set it up:

1. Create a bot with [@BotFather](https://t.me/BotFather) (`/newbot`) and put its token in
   `/srv/cairn/.env` as `TELEGRAM_BOT_TOKEN`.
2. Open the profile page, Telegram, Connect Telegram, then press Start in Telegram.
3. Create the push monitor above and put its URL in `/srv/cairn/.env` as `KUMA_PUSH_SUMMARY`.

The weekly (Saturday 09:00), monthly (the 1st, 09:00) and yearly (January 1st, 09:05) recaps reuse the same bot and have no push monitor: a failed send only shows in the worker log, and a recap missed while the worker is down is not sent later.

The bot token never appears in the logs, not even on a failed send: neither `docker logs cairn-worker-1`
nor the api container's logs may ever show it. Until the chat is linked, recaps are skipped with the INFO line
`summary not sent: no Telegram chat linked`, and the daily one still pings its heartbeat.

## Alerts

The worker watches every valuation it records and sends a Telegram message when the day move crosses
a 2 percent tier (up or down, rearmed at midnight Paris), when the portfolio reaches a new all-time
high (at most one message per Paris day), and when it falls below its high by a further 5 percent
tier (rearmed only by a new high). Detection (`AlertConsumer`, group `cairn-alerts`) publishes an
alert event on `cairn.alerts`; delivery (`AlertNotificationConsumer`, group `cairn-alert-notifier`)
sends it to the linked chat. With no chat linked the alert is dropped, with the INFO line
`alert not sent: no Telegram chat linked`.

A holding, cash balance, account deletion or import made in the app is not meant to fire an alert: the API
measures the net worth before and after the edit and, once it has committed, publishes a
`PortfolioAdjusted` event with both the total before and the change. The worker scales the stored
peak by (total before + change) / total before, so the drawdown ratio is kept (a flat addition
would turn a 3 percent drawdown into a 5 percent one after a large withdrawal); with a total
before of zero or less it adds the change. `peak_at` is unchanged, `last_adjusted_at` is set, and an
event not after `last_adjusted_at` is ignored as a redelivery. A first quote (a title with no quote yet,
from a search or an import) is an adjustment too: the worker, the batch jobs and a manual quote save it
through `QuoteSavingService`, which measures the net worth around that save and publishes the
`PortfolioAdjusted` before the refresh event that triggers the next valuation. Accepted limits:

- A backfill run by hand stamps its adjustment when the chunk measures it but sends it at the chunk
  commit, so an adjustment published in between with a later time makes the backfill's one be ignored
  as a redelivery. Fix any wrong peak with the `update alert_state` recipe below.

- A valuation in flight around an edit can be evaluated against the shifted peak, within a window of
  milliseconds. The fix for any wrong peak is the `update alert_state` recipe below.
- The peak taken before the deploy of this feature came from raw history, so edits made before it
  stay in it.
- The drawdown message shows the shifted peak with its original date.

The detection state lives in the single row of `alert_state` (peak, tiers, last evaluated valuation, last adjustment).
To start again from a clean slate, delete that row (`delete from alert_state;` on the `postgres`
container): the next valuation seeds it again from the highest snapshot or valuation, without
sending anything for the tiers already crossed.
Deleting reseeds from the same history, so a bogus high (a provider spike, a mistyped manual quote) comes straight back. Correct the row instead:

    docker exec -i cairn-postgres-1 psql -U app -d app -c "update alert_state set peak_eur = <value>, peak_at = '<timestamp>', drawdown_tier = 0;"


Delivery is at-least-once. A failed send is retried 4 times (2 s, 6 s, 18 s, 54 s) and then the
record goes to `cairn.alerts.DLT`, which nothing consumes. A Telegram call that succeeded but timed
out, a crash between the send and the offset commit, or a replay by hand can send one message twice;
there is no sent-messages table.

Read the dead letters like the other events, and check the `kafka_dlt-exception-message` header for the
cause. The DLT keeps its records 7 days, like the other topics. A record that could not be
deserialized lands there as raw bytes (without retries), and `-s value=avro` stops on it, so read in two
ways:

```bash
docker run --rm --network cairn_default edenhill/kcat:1.7.1 \
  -b kafka:9092 -t cairn.alerts.DLT -C -e -s value=avro -r http://registry:8080/apis/ccompat/v7 -f '%o %h\n%s\n'
docker run --rm --network cairn_default edenhill/kcat:1.7.1 \
  -b kafka:9092 -t cairn.alerts.DLT -C -e -f '%o %h %S bytes\n'
```

The first prints each alert decoded, the second only the offset, headers and size, which works for
every record.

To replay one record by hand once the cause is fixed, write its payload to a file on the host (one
record, `-o` is its offset in the DLT), then publish the file as one message on `cairn.alerts`:

```bash
docker run --rm --network cairn_default edenhill/kcat:1.7.1 \
  -b kafka:9092 -t cairn.alerts.DLT -C -o <offset> -c 1 -e -f '%s' > record.bin
docker run --rm --network cairn_default -v "$PWD:/data" edenhill/kcat:1.7.1 \
  -b kafka:9092 -t cairn.alerts -P /data/record.bin
```

A file given as an argument is one message whatever bytes it holds, which stdin is not (it splits on
newline bytes). The notifier then handles the record like a new alert; a raw-bytes poison record is
not worth replaying.

## Reading the events

Event payloads on `cairn.portfolio` and `cairn.alerts` are Avro binary, so the broker's console
consumer prints unreadable values. Decode them with `kcat` through the registry's Confluent
compatible API, from a throwaway container on the production network (`cairn_default`):

```bash
docker run --rm --network cairn_default edenhill/kcat:1.7.1 \
  -b kafka:9092 -t cairn.portfolio -C -e -o -5 -s value=avro -r http://registry:8080/apis/ccompat/v7
```

`-e` stops at the end of the topic and `-o -5` reads the last five records of each partition; until 2026-11-01 the old JSON records still retained make kcat stop with `Invalid CP1 magic byte 123`, so read only the newest record with `-o -1` until then. The registry keeps at most 5 database connections (`select count(*) from pg_stat_activity where datname = 'app' and application_name not like 'psql%'` on the `postgres` container). To list the registered schemas, call the registry from the same
network (the `worker` container has no `curl`):

```bash
docker run --rm --network cairn_default curlimages/curl:8.11.1 -s \
  http://registry:8080/apis/registry/v3/groups/com.roucoux.cairn.events/artifacts
```

Six artifacts are expected, `RefreshCompletedEvent`, `ValuationRecordedEvent`, `PortfolioAdjustedEvent`, `DayMoveAlertEvent`, `AllTimeHighAlertEvent` and `DrawdownAlertEvent`, registered by the
worker at startup. The registry is not published on the host.

One-off cleanup after the deploy that removed the per-quote events: delete the unused `cairn.prices` topic on the broker and the `PriceUpdatedEvent` artifact from the registry (group `com.roucoux.cairn.events`). The commands are given at deploy time, not scripted.

## Reading the logs

Logs stay in Docker; their rotation is the host's concern (infra repository). In prod every line is
ECS JSON (`LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs` in `compose.prod.yaml`), local runs stay plain text.

```bash
cd /srv/cairn
docker compose -f compose.prod.yaml logs --no-log-prefix api | jq -R 'fromjson? | select(.log.level != "INFO")'
docker compose -f compose.prod.yaml logs --no-log-prefix api worker | jq -R 'fromjson? | select(.traceId == "<trace id>")'
docker compose -f compose.prod.yaml logs --no-log-prefix api | jq -R 'fromjson? | select(.useCase) | {useCase, method, outcome, durationMs}'
```

`fromjson?` skips the few non-JSON lines printed before Logback starts. Every call to an inbound port
produces one `cairn.usecase` line with `useCase`, `method`, `outcome` (`success` or `failure`),
`durationMs` and, on failure, the `exception` class. Arguments, results and the exception message are
never logged there, since a domain message can carry a quantity.

Every line logged while handling a request, a Kafka record, a batch chunk or a scheduled run
carries `traceId` and `spanId`; startup lines do not. The trace id follows an event from `api` to `worker`
through the Kafka record headers, so the second command above shows both sides of a quote
announcement. Batch use case lines carry a trace id too, but one per chunk or item, not one per job
run. Nothing is exported: `management.tracing.export.otlp.enabled` and
`management.otlp.metrics.export.enabled` are both `false`. Do not switch off
`management.tracing.export.enabled` instead, which in Spring Boot 4 also stops the propagation and
the `[traceId-spanId]` prefix of the text format.

A stack trace appears once, where the failure leaves the application: a 502 in the API, a skipped
item or a failed job in a batch, a Kafka publish or consume, a scheduler run. A business refusal
raised by a use case (422, 404) is a single WARN line without stack. A CSV import rejected for its
shape (by `PortfolioCsvReader`, before any use case runs) leaves no log line.
A failed batch job is one ERROR line without stack;
the stack is Spring Batch's own step failure line just above it. An asynchronous Kafka send failure
is logged by Spring Kafka's `LoggingProducerListener`, in its own wording.
