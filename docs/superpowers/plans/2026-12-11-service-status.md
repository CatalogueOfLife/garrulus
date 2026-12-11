# Service Status Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A register of the major services the indexer relies on. A service that fails 3 times in a row is held down for
a hold time, and requests to it fail fast. The dispatcher defers those tasks without an attempt. Admins see every
service on the Status page and can test one at once.

**Architecture:** An in-memory `ServiceRegister` in the indexer, keyed by URL authority, is the authority on state. Each
change of state is written to a new `service_status` table, which `web` reads and where it requests tests. `PoliteHttp`,
`StreamingGet` and the three local clients take a `Permit` per request: it fails fast while the service is held down,
and records the outcome afterwards. `TaskDispatcher` turns a `ServiceDown` into a deferral to the service's next try. A
poller on its own scheduler thread runs "Test now" requests.

**Tech Stack:** Java 25, Spring Boot 4.1, MyBatis, Flyway (Postgres 19), WireMock, Testcontainers; React + Mantine,
Vitest + MSW.

**Spec:** `docs/superpowers/specs/2026-12-11-service-status-design.md`

## Global Constraints

- **Migration:** a new `V23__service_status.sql` in `store/src/main/resources/db/migration/`. Never edit an earlier one.
- **Properties (env):**
  - `garrulus.services.hold` (`GARRULUS_SERVICES_HOLD`, `10m`)
  - `garrulus.services.failures` (`GARRULUS_SERVICES_FAILURES`, `3`)
  - `garrulus.services.fail-fast` (`GARRULUS_SERVICES_FAIL_FAST`, `true`)
  - `garrulus.services.test-poll` (`GARRULUS_SERVICES_TEST_POLL`, `5s`)
  - per service: `garrulus.services.<id lower case, _ as ->.hold`, e.g. `GARRULUS_SERVICES_EUROPEPMC_HOLD=30m`; an
    unknown id is a WARN at start.
- **A service failure** means one of these, after PoliteHttp's own retries:
  - a 5xx;
  - a connection failure before the status line;
  - an unknown host, but only for hosts in `HarvestOutage.API_HOSTS`.

  Everything else is no failure: 4xx (429 included), a passed deadline, a stream broken after the status line, a body
  over the cap, a refused host, robots or opt-out.
- **Success** is any answer below 500, 429 included. It resets the failure count.
- **A passive test after the hold:** one request at a time; the others fail fast meanwhile.
- **Dispatcher:** for `ServiceDown`, `run_after` = `nextTry` + a random 0–60 s. No attempt is used.
- **Journal sites are never in the register,** nor Pensoft's `{slug}.pensoft.net` template.
- **"Test now"** runs on its own single scheduler thread (not the task queue, not `taskScheduler`), with a 30 s deadline
  and the host's spacing kept.
- **Messages are redacted** (`PoliteHttp.redact`) and at most 500 characters.
- **Docs in the same commit as config:** each new `application.yml` variable gets a README "Configuration" row in the same
  commit, or `ConfigurationDocTest` fails.
- **Colours** come from `frontend/src/styles/tokens.css` only.
- **Commits** go on main. They never mention Claude.
- **Build in the sandbox:**
  - `mvn -o`, and build with `-am` (the `store` jar in `~/.m2` is stale);
  - `JAVA_TOOL_OPTIONS="$JAVA_TOOL_OPTIONS -Djava.io.tmpdir=$TMPDIR"`;
  - Mockito-based tests cannot run in the sandbox, so new tests use fakes, not Mockito.

## Review Focus

1. **A redirect from a service host to another host that then fails** must not mark the service down. The test goes in
   Task 4.
2. **A restart during an outage** keeps the hold: the service is not tried again at once. The test goes in Task 3.
3. **A slow PDF on GROBID or a Zenodo file past the PDF deadline** is no failure, even while a passive test is running.
   The tests go in Tasks 4 and 6.
4. **Concurrent requests after the hold:** exactly one goes out, and the rest fail fast. The test goes in Task 2.
5. **"Test now" for a service the running indexer no longer has** (`in_register` false) answers 404 and queues nothing.
   The test goes in Task 8.

---

### Task 1: The `service_status` table and its mapper

**Files:**
- Create: `store/src/main/resources/db/migration/V23__service_status.sql`
- Create: `store/src/main/java/org/catalogueoflife/garrulus/store/service/ServiceStatusRow.java`
- Create: `store/src/main/java/org/catalogueoflife/garrulus/store/service/ServiceStatusMapper.java`
- Create: `store/src/main/resources/org/catalogueoflife/garrulus/store/service/ServiceStatusMapper.xml`
- Test: `store/src/test/java/org/catalogueoflife/garrulus/store/service/ServiceStatusMapperIT.java` (pattern: `store/.../crawl/CrawlHostMapperIT.java`)

**Interfaces:**
- Produces:
  - `record ServiceStatusRow(String id, String name, String url, String state, @Nullable Instant since, @Nullable Instant lastOkAt, @Nullable Instant lastFailureAt, @Nullable String lastError, @Nullable Instant nextTry, int holdSeconds, @Nullable Instant testRequestedAt, @Nullable Instant testedAt, @Nullable String testResult, boolean inRegister)`
  - `ServiceStatusMapper` methods:
    - `void register(@Param("id") String id, @Param("name") String name, @Param("url") String url, @Param("holdSeconds") int holdSeconds)`: upsert, `in_register` true, state `UNKNOWN` on insert only.
    - `int unregisterOthers(@Param("ids") List<String> ids)`: `in_register = false` where id is not in the list.
    - `List<ServiceStatusRow> all()`
    - `@Nullable ServiceStatusRow get(@Param("id") String id)`
    - `void transition(@Param("id") String id, @Param("state") String state, @Param("since") Instant since, @Param("lastFailureAt") @Nullable Instant lastFailureAt, @Param("lastError") @Nullable String lastError, @Param("nextTry") @Nullable Instant nextTry)`
    - `void touchOk(@Param("id") String id, @Param("at") Instant at)`
    - `int requestTest(@Param("id") String id)`: sets `test_requested_at = now()` where `in_register`; returns the rows changed.
    - `List<String> testsRequested()`
    - `void testDone(@Param("id") String id, @Param("at") Instant at, @Param("result") String result)`: clears `test_requested_at`.

- [ ] **Step 1: Write the failing IT** `ServiceStatusMapperIT` with these tests:
  - `registerInsertsUnknownAndKeepsStateOnRepeat`: register, `transition(DOWN)`, register again → state still `DOWN`.
  - `unregisterOthersFlagsMissingIds`
  - `requestTestOnlyForRegistered`: `requestTest` on an unregistered id returns 0.
  - `testDoneClearsTheRequest`: `testsRequested()` is empty afterwards; `testResult` is stored.
- [ ] **Step 2: Run it and see it fail**
  Run: `mvn -o -B -pl store -am verify -Dit.test=ServiceStatusMapperIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false`
  Expected: FAIL (mapper missing).
- [ ] **Step 3: Write V23**
  - `create table service_status` with the columns of the spec's "Stored state" table:
    - `state` text not null default `'UNKNOWN'`, with a check on `UP`/`DOWN`/`UNKNOWN`;
    - `hold_seconds` int not null;
    - `in_register` boolean not null default true.
  - In the same file: `alter table http_stats add column fail_fast bigint not null default 0` (used in Task 7).
  - Then the mapper and its XML.
- [ ] **Step 4: Run the IT again; it passes.**
- [ ] **Step 5: Commit** `feat(store): service_status table (V23)`

### Task 2: Register, catalog and state machine (indexer, no I/O)

**Files:**
- Create: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/service/Service.java`
- Create: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/service/ServiceCatalog.java`
- Create: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/service/ServiceRegister.java`
- Create: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/service/Permit.java`
- Create: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/service/ServiceDown.java`
- Create: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/service/ServiceListener.java`
- Modify: `indexer/src/main/resources/application.yml` (a `services:` block under `garrulus`, the four properties of Global Constraints)
- Modify: `README.md` ("Configuration", indexer table: the four rows; "Not in application.yml": the per-service hold with the Europe PMC example)
- Test: `indexer/src/test/java/org/catalogueoflife/garrulus/indexer/service/ServiceRegisterTest.java`
- Test: `indexer/src/test/java/org/catalogueoflife/garrulus/indexer/service/ServiceCatalogTest.java`

**Interfaces:**
- Produces:
  - `record Service(String id, String name, URI baseUrl, Set<String> authorities, URI testUrl, Duration hold, boolean unknownHostIsOutage)`
    - `authorities` are `scheme://host:port`, lower case, with the default port filled in.
    - `unknownHostIsOutage` = a host of the service is in `HarvestOutage.API_HOSTS`.
  - `ServiceCatalog.build(Environment env): List<Service>`
    - The spec's table, in that order; a service whose property is blank is left out.
    - `CLB_MATCH` only with `garrulus.clb.match-base-url`.
    - `SPRINGER` only with `SPRINGER_API_KEY`; `CINII` only with `CINII_APPID`; `ELSEVIER`/`WILEY` only with `garrulus.content.institutional.enabled`.
    - `GNFINDER` only when `FinderConfig` builds the finder in process (`garrulus.finder.url` blank and a dictionary set), at `garrulus.finder.gnfinder-url`, blank = `http://localhost:8778`.
    - `FINDER` (`garrulus.finder.url`); `GROBID` (`garrulus.content.pdf.grobid-url`); `GROBID_INSTITUTIONAL` (`garrulus.content.institutional.grobid-url`, only when its authority differs from `GROBID`'s); `LIBRETRANSLATE` (`garrulus.translation.url`).
    - An authority already held by an earlier service: skipped, with a WARN.
    - Holds: `garrulus.services.hold`, overridden through `Binder.get(env).bind("garrulus.services", Bindable.mapOf(String.class, String.class))` keys `<id>.hold` (as `HarvestConfig.intervals` does). An unknown id is a WARN.
  - `interface ServiceListener { void changed(ServiceState s); void ok(String id, Instant at); }`
  - `record ServiceState(String id, String state, Instant since, @Nullable Instant lastFailureAt, @Nullable String lastError, @Nullable Instant nextTry)`
  - `ServiceRegister`:
    - `ServiceRegister(List<Service> services, int failures, boolean failFast, Clock clock, ServiceListener listener)`
    - `static final ServiceRegister NONE`: empty, every permit a no-op.
    - `@Nullable Service serviceFor(URI uri)`, `@Nullable Service byId(String id)`, `List<Service> services()`
    - `Permit acquire(URI uri)`: a no-op permit for an authority outside the register; throws `ServiceDown`.
    - `Permit acquire(String id)`: a no-op permit for an id outside the register.
    - `void restore(String id, Instant since, Instant nextTry, @Nullable String lastError)`: `DOWN` from storage, used in Task 3.
    - `void tested(String id, boolean up, String message)`: a manual test; up → `UP` at once, down → `DOWN` with a new hold, no threshold.
  - `final class Permit implements AutoCloseable` with `void ok()`, `void failed(String message)`, `void unknownHost(String message)`, and `close()`.
    - Only the first outcome counts.
    - `unknownHost` counts as a failure only if `unknownHostIsOutage`.
    - A permit that was the passive test and is closed without an outcome (an interrupt) → `DOWN` with a new hold.
  - `final class ServiceDown extends HttpProblem`: status 0, retryable, `String serviceId()`, `Instant nextTry()`. Message: `"<name> is down since <since>, next try <nextTry>: <url>"`.

- [ ] **Step 1: Write `ServiceRegisterTest`** (fake `Clock`, a recording listener):
  - `threeFailuresInARowMarkDown`: after 3 `failed`, `acquire` throws `ServiceDown` with `nextTry` = now + 10m.
  - `aSuccessResetsTheCount`: failed, failed, ok, failed → still `UP`.
  - `failFastWithinTheHoldWithoutTouchingTheNetwork`: `acquire` throws; the listener gets nothing new.
  - `afterTheHoldOneRequestIsTheTest`: the first `acquire` gets a permit; a second concurrent `acquire` throws `ServiceDown`; `ok()` → `UP`.
  - `aFailedTestStartsANewHold`, and `aTestClosedWithoutOutcomeStartsANewHold`.
  - `concurrentAcquireAfterHoldLetsExactlyOneThrough`: 16 threads; one permit, 15 `ServiceDown` (Review Focus 4).
  - `unknownHostCountsOnlyForApiHosts`
  - `failFastOffRecordsButNeverThrows`
  - `perServiceHold`: a 30m hold for `EUROPEPMC` gives `nextTry` = now + 30m.
  - `outsideTheRegisterIsANoOp`
- [ ] **Step 2: Write `ServiceCatalogTest`** with a `MockEnvironment` (Spring's, not Mockito):
  - `defaultsGiveTheExternalServices`: `CROSSREF`, `EUROPEPMC` and `CLB` are present; `CLB_MATCH`, `GROBID` and `SPRINGER` are absent.
  - `europepmcHoldOverride`: `garrulus.services.europepmc.hold=30m` → 30m.
  - `sharedAuthorityKeepsTheFirst`: Plazi's two base URLs are one `PLAZI`, and a `GROBID_INSTITUTIONAL` equal to `GROBID` is skipped.
  - `unknownOverrideIsIgnored`
  - `europepmcHostIsAnApiHost`
- [ ] **Step 3: Run both; they fail**
  Run: `mvn -o -B -pl indexer -am test -Dtest='ServiceRegisterTest,ServiceCatalogTest' -Dsurefire.failIfNoSpecifiedTests=false`
- [ ] **Step 4: Implement the classes above**
  - Per service: a small state object under one lock, holding state, failure count, since, nextTry and the test flag.
  - Listener calls run outside the lock.
  - `ok` notifies the listener's `ok` at most once a minute per service.
  - The test URL per service is the spec's table, with `<base>` joined to the path.
- [ ] **Step 5: Add the yml block and the README rows**
  Run: `mvn -o -B -pl store -am test -Dtest=ConfigurationDocTest -Dsurefire.failIfNoSpecifiedTests=false`. It passes.
- [ ] **Step 6: Run Step 3 again; it passes.**
- [ ] **Step 7: Commit** `feat(indexer): service register with fail fast and passive recovery`

### Task 3: Wiring, persistence and restore at start

**Files:**
- Create: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/service/ServiceConfig.java`: the `ServiceRegister` bean and the `ServiceStatusWriter` bean.
- Create: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/service/ServiceStatusWriter.java`: implements `ServiceListener`.
- Test: `indexer/src/test/java/org/catalogueoflife/garrulus/indexer/service/ServiceStatusWriterIT.java`

**Interfaces:**
- Consumes: `ServiceStatusMapper` (Task 1); `ServiceRegister`, `ServiceCatalog` and `ServiceListener` (Task 2).
- Produces:
  - The `ServiceRegister` bean. At start it is built as follows:
    - `register` for each service;
    - `unregisterOthers`;
    - then `restore` for each row that is `DOWN` with `next_try` in the future.
  - `ServiceStatusWriter`:
    - `changed` → `transition`;
    - `ok` → `touchOk`;
    - a failing write is a WARN, never thrown.

- [ ] **Step 1: Write `ServiceStatusWriterIT`** (Testcontainers, the pattern of the other indexer ITs):
  - `aTransitionIsStored`
  - `aRestartKeepsTheHold`: a row `DOWN` with `next_try` in 5 minutes; build a register from the config → `acquire` throws `ServiceDown` (Review Focus 2).
  - `aPastHoldIsNotRestored`
  - `aRemovedServiceIsUnregistered`
  - `aFailingWriteIsSwallowed`: a writer over a mapper whose `transition` throws.
- [ ] **Step 2: Run it; it fails.** `mvn -o -B -pl indexer -am verify -Dit.test=ServiceStatusWriterIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false`
- [ ] **Step 3: Implement `ServiceConfig`** (with `failures`, `fail-fast`, the clock bean) **and `ServiceStatusWriter`.**
- [ ] **Step 4: Run it again; it passes.**
- [ ] **Step 5: Commit** `feat(indexer): service states stored and restored at start`

### Task 4: PoliteHttp and StreamingGet take permits

**Files:**
- Modify: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/http/PoliteHttp.java`
  - A new last constructor parameter `ServiceRegister services`; the existing constructors pass `ServiceRegister.NONE`.
  - `get(...)` (the private one, about line 376), `getOnce(...)` and `follow(...)` change.
- Modify: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/http/StreamingGet.java`
- Modify: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/HarvestConfig.java:70`: pass the register bean.
- Modify: the five `StreamingGet.open` callers (`SnapshotClient`, `BuildDictionaryHandler`, `IssnlRefreshHandler`, `PkpBeaconDiscovery`, `ColReferencesDiscovery`): pass the register.
- Test: `indexer/src/test/java/org/catalogueoflife/garrulus/indexer/http/PoliteHttpServicesTest.java` (WireMock, as `PoliteHttpTest`)
- Test: `indexer/src/test/java/org/catalogueoflife/garrulus/indexer/http/StreamingGetTest.java` (add cases)

**Interfaces:**
- Consumes: `ServiceRegister.acquire(URI)`, `Permit`, `ServiceDown` (Task 2).
- Produces:
  - `PoliteHttp.services(): ServiceRegister`
  - `StreamingGet.open(URI uri, Duration connectTimeout, Duration readTimeout, ServiceRegister services)`

- [ ] **Step 1: Write `PoliteHttpServicesTest`**, with a register of one service on the WireMock authority and failures = 3:
  - `aServiceAnswering503IsHeldDownAndTheNextRequestNeverArrives`: 3 requests end in `HttpProblem`. The fourth throws `ServiceDown`, and WireMock counts no request for it.
  - `a404Or400KeepsItUp`
  - `a429AfterRetriesIsNoFailure`
  - `aPassedDeadlineIsNoFailure`: a delayed body, `get(..., deadline)`.
  - `aBodyOverTheCapIsNoFailure`
  - `aRedirectToAnotherHostThatFailsMarksNothing`: the service answers 302 to a second WireMock server, which answers 503 (Review Focus 1).
  - `aHostOutsideTheRegisterIsNeverMarked`
  - `getOnceTakesPartToo`
- [ ] **Step 2: Add to `StreamingGetTest`:** `aStreamingServiceAnswering500CountsAFailure`, `aStreamingServiceDownFailsFast`.
- [ ] **Step 2b: Add to the `ClbClient` test with WireMock** (the class under `indexer/src/test/.../match/`): `aFailingMatchCallWhoseProbeSucceedsLeavesClbUp`. Three names, each failing with 500 while the `Animalia` probe answers 200, are each placed `NONE`, and `CLB` stays `UP`.
- [ ] **Step 3: Run them; they fail.** `mvn -o -B -pl indexer -am test -Dtest='PoliteHttpServicesTest,StreamingGetTest' -Dsurefire.failIfNoSpecifiedTests=false`
- [ ] **Step 4: Implement**
  - **Acquire:** in `get` and `getOnce`, `services.acquire(uri)` for the start URL, before any spacing wait. Wrap the loop in try/finally to close the permit.
  - **Two holders:** `follow` gets an `AtomicBoolean headed`, set inside the body-handler lambda when the response head arrives. It also gets an `AtomicReference<URI> lastHop`, set before each send.
  - **Outcomes:**
    - a returned answer → `ok()`;
    - an `HttpProblem` whose status is ≥ 500 and whose last hop has the start authority → `failed`;
    - status 429 or 400–499 → `ok()`;
    - status 0 with `headed` false, on the start authority, not past the deadline: `unknownHost` for an unknown host, else `failed`;
    - anything else → no outcome.
  - **StreamingGet:** acquire; a status below 500 → `ok`, 500 and above → `failed`; an IOException before the head → `failed` or `unknownHost`.
- [ ] **Step 5: Run them again; they pass.** Then run the whole http package: `-Dtest='org.catalogueoflife.garrulus.indexer.http.*Test'`.
- [ ] **Step 6: Commit** `feat(indexer): outbound requests to a held-down service fail fast`

### Task 5: The dispatcher defers `ServiceDown`

**Files:**
- Modify: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/task/TaskDispatcher.java:243-258` (`run`), and add `serviceDownCause`.
- Test: `indexer/src/test/java/org/catalogueoflife/garrulus/indexer/task/TaskDispatcherServiceDownIT.java` (pattern: `TaskDispatcherIT`)

**Interfaces:**
- Consumes: `ServiceDown.serviceId()`, `ServiceDown.nextTry()` (Task 2).
- Produces: `public static @Nullable ServiceDown serviceDownCause(Throwable e)`.

- [ ] **Step 1: Write the IT**
  - `aHandlerThrowingServiceDownIsDeferredWithoutAnAttempt`: a test handler throws `ServiceDown(nextTry = now + 10m)`. The task is QUEUED with attempts unchanged and `run_after` between nextTry and nextTry + 60 s.
  - `serviceDownWrappedInAnOutageUsesTheServicesNextTry`: `new ServiceOutageException("x", now + 30m, serviceDown)` → `run_after` comes from `nextTry`, not now + 30m.
  - `aHandlerWithoutOutageHandlingNeverGoesDeadDuringAHold`: one handler throws `ServiceDown` six times (more than the default 5 attempts); the task is never DEAD.
- [ ] **Step 2: Run it; it fails.** `mvn -o -B -pl indexer -am verify -Dit.test=TaskDispatcherServiceDownIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false`
- [ ] **Step 3: Implement**
  - Check `serviceDownCause` before `budgetCause` and `outageCause`. Defer with `defer(task, serviceId, nextTry.plusMillis(random 0..60000))`.
  - Use `ThreadLocalRandom`. The IT only checks the range.
- [ ] **Step 4: Run it again; it passes.** Also run `TaskDispatcherIT`.
- [ ] **Step 5: Commit** `feat(indexer): tasks wait for a held-down service without using attempts`

### Task 6: Local services report too (GROBID, LibreTranslate, gnfinder, finder service)

**Files:**
- Modify: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/content/pdf/GrobidPdfClient.java`: a constructor with a `ServiceRegister`; the existing ones pass `NONE`.
- Modify: `PdfRoute.java:184`, `PdfPendingHandler.java:66`, `PdfRegrobidHandler.java:53`, `content/institutional/InstitutionalRoute.java:149`: pass the register bean.
- Modify: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/translate/LibreTranslateClient.java` and `TranslationConfig.java:16`
- Modify: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/finder/FindNamesHandler.java` (`guarded`, about line 264)
- Test: add cases to `GrobidPdfClientTest`, `LibreTranslateClientTest` and `FindNamesHandler`'s existing test, whichever exists. The handler test uses a stub finder, not Mockito.

**Interfaces:**
- Consumes: `ServiceRegister.acquire(URI)`, `acquire(String id)`, `Permit` (Task 2).

- [ ] **Step 1: Write the tests**
  - **GROBID:**
    - `grobidRefusingConnectionsIsHeldDown`: 3 version calls against a closed port, then `ServiceDown`.
    - `aPdfPastTheGrobidTimeoutIsNoFailure`: a read timeout in `processFulltext` → `ok()` (Review Focus 3).
    - `grobid503CountsAFailure`
  - **LibreTranslate:** `libreTranslateOutageCountsAFailure`.
  - **gnfinder:** `gnfinderUnavailableCountsAFailureAndDownFailsFast`: three `GnfinderUnavailableException`s in `guarded`, then the fourth call throws `ServiceDown` without calling the finder.
- [ ] **Step 2: Run them; they fail.**
- [ ] **Step 3: Implement**
  - **GROBID and LibreTranslate:** acquire on the base URI.
    - Their existing outage branches call `failed`.
    - Every HTTP answer below 500 calls `ok`.
    - A GROBID read timeout calls `ok`: GROBID took the PDF.
  - **`guarded`:** `acquire("FINDER")` when the finder is remote, else `acquire("GNFINDER")`.
    - `GnfinderUnavailableException`/`FinderUnavailableException` in the cause chain calls `failed`.
    - A normal return calls `ok`.
    - A `ServiceDown` thrown by `acquire` propagates as it is (the dispatcher defers it).
- [ ] **Step 4: Run the tests again; they pass.**
- [ ] **Step 5: Commit** `feat(indexer): GROBID, LibreTranslate and the finder report to the service register`

### Task 7: "Test now" poller and the fail-fast count in HTTP stats

**Files:**
- Create: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/service/ServiceTestPoller.java`
- Modify: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/SchedulerConfig.java`: a third single-thread scheduler `SERVICES = "serviceTestScheduler"`.
- Modify: `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/http/HttpStats.java`, `HttpStatsLogger.java`; `store/.../stats/HttpStatRow.java` (a new last field `long failFast`); `HttpStatsMapper.xml` (insert and sum `fail_fast`).
- Modify: `PoliteHttp`: count `stats.failedFast(key)` when `acquire` throws.
- Modify: `web/.../api/AdminStatusController.java` (`/api/admin/http` carries `failFast` per host); `frontend/src/api.ts`, and `frontend/src/pages/admin/AdminStatusPage.tsx` (a "Stopped" column in "Outbound HTTP").
- Test: `indexer/src/test/java/org/catalogueoflife/garrulus/indexer/service/ServiceTestPollerIT.java`, `HttpStatsTest` (add a case), `AdminStatusPage.test.tsx` (add a case).

**Interfaces:**
- Consumes: `ServiceStatusMapper.testsRequested/testDone` (Task 1); `ServiceRegister.byId`, `tested` (Task 2); `PoliteHttp.space(String host)` (existing).
- Produces:
  - `ServiceTestPoller.poll()`: `@Scheduled(fixedDelayString = "${garrulus.services.test-poll:5s}", scheduler = SchedulerConfig.SERVICES)`.
  - `HttpStats.failedFast(String key)`.

- [ ] **Step 1: Write `ServiceTestPollerIT`** (WireMock as the service, a real database):
  - `aRequestedTestOfAnUpServiceStoresItsResult`: `test_result` starts `up: HTTP 200 in`, `test_requested_at` is null, `tested_at` is set.
  - `aPassingTestEndsAHoldAtOnce`: register `DOWN` with `nextTry` in 10 minutes; a test answering 404 → `UP`.
  - `aFailingTestHoldsItDown`: 503 → `DOWN`, a new `nextTry`, and `test_result` starts `down: HTTP 503`.
  - `aRequestForAnIdNotInTheRegisterIsClearedWithAResult`: `test_result` is `not in the register`.
- [ ] **Step 2: Write the `HttpStatsTest` case** `failFastIsCountedPerHost`, and the frontend case "shows the Stopped count".
- [ ] **Step 3: Run them; they fail.**
- [ ] **Step 4: Implement the poller**
  - It uses its own `HttpClient`: redirects NEVER, connect timeout 10 s, request timeout 30 s. A local service is not a public host, so `PoliteHttp` would refuse it.
  - Call `politeHttp.space(host)` before each test.
  - Pass: an answer below 500 other than 429.
  - Result text: `up: HTTP <s> in <ms> ms` or `down: <reason>`, at most 500 characters.
  - Tests run one at a time.
  - Then the `fail_fast` counter, end to end.
- [ ] **Step 5: Run them again; they pass,** together with `HttpStatsMapperIT` if it exists, and `AdminStatusControllerIT`.
- [ ] **Step 6: Commit** `feat(indexer): Test now poller; fail-fast requests in the HTTP stats`

### Task 8: Admin endpoints in `web`

**Files:**
- Create: `web/src/main/java/org/catalogueoflife/garrulus/web/api/AdminServicesController.java`
- Test: `web/src/test/java/org/catalogueoflife/garrulus/web/api/AdminServicesControllerIT.java` (pattern: `AdminStatusControllerIT`)

**Interfaces:**
- Consumes: `ServiceStatusMapper.all`, `requestTest` (Task 1).
- Produces:
  - `GET /api/admin/services` → `[ServiceStatusRow]` as JSON, in camelCase field names as in the record. Sorted with `DOWN` first, then by name.
  - `POST /api/admin/services/{id}/test` → 202 `{"id"}`, or 404 when `requestTest` changed no row.

- [ ] **Step 1: Write the IT**
  - `listsDownFirst`
  - `testRequestIs202AndSetsTheRequest`
  - `unknownOrUnregisteredIdIs404` (Review Focus 5)
  - `withoutAdminTokenIs404LikeTheOtherAdminEndpoints`
  - `aSessionWriteNeedsXsrf`
- [ ] **Step 2: Run it; it fails.** `mvn -o -B -pl web -am verify -Dit.test=AdminServicesControllerIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false`
- [ ] **Step 3: Implement it** (the admin path rules already cover `/api/admin/**`).
- [ ] **Step 4: Run it again; it passes.**
- [ ] **Step 5: Commit** `feat(web): admin service status and Test now endpoints`

### Task 9: The "Services" section on the Status page

**Files:**
- Create: `frontend/src/pages/admin/ServicesSection.tsx`
- Modify: `frontend/src/pages/admin/AdminStatusPage.tsx` (render it first)
- Modify: `frontend/src/api.ts` (`adminServices()`, `testService(id)`, type `ServiceStatus`)
- Test: `frontend/src/pages/admin/ServicesSection.test.tsx` (MSW, pattern: `AdminStatusPage.test.tsx`)

**Interfaces:**
- Consumes: the Task 8 endpoints.

- [ ] **Step 1: Write the tests**
  - `lists down services first with their next try`
  - `Test now posts and shows waiting for the indexer until tested_at changes`
  - `a service no longer configured is greyed and has no button`
  - `shows the last test result under the row`
  - `unknown services read "not used yet"`
- [ ] **Step 2: Run them; they fail.** `cd frontend && npx vitest run src/pages/admin/ServicesSection.test.tsx`
- [ ] **Step 3: Implement**
  - Columns as in the spec sketch: Service, State, Since (with the duration while down), Last OK, Next try, Last error.
  - State is shown as a word; Down uses the brand red token.
  - Refetch every 30 s, and every 3 s while any row has `testRequestedAt`.
- [ ] **Step 4: Run them again; they pass.** Then `npm test` and `npm run build`.
- [ ] **Step 5: Commit** `feat(frontend): Services on the admin Status page`

### Task 10: Docs

**Files:**
- Modify: `README.md`, "Protocols", "What Garrulus honours": one line saying that a service found down (3 failures in a row) is not asked again for its hold (10 minutes by default).
- Modify: `frontend/src/pages/ProtocolsPage.tsx`: the same line in its "honours" list.
- Modify: `CLAUDE.md`
  - An indexer configuration bullet "Service status": the register, failures and holds, fail fast, the dispatcher deferral, "Test now", the four variables.
  - The admin endpoints under "Harvesting by hand and admin endpoints".
- Create: `docs/adr/0015-service-status.md`: the decision, approaches A/B/C, the calls made after the builder check.

- [ ] **Step 1: Write the docs.**
- [ ] **Step 2: Run the doc tests.** `mvn -o -B -pl store -am test -Dtest='ConfigurationDocTest,ProtocolsDocTest' -Dsurefire.failIfNoSpecifiedTests=false` and `cd frontend && npx vitest run src/pages/ProtocolsPage.test.tsx`. They pass.
- [ ] **Step 3: Run the full suite.**
  - `mvn -o -B verify`: only Mockito-agent errors are allowed in the sandbox. List them, and check that none is in a file this plan touched.
  - `cd frontend && npm test`
- [ ] **Step 4: Commit** `docs: service status (README, protocols page, CLAUDE.md, ADR-0015)`
