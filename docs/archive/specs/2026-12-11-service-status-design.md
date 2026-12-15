# Service status: fail fast on known outages, an overview for admins

Date: 2026-12-11. Status: approved approach (A), design for review.

## Why

On 2026-12-11 Europe PMC answered 503 for hours. Each of about 1,000 `HARVEST_EUROPEPMC` jobs spent about 30 seconds in
PoliteHttp's retries (three 503s, each waiting for `Retry-After`), then deferred itself by the outage delay (30 minutes).
A round of retries took longer than the delay, so retries were always due ahead of newer work. Six workers stayed busy
learning the same fact over and over. `VERIFY_ROUTE`, `HARVEST_OAI`, `PDF_STORE_SYNC` and `LINK_WORK` finished nothing
for hours.

Garrulus has no shared memory of "this service is down". About 25 handlers and clients each catch their own outage and
defer their own task. Admins have no overview of which major services are up.

## Goals

- One register of the major services Garrulus relies on. Each has a state, **up** or **down**, with since when, the last
  error and the next try.
- **Fail fast:** a request to a service known to be down fails at once, without network and without retries. The task
  waits for the service's next try without using an attempt, and an attempt costs milliseconds, not 30 seconds.
- **Passive recovery:** a service is down for a hold time (`garrulus.services.hold`, 10 minutes). After it, the first
  request is let through as the test. Success makes it up; failure starts a new hold. No requests are added.
- **A hold per service:** `garrulus.services.<id>.hold` (e.g. `GARRULUS_SERVICES_EUROPEPMC_HOLD=30m`).
- **"Test now"** per service on the admin Status page: one immediate test request, whatever the state and hold.
- **An overview for admins:** a "Services" section at the top of the Status page.

## Non-goals

- Journal sites, OAI repositories, feeds, Magtech and HTML sites. Their health is the route status (BROKEN, `last_error`)
  and the crawling policy. Pensoft's per-journal hosts (`{slug}.pensoft.net`, a template) are left out too.
- Active health checks. Nothing asks a service unless a task, or an admin's "Test now", needs it.
- Changing how handlers defer outages they find themselves (the first failures, before the service is marked down):
  they keep their own delays (outage delay 30 minutes, the finder's 30 minutes, ...). Only `ServiceDown`, the fail-fast
  error, is deferred by the dispatcher to the service's next try (see "Tasks during a hold").
- Mails or admin notices about a service being down. Possible later, using the stored state.

## Anti-goals

- A failure of one journal's site must never mark a service down. Only hosts in the register count.
- **One bad request must not mark a service down.** Some failures concern a single request, not the service:
  - a 4xx answer;
  - a body over the size cap;
  - a passed deadline (a large PDF);
  - a stream that breaks off midway;
  - a refused host, or a robots or opt-out refusal;
  - a single 500 to a heavy query or a bad name (CLB's name-at-fault rule).

  None of them may stop the service for everyone else.
- A 429 means Garrulus asked too much, not that the service is down. It never marks a service down; spacing,
  `Retry-After` and the OpenAlex budget handle it.
- The register must never stop a request to a service that is up. A bug that marks services down by mistake must be
  visible on the Status page, and fail-fast can be switched off (`garrulus.services.fail-fast`).

## Approaches

- **A. In the shared HTTP client (chosen).** PoliteHttp holds the register, keyed by host. It checks the register before
  a request and records the outcome after its retries. Clients that do not use PoliteHttp (gnfinder, GROBID,
  LibreTranslate, a finder service) report to the same register through a small hook. One place decides, and the
  existing deferral paths need no change.
- **B. A check in each handler.** Every handler asks "is X up?" before working. Rejected: about 25 places, each must know
  its services, and indirect calls (a client called by a client) are missed.
- **C. In the task queue.** Tasks are tagged with their services, and the dispatcher claims no task whose service is
  down. Rejected for now: every task type needs a service mapping, many tasks use several services, and it is the
  largest change. With A, a task of a down service costs milliseconds, so the queue drains quickly anyway.

Markus picked A, and passive recovery over active checks.

## Calls made after the builder check

- A service is down after 3 failures in a row (`garrulus.services.failures`), not after one. A failure needs a 502, 503
  or 504 or a connection failure (amended 2026-12-11, see "What counts as a service failure"). A deadline, a broken
  stream, a 4xx, a 429, a plain 500 or a refusal is no failure.
- An unknown host marks down only the hosts that count it as an outage today (`HarvestOutage.API_HOSTS`, now a flag in
  the register). Elsewhere it stays a configuration error.
- The dispatcher defers `ServiceDown` to the service's next try without using an attempt.

## Design

### The register

A Spring bean `ServiceRegister` (indexer, package `http` or a new `service`), built at start from the configuration.
Each service has an **id** (upper case, used in properties and the API), a **name** for people, one or more
**authorities** (scheme, host, port), a **test URL**, and a **hold**.

| Id | Name | Authority from | Test request (GET) |
|---|---|---|---|
| `OPENALEX` | OpenAlex | `garrulus.openalex.base-url` | `<base>/` |
| `OPENALEX_CONTENT` | OpenAlex content | `garrulus.openalex.content.base-url` | `<base>/` |
| `OPENALEX_SNAPSHOT` | OpenAlex snapshot | `garrulus.snapshot.base-url` | `<base>/data/works/manifest` |
| `CROSSREF` | Crossref | `garrulus.crossref.base-url` | `<base>/works?rows=0` |
| `EUROPEPMC` | Europe PMC | `garrulus.europepmc.base-url` | `<base>/rest/search?query=DOI:%2210.3897/zookeys.1%22&format=json&pageSize=1` |
| `PMC` | PubMed Central (AWS) | `garrulus.pmc.base-url` | `<base>/` |
| `DATACITE` | DataCite | `garrulus.datacite.base-url` | `<base>/heartbeat` |
| `ZENODO` | Zenodo | `garrulus.zenodo.base-url` | `<base>/api/records?size=1` |
| `JSTAGE` | J-STAGE | `garrulus.jstage.base-url` | `<base>/` |
| `CLB` | ChecklistBank | `garrulus.clb.base-url` | `<base>/dataset/3LXR` |
| `CLB_MATCH` | ChecklistBank matching (local) | `garrulus.clb.match-base-url`, only when set | `<base>/dataset` |
| `COL_DOWNLOAD` | COL downloads | `garrulus.finder.xr-zip-url` | the URL's root `/` |
| `DOAJ` | DOAJ | `garrulus.doaj.base-url` | `<base>/search/journals/issn%3A0000-0000` |
| `PLAZI` | Plazi | `garrulus.discovery.plazi.base-url`, `garrulus.links.plazi.base-url` | the host's root `/` |
| `ISSN` | ISSN International Centre | `garrulus.discovery.issnl.url` | the host's root `/` |
| `PKP_BEACON` | PKP Beacon (Harvard Dataverse) | `garrulus.discovery.pkp-beacon.url` | the host's root `/` |
| `WIKIDATA` | Wikidata | `garrulus.links.wikidata.base-url` | the host's root `/` |
| `IPNI` | IPNI | `garrulus.links.ipni.base-url` | `<base>/` |
| `BIODIVERSITY_PMC` | Biodiversity PMC | `garrulus.links.biodiversitypmc.base-url` | `<base>/` |
| `SPRINGER` | Springer Nature | `garrulus.content.topup.springer.base-url`, only with an API key | the host's root `/` |
| `SCIELO` | SciELO | `garrulus.content.topup.scielo.base-url` | `<base>/` |
| `CINII` | CiNii Research | `garrulus.content.topup.cinii.base-url`, only with an app id | `<base>/` |
| `ELSEVIER`, `WILEY` | Elsevier, Wiley (institutional) | their base URLs, only when the institutional route is on | the host's root `/` |
| `GNFINDER` | gnfinder (local) | `garrulus.finder.gnfinder-url`, default `http://localhost:8778` | `<base>/api/v1/ping` |
| `FINDER` | Finder service (local) | `garrulus.finder.url`, only when set | the service's health path |
| `GROBID` | GROBID (local) | `garrulus.content.pdf.grobid-url`, only when set | `<base>/api/isalive` |
| `GROBID_INSTITUTIONAL` | GROBID for Wiley (local) | `garrulus.content.institutional.grobid-url`, only when set and different from `GROBID` | `<base>/api/isalive` |
| `LIBRETRANSLATE` | LibreTranslate (local) | `garrulus.translation.url`, only when set | `<base>/languages` |

- **Exact test paths are the builder's call.** The rule that makes them simple: a test **passes** when the service
  gives any HTTP answer other than 502, 503, 504 and 429 (a plain 500 passes, amendment 2026-12-11). A 404 still proves
  the server is up. A 429 is neither a pass nor a failure (see "Test now"). A metered service (OpenAlex) is tested at a
  free path.
- **Shared hosts:** two properties on one authority are one service (Plazi's two base URLs). Two services never share an
  authority. If configuration makes two ids share one (a dev setup), the first in the table wins and the start log
  WARNs.
- **Missing services:** a service whose property is blank (`CLB_MATCH`, `GROBID`, ...) is not in the register.
- `HarvestOutage.API_HOSTS` (the hosts whose DNS failure is an outage) should come from the register instead of its
  own list. Builder's call whether in this change.

### States and transitions

States: `UP`, `DOWN`, and `UNKNOWN` (not contacted since it entered the register). While a request is let through as the
test after a hold, the service stays `DOWN` internally with a "test in flight" flag.

- **What counts as a service failure:** a request to a service authority ends, after PoliteHttp's own retries, in one
  of these:
  - a 502, 503 or 504 (503 after the throttle retries);
  - a connection failure: refused, reset, connect timeout, no answer within the client's read timeout before the status
    line;
  - an unknown host, only where an unknown host is an outage today (`HarvestOutage.API_HOSTS`, moved into the register as
    a per-service flag; local services never). Any other unknown host stays the non-retryable configuration error it is
    today, and marks nothing.

  Not failures, and they mark nothing: 4xx including 429, a passed deadline, a stream that breaks off after the status
  line, a body over the cap, refusals.

  **Amendment 2026-12-11 (final review):** a plain 500, and any 5xx other than 502, 503 and 504, is an answer (success),
  not a failure. CLB, Crossref or Wikidata answer a bad name or a heavy query with 500; counted as failures, three of
  them would hold a healthy service down, and as the passive test after a hold a single one would hold it again. A 502,
  503 or 504 (a gateway or the service saying it is down or busy) and a connection failure before the status line stay
  failures, everywhere outcomes are decided (PoliteHttp `get` and `getOnce`, `StreamingGet`, "Test now"). The hook
  clients keep their own rules: GROBID fails on a 503 of a conversion (a 500 or 204 there is a PDF it cannot read) and
  on 502/503/504 of its version; LibreTranslate on 502/503/504 (a 500 is still an outage for the task, but the service
  answered); a finder only on its unavailable exceptions. Only the first outcome of a call counts, so a 429 or a 500
  followed by 503s within one call counts as an answer.
- **Several failures in a row mark the service `DOWN`:** `garrulus.services.failures` (3) failures in a row, with no
  success in between, from any requests. A single bad request (CLB's failing match call, whose `Animalia` probe then
  succeeds) never gets there, since the probe's success resets the count. On `DOWN`: `since` = now, `next_try` = now +
  hold, `last_error` = the last message (redacted, at most 500 characters).
- **Success marks it `UP`:** any answer but 502, 503 and 504 that PoliteHttp returns, including 4xx, 429 and a plain
  500: the service answered.
  It resets the failure count.
- **Fail fast:** before a request (and before any wait for the host's spacing), PoliteHttp asks the register. If the
  service is `DOWN` and now < `next_try`, it throws `ServiceDown` (a retryable `HttpProblem` subclass, status 0) at once,
  with the message "<name> is down since <since>, next try <next_try>: <url>". `ServiceDown` carries the service id
  and `next_try`. Fail-fast calls are counted in `HttpStats`, so the "Outbound HTTP" table shows them.
- **Passive test after the hold:** the first request after `next_try` takes the "test in flight" flag and goes out.
  Other requests to the service keep failing fast until it ends. Success → `UP`; failure → `DOWN` with a new `next_try`.
  A test that ends in something that is no failure (a 4xx, a passed deadline, a broken stream) still releases the flag.
  An answer → `UP`; no answer (an interrupt, a deadline before the status line) → `DOWN` with a new hold.
- **Redirects:** the authority of the **start URL** decides fail-fast and receives the outcome. A redirect from a service
  to another host (DOI landing pages are not services) does not change the target host's state. Builder's call whether
  to also check each hop.
- **Streaming downloads** (`StreamingGet`: snapshot, XR zip, Beacon, ISSN-L) take part in the same way: a check before
  the request, and the outcome of connecting (status line). A stream that breaks off midway stays the retryable problem
  it is for its task today and counts as no service failure.
- **Clients outside PoliteHttp:**
  - `GrobidPdfClient`, `LibreTranslateClient` (indexer) and `GnfinderClient`, `RemoteNameFinder` (`finder-core`) get a
    small hook: check before a call, report ok or outage after it.
  - `finder-core` must not depend on the indexer, so it gets a tiny interface (e.g. `ServiceProbe` with `check`, `ok`,
    `failed`), null or no-op by default. The indexer wires in the register's implementation for the gnfinder and finder
    authorities.
  - What counts as an outage there is what those clients already treat as one (connection refused, 502/503/504,
    connect timeout; for GROBID also its `/api/version` failing).
- **Switch:** `garrulus.services.fail-fast` (`GARRULUS_SERVICES_FAIL_FAST`, true). With false, states are still recorded
  and shown, but no request is stopped.

### Tasks during a hold

- **The dispatcher defers `ServiceDown`.** `TaskDispatcher` treats `ServiceDown`, the exception or a cause of it, like
  `ServiceOutageException`: the task goes back to QUEUED without using an attempt, `run_after` = the service's
  `next_try` plus a random spread of up to a minute, so the tasks of a long outage do not all come due in the same
  second.
- **Why in the dispatcher:** about 30 handlers count a plain retryable `HttpProblem` as a failure today (5 attempts, then
  DEAD). Fail-fast would make them DEAD within minutes without one real request. In the dispatcher, no handler needs to
  change.
- **Handlers that catch outages themselves** (harvest pages, `LinkRunner`, `ClbClient`, ...) see `ServiceDown` as a
  retryable problem and defer by their own rule, as today. That is correct, just less precise about the time. They should
  rethrow `ServiceDown` rather than catch it where that is simple: a builder's call per handler, not required.
- `OpenAlexClient` keeps its 429 → `BudgetExhaustedException` path, since a 429 never marks OpenAlex down.

### Holds

- `garrulus.services.hold` (`GARRULUS_SERVICES_HOLD`, `10m`) for every service.
- `garrulus.services.<id lower case, underscores as dashes>.hold` overrides it, e.g. `garrulus.services.europepmc.hold`,
  env `GARRULUS_SERVICES_EUROPEPMC_HOLD`. Bound like `garrulus.http.min-interval.<host>` (text, parsed with
  `DurationStyle`).
- An unknown id in an override is a WARN at start, not an error.

### Stored state (V23)

Table `service_status`, one row per service id:

| Column | Meaning |
|---|---|
| `id` text PK | Service id |
| `name` text | Name for people |
| `url` text | Base URL (redacted, no keys) |
| `state` text | `UP`, `DOWN`, `UNKNOWN` |
| `since` timestamptz | Since when in this state |
| `last_ok_at` timestamptz | Last successful answer |
| `last_failure_at` timestamptz | Last failure |
| `last_error` text | Last failure message, at most 500 characters |
| `next_try` timestamptz | While down: when the next request is let through |
| `hold_seconds` int | The hold in force |
| `test_requested_at` timestamptz | Set by `web` for "Test now", cleared by the indexer |
| `tested_at` timestamptz | When the last manual test ran |
| `test_result` text | Its outcome: "up: HTTP 200 in 312 ms" or the error |
| `in_register` boolean | Whether the running indexer has it (a service removed from configuration stays as a row, shown greyed) |

- **In memory first.** The indexer keeps the state in memory, which is authoritative and fast. It writes a row on every
  transition at once, and `last_ok_at` at most once a minute per service, so a busy service is not one write per request.
  A failed write is a WARN; the in-memory state goes on.
- **At start,** the indexer upserts a row for every service in its register (name, url, hold, `in_register` true; false
  for rows not in it). It takes `DOWN` with `next_try` from the table, so a restart during an outage keeps the hold, and
  everything else starts `UNKNOWN`.
- `web` only reads the table, and writes `test_requested_at`.

### "Test now"

- `web`: `POST /api/admin/services/{id}/test` (admin token or admin session with XSRF, like the other admin writes) sets
  `test_requested_at = now()`. It answers 202, or 404 for an unknown id or a row with `in_register` false.
- `web`: `GET /api/admin/services` lists the rows (cheap, one table) for the Status page.
- **Indexer:** a poller on **its own single scheduler thread** (not the task queue, which can be blocked, and not the
  shared cron thread) reads rows with `test_requested_at` set every `garrulus.services.test-poll` (`5s`). For each it
  sends the service's test request once (`PoliteHttp.getOnce`: no retries, no fail-fast, the host's spacing kept, 30 s
  deadline), then applies the outcome as a normal request would:
  - a pass → `UP` (a hold ends at once);
  - a failure → `DOWN` with a new hold;
  - a 429 (amendment 2026-12-11) → neither: the state stays as it is, the result reads `throttled: HTTP 429`.

  Then it sets `tested_at` and `test_result` and clears `test_requested_at`. Tests of several services run one after
  another; a request for a service already being tested waits for the next poll.
- Without a running indexer the request just stays pending; the page shows "requested <time>, waiting for the indexer".

### Status page

A **"Services"** section at the top of `/admin/status`, read from `GET /api/admin/services` and refreshed every 30
seconds (and every 3 seconds while a test is pending):

```
Services
Service          State    Since           Last OK          Next try   Last error                      
Crossref         Up       07:02           07:41:10                                                    [Test now]
Europe PMC       Down     06:04 (1h 37m)  06:03:58         07:51      HTTP 503 after 3 retries: …     [Test now]
DataCite         —        not used yet                                                                [Test now]
GROBID (local)   Up       Dec 10                                                                      [Test now]
  last test 07:40: up, HTTP 200 in 312 ms
```

- Down rows come first, then the others by name.
- The state is a word, with the brand red only for Down (tokens in `tokens.css`).
- A greyed row means "no longer configured".

### Configuration and docs

- **New `application.yml` entries:** `GARRULUS_SERVICES_HOLD` (`10m`), `GARRULUS_SERVICES_FAILURES` (`3`),
  `GARRULUS_SERVICES_FAIL_FAST` (`true`), `GARRULUS_SERVICES_TEST_POLL` (`5s`). The README "Configuration" tables gain them (`ConfigurationDocTest`). The
  per-service holds go under "Not in application.yml" with one example.
- **README "Protocols"**, "What Garrulus honours": a line that a service it finds down is not asked again for its hold.
- **CLAUDE.md:** a paragraph in the indexer configuration, and the admin endpoints.
- **ADR:** an amendment to ADR-0004 (outages and keyless limits), or a new ADR 0015. Builder's call.

## Tests (the builder's plan, minimum)

- **Register state machine with a fake clock:** three failures in a row → down with hold; two failures and a success →
  up; a 4xx, a 429, a deadline or a broken stream → no failure; an unknown host of an API host → failure, of a local
  service → nothing; fail fast inside the hold; one test request
  after the hold while concurrent ones fail fast; success → up; per-service hold; unknown id override; fail-fast off.
- **PoliteHttp with WireMock:** a 503 service marks the service down after its retries; the next request throws
  `ServiceDown` without reaching WireMock; a 404 or a 400 keeps it up; a journal host (not in the register) is never
  marked; a redirect off a service host.
- **A handler path end to end:** `HARVEST_EUROPEPMC` jobs meet the outage until the service is down; the next job
  fails fast without a request and the dispatcher defers it to `next_try` without an attempt. A handler without outage
  handling (`OPENALEX_RECHECK`) does not use attempts during a hold.
- **CLB:** a failing match call whose `Animalia` probe succeeds marks nothing, and the name is placed `NONE` as today.
- **Store IT:** the mapper upsert and transitions; a restart keeps the hold.
- **web IT:** `GET /api/admin/services`, `POST …/test` (202, 404, admin only); OpenAPI is not needed (admin).
- **Indexer IT:** the test poller picks up a request, writes `tested_at` and `test_result`, ends a hold.
- **Frontend:** the Services section, its order, the "Test now" button and the pending state.

## Left to the builder

- The exact test path per service, within the rule above.
- The package and class names; whether `HarvestOutage.API_HOSTS` moves into the register now.
- Whether redirects check each hop.
- ADR amendment or new ADR.
