# Running Garrulus: configuration and tasks

Environment variables and properties of both apps, the task queue, harvesting by hand and the admin status endpoints. The full variable list with defaults is README "Configuration".

## Configuration

- Both apps: `GARRULUS_DB_URL` (default `jdbc:postgresql://localhost:5434/garrulus`), `GARRULUS_DB_USER` and
  `GARRULUS_DB_PASSWORD` (both default `garrulus`). `GARRULUS_FIRST_YEAR` (`garrulus.first-year`, 2000): the first
  publication year kept. In the indexer every harvest layer (OpenAlex snapshot, Crossref, OAI, Magtech, Europe PMC, BLR)
  skips older works, route backfills and the Crossref history start on 1 January of it, and a `BACKFILL` `fromYear`
  before it is raised to it (WARN); `web` serves it at `/api/info` for the About page. Set it once for both apps. `GARRULUS_BLOBS_DIR` (`./data/blobs`) is relative to the
  working directory, and `mvn -pl <app> spring-boot:run` runs in the module directory: give both apps the same
  absolute path, or `web` finds no blobs and serves no full text.
- `web`: `ADMIN_TOKEN` enables the admin endpoints (`/api/admin/tasks`, `/sources`, `/status`; send it in the
  `X-Admin-Token` header, no XSRF). `GARRULUS_ADMIN_ORCIDS` (comma-separated ORCID iDs, read at start) makes an ORCID
  sign-in of a listed iD an admin session, which the admin endpoints also accept (XSRF needed for writes; the list is
  re-checked per request; email sign-in never grants admin; ADR-0006, amendment M6b). With neither set, none of them is
  mapped (404). Admin notices the indexer writes (`admin_notice`: layer failing, still failing, recovered, OAI route
  restart cap) are mailed by `web` (`GARRULUS_ADMIN_MAIL_CRON`, `0 */5 * * * *`, `-` = off, ShedLock `admin-mail`): up
  to 20 per run, once each, to every verified address of an account whose ORCID iD is in the admin list; without such an
  address or `spring.mail.host` the outcome is `SUPPRESSED` and it is logged (notice id only). A notice claimed more than
  10 minutes ago (the job's lock time) without an outcome was lost by a run that died and is claimed again. A coverage
  check of a day older than the layer's latest notice writes no notice. Registrations (M6b Task 9):
  `GARRULUS_REGISTRATIONS_MAIL_CRON` (`0 */5 * * * *`, ShedLock `registration-mail`) mails the user once when a
  journal registered as a `CANDIDATE` becomes FOLLOWED (ACCEPTED) or EXCLUDED (DECLINED), never for withdrawn ones;
  `GARRULUS_REGISTRATIONS_ADMIN_NOTE_CRON` (`0 0 7 * * *` UTC) writes the admin notice `REGISTRATIONS_WAITING` (key
  `registrations:<date>`) when registrations identified as candidates since the last such note that was mailed (a `FAILED`
  or `SUPPRESSED` one does not count) still wait (count, up to
  20 lines with `<public URL>/admin/journals/<id>`; a typed address is marked and defanged, `hxxps://`, as are links in
  page titles). Account merges
  move registrations; `/api/me/export` includes them with their notes. `GARRULUS_WEB_ADDRESS` is the bind address
  (default `127.0.0.1`, loopback only like the indexer; `0.0.0.0` to serve other hosts).
- `indexer`: `GARRULUS_INDEXER_PORT` (8081), `GARRULUS_INDEXER_WORKERS` (8), `GARRULUS_INDEXER_DB_POOL` (24, the
  connection pool; keep it above the workers, each may hold one; `web` keeps Spring Boot's 10),
  `GARRULUS_INDEXER_TYPE_LIMITS` (`RESOLVE_CONTENT=10,LINK_WORK=4,BACKFILL_FILE=4,HARVEST_FEED=3,HARVEST_JSTAGE=2,HARVEST_HTML=2,DISCOVER_FEEDS=2,PDF_FETCH=4,PDF_READ=2,TOP_UP_ABSTRACT=2`: at most that many running tasks of a
  type, so slow network-bound tasks leave workers for the others; blank = no caps), `GARRULUS_INDEXER_TYPE_TIMEOUTS`
  (`RESOLVE_CONTENT=30m,PDF_FETCH=30m,PDF_READ=30m,TOP_UP_ABSTRACT=30m`: the longest run of a task of a type, see "A task that hangs"; blank = no limits), `GARRULUS_INDEXER_POLL_INTERVAL`,
  `GARRULUS_INDEXER_MAX_ATTEMPTS`, `GARRULUS_INDEXER_BACKOFF`, `GARRULUS_INDEXER_STALE_AFTER` (1h),
  `GARRULUS_INDEXER_REQUEUE_INTERVAL` (10m), `GARRULUS_INDEXER_HEARTBEAT_INTERVAL` (2m),
  `GARRULUS_INDEXER_SPREAD_TYPES` (`RESOLVE_CONTENT,PDF_FETCH`; blank = plain queue order) and `GARRULUS_INDEXER_SPREAD_SCAN`
  (2000): claims of those types take turns by publisher (the work's DOI prefix, else its journal) among the first 2000
  due tasks of the type, within each priority, a publisher's RUNNING tasks counting as turns taken; one publisher alone still gets
  every slot (`TaskQueue.claimSpread`, ADR-0012). A claim reads the head of the queue per task type (`task_claim_type_idx`, V38),
  so the backlog of a type at its cap costs the others nothing. `GARRULUS_HTTP_STATS_INTERVAL` (10m): one INFO line from
  `HttpStatsLogger` with requests, waits for the host's slot, answer times and retries per host and the time per content
  route and top-up since the last line, also stored in `http_stats` (V13, one row per host or step and period, kept 7
  days; a failed write is a WARN) for `GET /api/admin/http?hours=24` (1 to 168) and the admin Status page. The dispatcher's poll, heartbeat and requeue run on a scheduler thread of their own; the cron jobs share `GARRULUS_INDEXER_SCHEDULER_THREADS` (1), so a hung cron job cannot stop task claiming. A QUEUED task waits for its `run_after`: besides deferrals (outage, budget), `RESOLVE_CONTENT` of a work without full text plans rechecks 7, 30 and 90 days after `first_seen_at` (`recheck` 1 to 3), so QUEUED with nothing RUNNING is normal for an idle indexer; the admin Tasks page shows when a queued task runs ("due" or its time). Task delivery is
  at-least-once, so handlers must be idempotent. A finished task claims for the free workers at once; the poll
  (`GARRULUS_INDEXER_POLL_INTERVAL`, 2s) only picks up tasks enqueued by `web` or newly due. `task.started` is the start of the last attempt; `finished - started` is its run time.

### A task that hangs

The heartbeat keeps every running task fresh, also one that hangs, so `GARRULUS_INDEXER_STALE_AFTER` never finds it.

- **Content and PDF tasks are stopped after 30 minutes** (`GARRULUS_INDEXER_TYPE_TIMEOUTS`, checked at every heartbeat, so up to 2 minutes later).
  The indexer logs a WARN with the place where the task stood, interrupts it and counts the attempt as failed: it is tried
  again after the backoff, and is DEAD after `GARRULUS_INDEXER_MAX_ATTEMPTS`. Nothing the interrupted run saw is kept as an answer (a PDF
  candidate, a top-up or a landing page is asked again).
- Another type may be listed only if its handler lets an interrupt through in the same way. Harvests and imports rightly run for
  hours: they have no limit.
- **The admin Status page names every task that has run for more than an hour**, above its tabs, with its paper or journal; nothing is
  shown when there is none.
- **To see where the workers stand**, before a restart (they are virtual threads, which `jcmd <pid> Thread.print` leaves out):

  ```
  sudo -u col jcmd $(systemctl show -p MainPID --value col-garrulus-indexer) Thread.dump_to_file -overwrite /tmp/garrulus-vthreads.txt
  ```
- A restart of the indexer queues all running tasks again.

## web, finder-service and local runs

- `web` accounts and alerts (ADR-0006):
  - `GARRULUS_PUBLIC_URL` (`http://localhost:5173`, links in mails and feeds), `GARRULUS_MAIL_FROM`
    (`Garrulus <noreply@localhost>`), `spring.mail.*` (without `spring.mail.host` mails are logged as suppressed, with
    the user id), `GARRULUS_SIGNING_KEY` (signs unsubscribe links; blank = random per start, WARN),
    `GARRULUS_DIGEST_CRON` (`0 5 * * * *`, UTC, `-` = off), `GARRULUS_COOKIE_SECURE` (true behind HTTPS).
  - `ORCID_CLIENT_ID`, `ORCID_CLIENT_SECRET`, `ORCID_BASE_URL` (`https://orcid.org`; `https://sandbox.orcid.org` for a
    sandbox client): the ORCID button shows only with a client id.
  - `GARRULUS_HIT_WINDOW_DAYS` (90) sets the public feeds' window in `web` and the alert window in the `indexer`
    (`garrulus.hits.{window-days,future-days=7}`).
- `web` public API: `garrulus.web.cors-origins` (env `GARRULUS_WEB_CORS_ORIGINS`, comma-separated, default
  `https://www.catalogueoflife.org,https://dev.catalogueoflife.org,https://pnewspaper.catalogueoflife.org`) are the origins
  allowed to call `/api/taxa/**` from a browser (GET only; no other path sends CORS headers). The hand-written
  OpenAPI file `web/src/main/resources/static/api/openapi.yaml` is served at `/api/openapi.yaml`; add every new public
  GET under `/api` to it (`OpenApiCoverageTest` fails otherwise). The work lists, totals and facets
  come from Elasticsearch (`WorkSearch`), never from SQL; the SQL filter `SearchMapper.workMatches` stays for the follow
  matching and as the oracle `WorkSearchAgreementIT` holds the search to. Work lists sort by
  `work_list_date(publication_date, first_seen_at)` (V8: the publication date, never later than the UTC day the work was
  first seen; undated last), then id descending.
- `web` link previews: `GARRULUS_WEB_SPA_INDEX` (`garrulus.web.spa-index`, blank = off) names the deployed SPA
  `index.html`. With it, `/work/*`, `/name/*`, `/taxon/*`, `/source/*` and `/collection/*` answer that file with the page's own
  `<title>`, description, Open Graph tags, `og:url` and canonical link (`PagePreviewController`; an unknown id is the
  unchanged file with 404, so the SPA shows its "not found"). The file is read again when it changes. Apache proxies
  those five paths to `web` (`ProxyPassMatch` in the vhost); deploy `web` with the variable before the vhost change.
- `finder-service`: `FINDER_DICTIONARY` or `FINDER_DICTIONARY_DIR` (one is required), `GNFINDER_URL`, `FINDER_CONFIG` (a
  JSON file of pipeline overrides), `FINDER_SERVICE_PORT` (8095), `FINDER_SERVICE_ADDRESS` (default `127.0.0.1`; any address
  that is not loopback needs `FINDER_SERVICE_TOKEN`, else it does not start) and `FINDER_SERVICE_MAX_CALLS` (0 = no limit,
  else a 429 above it). `/v1/find` takes blocks of any length, as the finder does in process; `/v1/find/text` and
  `/v1/find/jats` answer 413 over 100,000 code points (`maxChunkCodePoints`). Invalid documents are a 400, another finder than
  the caller's `expect` names a 409, a missing token a 401.
- Both apps also read a local `.env` (git-ignored, see `.env.example`) from the working or the parent directory. In
  the indexer, `garrulus.dotenv` replaces that import list; the ITs use it to read no `.env` at all.
- Port clash (for example a CLB `WsMatchingServer` on 8080 or 8081): `SERVER_PORT=9080 mvn -pl web spring-boot:run`.

## Finder helpers on other machines

A laptop can take long documents off the indexer's finder (ADR-0018). It is meant for a finder rollout (`REPROCESS_NAMES` of
all works); the daily queue waits for other sites, not for the finder. Use only machines of our own: the whole text is
sent, also of articles whose text Garrulus may not keep.

1. On the laptop, build the finder service from the commit that is deployed (`mvn -B -DskipTests -pl finder-service -am package`)
   and start the pinned gnfinder (v1.5.0, see "gnfinder" in CLAUDE.md; Homebrew has an older one; it
   listens on all interfaces, so keep port 8778 closed to other hosts).
2. Copy the `dictionary-<xrKey>.bin` of the current release from the VM's `GARRULUS_DICTIONARY_DIR` into a folder there. After an XR
   switch copy the new one into the same folder; no restart is needed.
3. Start it on loopback, with the VM's `FINDER_CONFIG` file if it has one. Its heap has to hold two dictionaries while it
   changes from one to the next:

   ```
   FINDER_DICTIONARY_DIR=$HOME/garrulus/dictionaries FINDER_SERVICE_TOKEN=<a long random word> \
     java -Xmx4g -jar finder-service/target/garrulus-finder-service-0.1.0-SNAPSHOT.jar
   ```
4. Open the tunnel from the laptop; the port then exists on the VM's loopback only. `caffeinate -i` (macOS) keeps the laptop awake:

   ```
   caffeinate -i ssh -N -o ExitOnForwardFailure=yes -o ServerAliveInterval=15 -R 127.0.0.1:18095:127.0.0.1:8095 <VM>
   ```
5. In the indexer's environment set `GARRULUS_FINDER_HELPERS=http://127.0.0.1:18095=4` (at most 4 documents there at once; about
   the laptop's performance cores) and `GARRULUS_FINDER_TOKEN` to the same word, and restart it.

The indexer's log says `Finder helper ...: in use` at the first long document, or why it is not used: another version,
configHash or dictionary, another reading of the check text (another gnfinder or build), no connection. It then tries again
every 5 minutes. When the laptop sleeps or the tunnel closes, the indexer goes on alone; nothing has to be switched off.
`GARRULUS_FINDER_HELPER_MIN_CHARS` (20000) and `GARRULUS_FINDER_HELPER_TIMEOUT` (1m) say which documents go there and for how
long. More `GARRULUS_INDEXER_WORKERS` make more use of a helper, but all of them find names in process while it is away.

## Harvesting by hand and admin endpoints

All of these need `ADMIN_TOKEN` on `web` and the header `X-Admin-Token: $ADMIN_TOKEN` (or, in a browser, an admin
session: an ORCID sign-in of an iD in `GARRULUS_ADMIN_ORCIDS`). Use the local ports of a
manual run (`SERVER_PORT=18080`, `GARRULUS_INDEXER_PORT=18081`), never 8080/8081.

```
# seed the journal registry, then harvest by hand (the indexer must be running; the master switch can stay off)
curl -X POST localhost:18080/api/admin/tasks -H "X-Admin-Token: $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"type":"SEED_SOURCES","payload":{},"priority":"LIVE","dedupKey":"seed-sources:manual"}'
curl ... -d '{"type":"HARVEST_OPENALEX","payload":{"window":"LIVE"},"priority":"LIVE","dedupKey":"harvest:openalex:LIVE:manual"}'
curl ... -d '{"type":"HARVEST_CROSSREF","payload":{"date":"2026-11-14"},"priority":"LIVE","dedupKey":"harvest:crossref:manual"}'
```

- Task types: `SEED_SOURCES`, `ADD_SOURCE`, `MERGE_SOURCE` (see journal-admin.md, "Merging journals"), `ONBOARD_SOURCE`, `HARVEST_OPENALEX` (`window` LIVE or SWEEP),
  `HARVEST_CROSSREF` (`date`), `OPENALEX_RECHECK`, `RESOLVE_CONTENT` (PDF tasks, `PDF_FETCH` and `PDF_READ` for the history among them: see pdf-route.md), `TOP_UP_ABSTRACT` (content.md). Only onboarded FOLLOWED sources are harvested.
- Licence task types (content.md, "Licence values and pages"): `LICENCE_REINTERPRET` (`{"page":"<key>"}` or `{}`;
  queued by web after a licence page change, by the monthly page check and at the indexer's start once per build) →
  `LICENCE_APPLY` (`{"workIds":[…],"withhold":bool}`, REPROCESS, 500 works a task; also one work a task from a harvest that changed its
  licence, with the harvest's priority); `LICENCE_PAGE_READ`
  (`{"readId"}`, LIVE, an admin's read of a page); `LICENCE_PAGE_CHECK` (`{}`, monthly, key
  `licence-page-check:<yyyy-MM>`); the one-off admin `LICENCE_BACKFILL` (`{"afterId":0,"batch":100}`, BACKGROUND,
  only with Markus's go-ahead after the V34 deploy): asks Crossref for the licences of the works stored before licence
  values were kept, 100 DOIs a request (`/works?filter=doi:…&select=DOI,license`, polite pool), keeps their `CROSSREF`
  values, queues `LICENCE_APPLY` for the works whose licence they change and continues per batch (key
  `licence-backfill:<afterId>`); works without a DOI are skipped, other layers fill their values on their next harvest.
- Index task types (M3): `FIND_NAMES` (`workId`) → `MATCH_NAMES` (`workId`) → the work is `INDEXED`; `XR_CHECK` (`{}`),
  `REBUILD_STATS`, `CATEGORISE_SOURCES`, `REBUILD_COLLECTIONS` (`{}`, BACKGROUND, enqueued by `REBUILD_STATS` and the admin collections API: the members of DOMAIN collections and of rules, `docs/journal-registry.md`), `ZOBODAT_SERIES` (`{"cursor":null}` starts a run, BACKGROUND, weekly by `garrulus.zobodat.series-cron`; waits while `garrulus.zobodat.enabled` is off; the series index and series pages of zobodat.at, one series per task: journals, collection `zobodat`, routes, see `docs/journal-registry.md` "ZOBODAT series"), `EVALUATE_HITS` (`workId`; enqueued with the index of a work, in one transaction, and by `RESCORE_SALIENCE` for works with a new main subject, but not for a paper older than the alert window that no unpaused follow's `since_year` reaches (ADR-0006): writes `hit` rows for matching subscriptions once per subscription, work and kind; `NOTIFIED` is unused), `RESCORE_SALIENCE` (`{"afterId":0,"batch":500,"all":false}`: recomputes salience, main subject and the work's codes/taxgroups/has_acts from stored mentions and the current ubiquity, placements untouched, continues per batch at REPROCESS; targeted at works with a name whose ubiquity penalty moved by more than 0.05 since `name_ubiquity.scored_share`, `REBUILD_STATS` enqueues it when there is one; admin `{"all":true}` rescores everything, e.g. after changing salience properties), the one-off admin `CLEAN_TITLES` (`{"afterId":0,"batch":1000}`: runs `TitleText.clean`, which the harvest applies to every incoming title (entities decoded, markup stripped, whitespace collapsed), over the stored work titles in id order, continues per batch at REPROCESS, writes only changed titles; a named work whose document changes with its title gets `FIND_NAMES` at REPROCESS) and the admin-only `FIND_PENDING` (`{"limit":n}`, default 100), which enqueues
  `FIND_NAMES` for up to n `CONTENT_RESOLVED` works the finder never saw, highest work id first. The queue runs by
  priority (`LIVE`, `REPROCESS`, `BACKGROUND`, `BACKFILL`), then `run_after`, then id. `BACKFILL` (code 3, V29) is only the history: the snapshot backfill (`BACKFILL_FILE` and the content chains of its works), route backfills and the Crossref history (`RouteBackfill`), BLR in backfill mode and the content of any work of origin `BACKFILL`; every other background job (onboarding, route checks, feed discovery, sampling, discovery offers, identifier lookups, title translation) queues at `BACKGROUND` (code 2), so it never waits behind the history (2026-12-14, ADR-0007 amendment "History last"). A follow-up (`RESOLVE_CONTENT` → `FIND_NAMES` →
  `MATCH_NAMES`, `REBUILD_STATS` → `CATEGORISE_SOURCES`) inherits the priority and the `run_after` of its task, so it
  takes its parent's place in the queue: depth first, a work goes all the way to `INDEXED` before the peers queued
  after it start.
- Text levels (`work.text_level`, also `names_text_level`/`pending_text_level` of the live and pending index): `FULLTEXT`,
  `ABSTRACT_ONLY` (an abstract, no full text), `TITLE_ONLY` (the title alone; V9 split it from `ABSTRACT_ONLY` by the
  stored abstract columns, no fetch) or `NO_TEXT`, set by `RESOLVE_CONTENT` and never downgraded from `FULLTEXT`.
  Salience, body counts and the follow option "include papers without full text" treat `TITLE_ONLY` like `ABSTRACT_ONLY`;
  both are re-checked for content.

## Admin status endpoints

- `GET /api/admin/status`: task counts by type and state, work counts by state and text level, today's (UTC) `api_usage`
  rows, the last 20 harvest runs, source counts by tier, and (M5) `xrReleases` (key, alias, state, current, `keysTotal`,
  `keysLost`, `switchStarted`, `switchedAt`), `backfillRuns` (years, snapshot date, files total and done, records read and
  kept, works created) and `finderRollouts` (config hash, started, enqueued, baseline), each the newest 20, and
  `taskFlow` per task type: QUEUED `due` now by priority and `waiting` for a later `run_after` (re-checks, deferrals),
  `doneLastHour`, `doneLastDay`, `medianSeconds`/`p90Seconds` of the last hour's run times and `oldestDue` (the earliest
  `run_after` of a due task). The counts over whole tables (`tasks`, `works`, `taskFlow`, `pdf`) take a minute or two with
  millions of works, so no request waits for them (2026-12-27, `StatusCounts`): the answer has the last ones, taken at `asOf`,
  and when their count ended more than 60 s ago new ones are taken in the background, one count at a time. `counting` true
  says so: ask again for them. They are kept in memory: after a start of `web` these fields and `asOf` are null until the
  first count is done; after one that failed the last ones stay (the log has the error) and it is tried again a minute
  later at the earliest. `countMillis` has the time of each part (`tasks`, `works`, `queued`, `done`, `pdfStores`,
  `pdfBytes`, `pdfHosts`), also logged when they took over 10 s together. `fresh=true` waits for counts begun after it
  asked. The admin pages show one tab at a time (`?tab=` in the address; 2026-12-14): the Tasks page
  has "By type" (`tasks`, every count a link to the list), "Flow" (`taskFlow`, with an estimate of the time left per type:
  due tasks / `doneLastDay`, "stalled" when some are due and none was done in 24 hours), "Errors" and the task list (a DEAD
  task has a Requeue button); the admin menu counts the services that are down and the dead tasks; the Status page
  names the tasks that have run for over an hour (from `/api/admin/tasks?state=RUNNING`, every minute) and has Services (default), Harvest (runs, API usage, feed lead, sources by tier), Outbound HTTP (from `/api/admin/http`:
  hosts by wait plus answer time, then the content routes and top-ups with calls, hits and time), Index (works, XR
  releases, backfill runs, finder rollouts), PDFs and Licences (from `/api/admin/licence-pages` and `/api/admin/licences`).
  `/api/admin/status` is asked only by a tab that shows it, once for all of them and every five minutes at most, not on
  returning to the browser tab, and every five seconds only while the server counts; the tab says "As of" when the counts
  were taken, "counting again" while new ones are on their way, and its Refresh button waits for new figures.
  Only COUNT/GROUP BY queries, but they read whole tables or indexes, which grow with the backlog: `fresh=true` is for a
  button, not for polling.
- `GET /api/admin/search` (admin Status page, "Index" tab, `SearchIndexSection`): `{"alias","version","live":{name,docs (works),
  primaryBytes,totalBytes,created,cursor:{xid,seq},swappedAt,syncedAt,lastError}|null,"building":{name,builtUntilId,maxListedId,
  docs,created}|null,"outbox":{rows,oldestSeconds},"failures":[newest 50],"nodes":[{node,totalBytes,usedBytes,availBytes}]|null,
  "esError"}`. The outbox is counted after the live row's cursor (after position 0:0 without one). The Postgres parts always
  answer; when Elasticsearch fails `esError` is a short reason, `nodes` is null and the live `docs`/sizes are null.
  `POST /api/admin/search/rebuild` queues `SEARCH_REBUILD {}` at LIVE (key `search-rebuild:manual`, 202 `{"id"}`; a queued one
  answers its own id). Neither is in `openapi.yaml` (admin endpoints are not).
- `GET /api/admin/services`: the rows of `service_status` (id, name, url, state, since, lastOkAt, lastFailureAt, lastError,
  nextTry, holdSeconds, testRequestedAt, testedAt, testResult, inRegister), DOWN first, then by name.
  `POST /api/admin/services/{id}/test` (admin token, or admin session with XSRF) sets `test_requested_at` for the indexer's
  poller: 202 `{"id"}`, 404 for an unknown id or a service the running indexer no longer has. The admin Status page's
  "Services" tab (the default of `/admin/status`) lists them, refreshed every 30 s (every 3 s while a test waits), with "Test
  now" per row, the last test's result under it and a greyed row for a service no longer configured.
- `GET /api/admin/tasks?type=&state=DEAD&priority=&due=&error=&limit=50&offset=` (state QUEUED, RUNNING, DONE or DEAD,
  default DEAD; `priority` LIVE, REPROCESS, BACKGROUND or BACKFILL; `due=true` keeps the QUEUED tasks whose `run_after` is
  past, as `taskFlow.due` counts them, and changes nothing for another state; limit at most 500):
  `{"total","totalCapped","errors","items"}`, the tasks newest first (ended ones by their end, live ones by when they were
  queued) with payload, attempts, `lastError`, `created`, `started`, `finished`. `total` is counted up to 10,000;
  `totalCapped` is true when there are more. `errors`: the last errors of all tasks the other filters keep, grouped by their
  first 300 characters with every run of digits written `#` (top 30; tasks without an error are in no group, and there are
  none for DONE); `error=<such a key>` keeps one group. The admin
  Tasks page (`/admin/tasks`): its "Errors" tab groups them, a group opens the list tab (`?tab=list`, named after the
  state, "Dead tasks" by default) filtered by it; a link with `type`, `state` or `error` but no `tab` opens the list. DEAD
  tasks are kept, except harvest tasks of a route that has harvested since (daily, `docs/harvest.md`); DONE ones are purged after 14 days (05:00 UTC, in batches of 10,000), and `harvest_run` rows after 90
  days (05:10 UTC; an adapter keeps the run that reaches farthest).
- `POST /api/admin/tasks/{id}/requeue` (admin token, or admin session with XSRF): a DEAD task back to QUEUED at its own
  priority, due now, with 0 attempts; its last error stays until it fails again. 200 with the task as the list gives it, 404
  for an unknown id, 409 when it is not DEAD or when a queued or running task has its dedup key (that one does the same work).
