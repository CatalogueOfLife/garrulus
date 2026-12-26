# Service status

The indexer's register of the services it relies on, fail fast and "Test now" (ADR-0015).

- `indexer` service status (2026-12-11, V23 `service_status`, ADR-0015; `indexer/.../service/`): an in-memory register
  (`ServiceRegister`, authoritative) of the major services the indexer relies on, from `ServiceCatalog` and the
  configuration: the external APIs and download hosts (OpenAlex, OpenAlex content and snapshot, Crossref, Europe PMC, PMC,
  DataCite, Zenodo, J-STAGE, CLB, the COL downloads, DOAJ, Plazi, ISSN, PKP Beacon, Wikidata, IPNI, Biodiversity PMC,
  SciELO) and, only when in use, `CLB_MATCH` (`garrulus.clb.match-base-url`), `SPRINGER` (with an API key), `CINII` (with an
  app id), `ELSEVIER`/`WILEY` (institutional route on and listing them), `GNFINDER` (finder built in process), `FINDER`,
  `GROBID`, `GROBID_INSTITUTIONAL` (not when it is GROBID's authority), `LIBRETRANSLATE` and `ELASTICSEARCH` (the work
  search's cluster: the first URL of `garrulus.search.es-urls`, test request `/_cluster/health`, registered whenever the property is set (the `application.yml` always sets it), hold
  30 s through `GARRULUS_SERVICES_ELASTICSEARCH_HOLD` (`garrulus.services.elasticsearch.hold`) instead of 10 minutes, since
  the search sync tries again on its next tick; only the indexer's `SearchSync` reports to it (the rebuild's catch-up too, which runs through `syncBatch`; the rebuild's own
  batch writes, finish and index administration do not, so a DOWN hold does not fail-fast them): a
  failure is a connection failure before the status line or a 502, 503 or 504 (`SearchOutcome`); a 429, a plain 500, a
  refused request and a bulk item error are answers, and a programming error says nothing). Journal sites, OAI
  repositories, feeds, Magtech, HTML sites and Pensoft's per-journal hosts are never in it; two services never share an
  authority (the first in the table keeps it, WARN). A journal site that keeps failing is paused by `PoliteHttp` itself, in
  memory and without a row here (`garrulus.http.site-pause`, `docs/harvest.md`).
  - A failure is a 502, 503 or 504 after PoliteHttp's retries (`Permit.failureStatus`; also in `getOnce`, `StreamingGet`
    and "Test now"), a connection failure before the status line, or an unknown host where that is an outage today
    (`HarvestOutage.API_HOSTS`, a flag per service; never for local ones). Not failures: any 4xx (429 included: Garrulus
    asked too much), a plain 500 or any other 5xx (CLB, Crossref, Wikidata answer a bad name or a heavy query with 500;
    decided 2026-12-11), a passed deadline, a stream broken after the status line, a body over the cap, a refusal (robots,
    opt-out, a failing redirect target on another host). Any other answer from the start URL's authority is a success
    (UP, count reset); only the first outcome of a call counts (a 429 or 500 followed by 503s within one call is a
    success). `GARRULUS_SERVICES_FAILURES` (`garrulus.services.failures`, 3) failures in a
    row, from any requests, mark a service DOWN for its hold: `GARRULUS_SERVICES_HOLD` (`garrulus.services.hold`, 10m), per
    service `garrulus.services.<id lower case, _ as ->.hold` (`GARRULUS_SERVICES_EUROPEPMC_HOLD=30m`; an unknown id or a
    bad value is a WARN). So CLB's one failing match call, whose `Animalia` probe then answers, never gets there; a match
    call the register refused (`ServiceDown` in the cause) is rethrown without a probe. A passive test that fails or gets
    no answer logs one INFO line (service, next try, reason).
  - Fail fast (`GARRULUS_SERVICES_FAIL_FAST`, `garrulus.services.fail-fast`, true; false keeps and shows the states but
    refuses nothing): `PoliteHttp.get`/`getOnce` and `StreamingGet` take a `Permit` before anything else, also before the
    host's spacing; a DOWN service before its `next_try` throws `ServiceDown` (retryable `HttpProblem`, status 0, "<name> is
    down since …, next try …"), nothing sent. After the hold the first request is the passive test and the others keep
    failing fast until it ends (a refusal then says come back in 1 minute): an answer makes the service UP, a failure or no
    answer a new hold. Clients outside PoliteHttp report through the same permit: `GrobidPdfClient` (also `checkNotHeld` for
    its cached version), `LibreTranslateClient`, and `FinderCalls` in `FindNamesHandler` and `SampleSourceHandler` for
    gnfinder or the finder service (a 500, a 4xx or a read timeout on one document counts as an answer, only an unavailable
    service is a failure, and a finder service's 429 is an answer whose task comes back after a minute; GROBID fails on a 503 of a conversion and 502/503/504 of its version, LibreTranslate on
    502/503/504, where a 500 is still an outage for the task). A redirect from a service to another host never changes
    that host's state.
  - Tasks: `TaskDispatcher` treats `ServiceDown` (the exception or a cause; it wins over a wrapping outage or budget
    exception) like a `ServiceOutageException`: the task is QUEUED again, no attempt used, with the service's id in
    `task.waits_for` (V45). The first 20 tasks of a hold come back at the service's `next_try` plus 0 to 60 s of random
    spread, one of them is the test; the others wait until the service is no longer DOWN: every 10 s
    (`GARRULUS_INDEXER_RELEASE_INTERVAL`) the dispatcher makes the tasks due whose service is up (at most 50,000 a run), also
    those deferred before a restart. At the latest they come back at a random time within 6 hours after the hold. On the Status
    page they count as waiting, not due. A task first enqueued more than 24 hours ago logs a WARN on each deferral. Handlers that
    catch outages themselves still defer by their own rule (30 minutes), as do the first failures before DOWN.
  - Storage: `service_status` (one row per id: name, redacted URL, state `UP`/`DOWN`/`UNKNOWN`, `since`, `last_ok_at`,
    `last_failure_at`, `last_error` (500 characters, secret parameters redacted), `next_try`, `hold_seconds`,
    `test_requested_at`, `tested_at`, `test_result`, `in_register`). Every transition is written at once, `last_ok_at` at
    most once a minute per service; a failed write is a WARN and the memory goes on. At start the indexer registers a row per
    service, flags the others `in_register` false (shown greyed) and restores a DOWN row whose hold has not ended; everything
    else starts UNKNOWN. V23 also adds `http_stats.fail_fast`.
  - "Test now": `ServiceTestPoller` (its own scheduler thread, `GARRULUS_SERVICES_TEST_POLL`, `garrulus.services.test-poll`,
    5s) reads the rows with `test_requested_at` and sends each service's test request once, with an `HttpClient` of its own
    (no retries, no fail fast, no redirects, 10 s to connect, 30 s for the whole exchange, the host's spacing kept; it may
    reach local hosts). A pass is any answer but 502, 503, 504 and 429: the service is UP at once (a hold ends); a
    failure (those three, or no answer) holds it DOWN anew; a 429 leaves the state as it is (`test_result` `throttled:
    HTTP 429`). Then `tested_at` and `test_result` are set and the request cleared; without a running indexer it stays
    pending (the page shows "Waiting for the indexer… (requested <time>)"; a last error on a row that is not down shows
    the time of that failure).
  - Finder helpers (`garrulus.finder.helpers`, ADR-0018) are not in the register: one that is away is no outage, the indexer
    finds the names itself. Its log says when a helper is used and when not.
  - Stats: a fail-fast refusal by `PoliteHttp.get`/`getOnce` is counted per host in `HttpStats` (`fail_fast`, `failFast` in
    `GET /api/admin/http`) and shown as the "Stopped" column of the admin Status page's "Outbound HTTP" table;
    `StreamingGet` and the local clients are not counted there.
