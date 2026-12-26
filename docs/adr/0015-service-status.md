# ADR-0015: Service status: fail fast on known outages

Date: 2026-12-11. Status: accepted.

## Context

Design: `docs/archive/specs/2026-12-11-service-status-design.md`. On 2026-12-11 Europe PMC answered 503 for hours.
Each of about 1,000 `HARVEST_EUROPEPMC` jobs spent about 30 seconds in `PoliteHttp`'s retries (three 503s, each waiting
for `Retry-After`) and then deferred itself by the outage delay (30 minutes). A round of retries took longer than the
delay, so the retries were always due ahead of newer work, and six workers learned the same fact over and over.
`VERIFY_ROUTE`, `HARVEST_OAI`, `PDF_STORE_SYNC` and `LINK_WORK` finished nothing for hours. Garrulus had no shared memory
of "this service is down": about 25 handlers and clients each caught their own outage and deferred their own task, and
admins had no overview of which major services were up. Configuration and behaviour are in `docs/services.md`
and are not repeated here. Migration **V23** (expand-only: `service_status`, `http_stats.fail_fast`); `web` and the
indexer deploy together with the dispatcher change (see Consequences).

## Decision

One register of the major services (the external APIs and download hosts, and the local gnfinder, finder service, GROBID
and LibreTranslate), each with a state `UP`, `DOWN` or `UNKNOWN`, since when, the last error and the next try. A service
that fails 3 times in a row is `DOWN` for a hold (10 minutes, per service overridable). Requests to it fail at once,
without network and without retries, and their tasks wait for the next try without using an attempt. After the hold the
first request is the test (passive recovery: no requests are added). Admins see the services at the top of the Status
page and can test one now. Journal sites, OAI repositories, feeds, Magtech, HTML sites and Pensoft's per-journal hosts are
not services: their health is the route status and the crawling policy.

### Approaches

- **A. In the shared HTTP client (chosen).** `PoliteHttp` asks the register before a request and reports the outcome after
  its retries, keyed by the start URL's authority. The clients outside it (gnfinder, a finder service, GROBID,
  LibreTranslate) report to the same register through the same `Permit`. One place decides, and the existing deferral paths
  need no change.
- **B. A check in each handler.** Every handler asks "is X up?" before working. Rejected: about 25 places, each must know
  its services, and indirect calls (a client called by a client) are missed.
- **C. In the task queue.** Tasks are tagged with their services and the dispatcher claims none whose service is down.
  Rejected: every task type needs a service mapping, many tasks use several services, and it is the largest change. With
  A a task of a down service costs milliseconds, so the queue drains quickly anyway.

Markus picked A, and passive recovery over active health checks.

### Why not mark down on the first failure, and what is no failure

One bad request must not stop a service for everyone. A failure is only a 502, 503 or 504 after the retries or a
connection failure before the status line. A 4xx, a 429 (Garrulus asked too much: spacing, `Retry-After` and the OpenAlex
budget handle it), a plain 500 or any other 5xx (CLB, Crossref and Wikidata answer a bad name or a heavy query with 500;
counted as failures, three would hold a healthy service down, and as the passive test after a hold a single one would hold
it again), a passed deadline (a large PDF), a stream broken after the status line, a body over the cap and a refusal are
no failure; every other answer is a success and resets the count. (Amended 2026-12-11 in the final review: the first
version counted every 5xx.) Three in a row, from any requests, are needed, so CLB's single
failing match call (whose `Animalia` probe then answers) never gets there. An unknown host marks a service down only where
that already counts as an outage (`HarvestOutage.API_HOSTS`, now a flag per service); elsewhere, and for local services, it
stays a configuration error. The register must never stop a request to a service that is up, so a bug that marks services
down is visible on the Status page and `garrulus.services.fail-fast` switches the refusals off.

## Calls made after the builder check

- **Three failures, not one** (`garrulus.services.failures`), see above.
- **The dispatcher defers `ServiceDown`.** About 30 handlers count a plain retryable `HttpProblem` as a failure (5 attempts,
  then DEAD); fail fast would make them DEAD within minutes without one real request. `TaskDispatcher` treats a
  `ServiceDown` (the exception or any cause, ahead of a wrapping outage or budget exception) like a
  `ServiceOutageException`: back to QUEUED, no attempt, at the service's `next_try` plus 0 to 60 s of random spread so
  the tasks of a long outage do not return in the same second. No handler had to change. Handlers that catch outages
  themselves keep their own delays (30 minutes), as do the failures before DOWN.
- **GNFINDER is registered exactly when `FinderConfig` builds the in-process pipeline** (`garrulus.finder.url` blank and a
  dictionary or dictionary directory set), so the page does not show a gnfinder nobody calls. ELSEVIER and WILEY only when
  the institutional route is on and lists the publisher; SPRINGER and CINII only with their key or app id;
  GROBID_INSTITUTIONAL not when it has GROBID's authority.
- **Hooks at the call sites instead of a `finder-core` probe.** The spec's `ServiceProbe` interface in `finder-core` is
  replaced by `FinderCalls`, used at the indexer's guarded call sites (`FindNamesHandler`, `SampleSourceHandler`): the same
  coverage without touching `finder-core`. A future finder caller outside these two must hook itself. A 500, a 4xx or a
  read timeout on one document counts as an answer (the existing semantics call them document faults), so a gnfinder that
  only times out stays UP and its tasks fail by attempts as before. `finder::info` calls are not reported (no request).
- **An answer other than 502, 503 and 504 from the start authority counts as success** (`Permit.failureStatus`) even
  when the exchange then fails (deadline, cap, a failing foreign hop of a redirect). Only the first outcome of a call
  counts. Cost: a service that answers headers but fails bodies stays UP. Only the start URL's
  authority takes part; a redirect to another host never changes that host's state.
- **A refused CLB match call is never probed.** `ClbClient.match` rethrows a failure with `ServiceDown` in its cause chain
  without the `Animalia` probe: a refused call says nothing about the name, and if the hold ended between the call and the
  probe, the probe's answer would place a good name NONE.
- **A failed or unanswered passive test logs one INFO line** (service, next try, reason), besides the WARN when a service
  first goes down and the INFO when it is up again.
- **During a passive test, other requests fail fast** with `next_try` = now + 1 minute, so the refused tasks do not
  re-claim at once; cost: tasks wait up to a minute longer after a recovery.
- **At start**, a stale `UP` or an ended hold is reset to `UNKNOWN`; only a `DOWN` row whose hold has not ended is restored.
- **A cached GROBID version fails fast too** (`checkNotHeld`: a read-only check, no permit) while GROBID is held down.
- **"Stopped" counts only `PoliteHttp.get`/`getOnce` refusals** (`http_stats.fail_fast`). `StreamingGet` and the local
  clients have no `HttpStats`; the column is per outbound host table and those are few. Cost: an undercount for the
  snapshot, XR zip and local services.
- **Test now has its own scheduler thread and HTTP client** (`garrulus.services.test-poll`, 5s), not the task queue (which
  can be blocked), the shared cron thread, or `PoliteHttp` (which refuses non-public hosts, and a local service is one).
  The host's spacing is kept. Its deadline covers the body, a test that throws is cleared with its error. A pass is any
  answer but 502, 503, 504 and 429; a 429 leaves the state as it is and clears the request with `throttled: HTTP 429`.
- The integration tests set `garrulus.services.test-poll=1h` so the application's poller does not race the poller IT.

## Consequences

- During an outage a task of the service costs milliseconds and waits without an attempt; the queue is no longer held up by
  the same fact being learned again. Recovery takes at most one hold plus the task's spread after the service is back, or
  one click on "Test now".
- **Deploy `PoliteHttp`'s fail fast and the dispatcher change together:** fail fast without the dispatcher's deferral would
  turn the refusals into failures of handlers that count a retryable problem as an attempt.
- Known limits: the Europe PMC 503 case is handled only after three failures; a service answering heads but failing bodies
  stays UP; a 429 (or a 500) then 503s within one call counts as an answer, since only the first outcome counts;
  `StreamingGet` and local clients are not in the "Stopped" counts; an interrupt during the host's spacing in a test
  clears the request (shutdown only; click again); a future finder caller must report to the register itself; a secret
  embedded in a URL path (not a query parameter) is not redacted in stored errors and messages.
- Not done, possible later with the stored state: mails or admin notices about a service being down, and active checks.

## Amendment 2026-12-25: waiting tasks stay away until the service is up

- **Why.** ChecklistBank's name matching was down for a day and a half (2026-12-23/24). Every waiting task came back after each
  10-minute hold to be refused again, 39,000 `MATCH_NAMES` tasks in the end: each claimed, read from the database, refused
  and written back, on the workers that content needed.
- **Decision.** A task that meets a held service is stored with the service's id (`task.waits_for`, V45). The first 20 of a hold
  come back right after it, as before: one of them is the test. The others are made due when the register no longer has the
  service DOWN, which the dispatcher asks every 10 s. It asks the state instead of listening for the transition, so tasks
  deferred before a restart are found too.
- **Not one task waits for ever.** Without a release a task comes back at a random time within 6 hours after the hold. That
  also keeps a trickle of tests coming when no scout asked the service (its names were cached meanwhile).
- **Not chosen.** Claiming no task of the type during the outage: 97,000 `MATCH_NAMES` tasks went through in 24 hours of
  it, their names were cached. A longer hold: the recovery would be seen later.
- Known limit: ChecklistBank is one service. When only its matching is down, another answer of it (the daily release check, or
  "Test now", which asks `/dataset/3LXR`) makes it UP and releases the tasks; after three failed matches they wait again.
- A restart after the hold has ended starts with the service UNKNOWN, so its tasks are released once and wait again when it
  is still down.

## Amendment 2026-12-26: journal sites are paused too

- **Why.** The register covers the configured services only. From 2026-12-25 every page and PDF of ZOBODAT ended in a 502 or no
  answer after 60 s. Each call was tried three times, so a content worker waited there almost all the time, and a site in
  trouble got the same request again and again.
- **Decision.** `PoliteHttp` leaves any other site alone that keeps failing (`SitePauses`, `garrulus.http.site-pause`,
  30 minutes): after 3 failed calls in a row, the first at least 5 minutes ago, nothing is sent; then one request tests the
  site, without retries. Failure and answer mean what they mean for a service, with two differences. A deadline that passes
  before the status line is a failure (a PDF download has one, and for a hanging site it is the usual end). An Anubis page
  says nothing, since the bot protection answers for a site that is down.
- **Not the register.** Its services are few, stored, shown one by one and waited for by id. Sites are thousands, come and go
  with the routes, and their callers already treat a retryable problem as an outage: a harvest page comes back after
  30 minutes, a PDF candidate is `DOWN`. So a pause lives in memory, throws `SitePaused` (a retryable `HttpProblem`, not a
  `ServiceDown`) and changes neither the dispatcher nor the database.
- **The 5 minutes** keep a hiccup of seconds, met by several workers at once, from stopping a large publisher for half an
  hour: the PDFs asked for meanwhile would all be `DOWN` until `PDF_PENDING` asks again.
- Known limits: a restart forgets the pauses; a site that answers some paths and never others is not paused; a site whose bodies
  stall after the status line is not either.
