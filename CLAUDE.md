# CLAUDE.md

**Garrulus** follows the journals of biodiversity science, finds scientific names (plus nomenclatural acts and the
article's verbatim classification) in abstracts and open-access full text, organises them on the latest COL XR, and
notifies users who follow taxa, journals or names. It also builds a public name–literature index.

**Naming:**
- **Everything says `garrulus` (renamed from the working title `nametracker` on 2026-11-26, before the first
  deploy):** Java packages `org.catalogueoflife.garrulus.*`, artifactIds `garrulus-*`, the database and its role, and the
  public GitHub repository `CatalogueOfLife/garrulus` (first pushed the same day). Only the local checkout may still be
  called `nametracker`.
- **Public name "Garrulus"** (the European jay): everything users see. That covers the UI, logo, page titles, emails,
  feeds, public URLs and the outgoing HTTP User-Agent `Garrulus/<version> (+https://www.catalogueoflife.org)`.
- **Configuration:** properties `garrulus.*`, environment variables `GARRULUS_*` (Spring's
  relaxed binding maps one onto the other). Other variables keep their service names (`ORCID_*`, `OPENALEX_API_KEY`,
  `FINDER_DICTIONARY`, `GNFINDER_URL`, `ADMIN_TOKEN`, ...).
- **Deployment (decided 2026-11-26):** https://garrulus.app on a GBIF VM. Deploy files and folders say `garrulus`:
  the deploy repo folder `garrulus/` (units, `garrulus.env`, vhost, VM setup in its `README.md`), systemd units
  `col-garrulus-{web,indexer,gnfinder}`, `/home/col/bin/garrulus` (jars, env), `/home/col/garrulus` (spool,
  dictionary), blobs on NFS. web on 127.0.0.1:8120 behind Apache (`server.forward-headers-strategy: native`), indexer
  on 8121. The `Jenkinsfile` deploys with `TARGET` `all`/`web`/`indexer` (default `none`, build only).
- **Brand:** logo, colour tokens (black, white, one red), typeface and the Mantine theme are in `docs/brand/` and
  `frontend/src/styles/tokens.css`. Take colours from there; never invent new ones.
- **Two designs (2026-12-05):** visitors switch in the footer between Newspaper (default since 2026-12-11) and Archive. Newspaper is direction C
  of the mockups, there called Review: Archivo headlines, Source Serif 4 text, masthead, front page in columns; same colours. Type comes from
  the role tokens `--gr-font-text/-head/-ui` (Newspaper overrides them under `[data-gr-design='newspaper']`); `docs/brand/README.md`.
  Any page accepts `?design=newspaper|archive` (any case) for shared links: that tab shows the design (sessionStorage
  `garrulus-design-tab`, above the saved choice in localStorage, which it never changes) and the parameter leaves the
  address (`index.html` on load, `useDesignParam` on navigation); choosing in the footer ends it. The app's own links never add it.

**Status:** design approved 2026-11-14. M0 (foundations), M1 (finder v1), M2 (harvest and content) and M3 (match and
index: ADR-0005), M4 (accounts and alerts: ADR-0006; local only, deployment comes last) and M5 (lifecycle and
backfill: ADR-0007; M5a XR switch, reprocessing and pending re-index, M5b snapshot backfill) are built locally; the
full backfill runs later on the GBIF VM. M2's week-long dev run continues (`docs/m2-dev-run.md`, M3 check in
`docs/m3-dev-check.md`). The curated gold is imported and its baselines are committed (`docs/tuning-stage.md`).
Roadmap (2026-11-18): M6 reach (layered harvesting, design `docs/superpowers/specs/2026-11-19-m6-layered-harvesting-design.md`,
research `docs/research/`), M7 judging (the next tuning step), M8 the portal widget. M6a (identity and layered harvest:
ADR-0008) is built locally and its dev check runs (`docs/m6a-dev-check.md`). M6b (journal registry, discovery,
registration, admins and admin pages, candidate sampling, ceased journals, disciplines: ADR-0009) is built locally; its
dev check is `docs/m6b-dev-check.md` (local run done 2026-11-20 except the browser steps, GBIF checklist). M6c (crosslinks, languages and English titles,
abstract and full-text fallbacks, the mentioned-in filter, the KU route, off: ADR-0010) is built locally; its dev check
is `docs/m6c-dev-check.md` (local run done 2026-11-21 except LibreTranslate and the browser steps; GBIF checklist; open:
one question for Markus; the language findings L1 to L3 there are fixed). M7 (judging) started 2026-11-29: the trained
judge is in `pipeline-defaults.json`, a local LLM judge was measured and stays off (`docs/m7-judging.md`); false hits seen in production are collected in `docs/m7-false-hits.md`. M6e (per-site
HTML adapters, five of them, no routes seeded: ADR-0014) is built locally; its dev check is `docs/m6e-dev-check.md` (GBIF
checklist only, each step with Markus's go-ahead). The public work search moved from Postgres to Elasticsearch on the CoL
cluster (2026-12-14, ADR-0016, the `search` module, "Search (Elasticsearch)" below): deployed 2026-12-15, schema version 1
(1.15M works, 1.5 GB a copy, built in 10 minutes); the scale test (`SEARCH_SCALE_TEST`) and V34 wait for Markus's go-ahead.

## Commands

Prerequisites: `sdk env` (JDK 25 from `.sdkmanrc`), Docker (OrbStack works), Node 24 for the frontend.

```
docker compose up -d db es                          # db 5434, Elasticsearch 9200 (the work search; add --profile grobid / annotate / mail for 8070 / 8090 / 8025)
gnfinder -p 8778                                    # native gnfinder, see "gnfinder" below (not in docker)
mvn -B verify                                       # all unit tests and ITs (ITs use Testcontainers)
mvn -B -pl <module> -am verify -Dit.test=<Class>    # one IT
mvn -B -pl eval -am verify -Pgrobid -Dit.test=GrobidIT   # GrobidIT only runs with -Pgrobid (1.2 GB image)
FINDER_DICTIONARY=$PWD/eval/work/dictionary-<key>.bin mvn -pl finder-service spring-boot:run   # finder service on 8095 (absolute path: it runs in finder-service/)
mvn -B -DskipTests install                          # once on a fresh clone and after changing store: -pl resolves siblings from ~/.m2
                                                    # (needs clb-bom/nomenclature 1.7.1-SNAPSHOT: GBIF snapshot repo, else see below)
mvn -pl indexer spring-boot:run                     # indexer on 8081 (127.0.0.1)
mvn -pl web spring-boot:run                         # web on 8080
cd frontend && npm install                          # once
cd frontend && npm run dev | npm test | npm run build   # Vite on 5173, proxies /api to 8080
```

## LibreTranslate

Machine-translated English titles (`TRANSLATE_TITLE`, ADR-0010) come from a local LibreTranslate 1.9.6 with Argos
models, run natively like gnfinder (no docker); `web` never calls it, and abstracts are never sent to it. Install it into
its own Python virtual environment:

```
python3 -m venv ~/.local/libretranslate && ~/.local/libretranslate/bin/pip install libretranslate==1.9.6
~/.local/libretranslate/bin/libretranslate --host 127.0.0.1 --port 5055 --load-only zh,ja,ru,en   # models load at first start
curl -s localhost:5055/languages      # check
```

- `--load-only` limits the models (memory); the VM loads the languages of the non-English titles it holds (the list in
  `.env.example`). Keep `en` in it: translations go into English only.
- Locally it is started by hand when needed, never as a login service: `nohup ~/.local/libretranslate/bin/libretranslate
  --host 127.0.0.1 --port 5055 --load-only zh,ja,ru,en > data/run/libretranslate.log 2>&1 &` (stop with
  `pkill -f 'libretranslate --host'`). The VM runs it as a systemd unit. Bind 127.0.0.1 and keep port 5055 closed to other hosts (firewall), as for gnfinder.
- The indexer uses it only with `GARRULUS_TRANSLATION_ENABLED=true` and `GARRULUS_TRANSLATION_URL`
  (`http://127.0.0.1:5055`); its own HTTP client, not `PoliteHttp` (loopback). Its `/languages` codes are normalised
  (`zh-Hans`/`zh-Hant` → `zh`, `nb` → `no`) and its own code is sent back on `/translate`. A new LibreTranslate or model
  version: change `GARRULUS_TRANSLATION_MODEL` (stored with every translation; a translation dropped for a lost name
  is remembered per model in `text_lookup` `TRANSLATE:<model>`) and run `TRANSLATE_TITLE {"all":true}`.

## gnfinder

gnfinder runs natively in development and in production (a systemd unit on the GBIF VM); docker only builds it for the
integration test `GnfinderClientIT` (`docker/gnfinder/Dockerfile`, which pins the version). v1.5.0 has no released
binary, Homebrew's `gnames/gn` tap is at v1.3.0, so install the tag with Go:

```
CGO_ENABLED=0 go install -ldflags "-X github.com/gnames/gnfinder/pkg.Version=v1.5.0" github.com/gnames/gnfinder@v1.5.0
gnfinder -p 8778        # GNFINDER_URL default http://localhost:8778; check: curl localhost:8778/api/v1/version
```

- Locally it is started by hand when needed, never as a login service: `nohup gnfinder -p 8778 > data/run/gnfinder.log
  2>&1 &` (stop with `pkill -f 'gnfinder -p 8778'`). Only production runs it as a service (systemd).
- gnfinder has no bind-address option and listens on all interfaces: keep port 8778 closed to other hosts (macOS
  firewall locally, a firewall rule on the VM).
- A version change: bump `GNFINDER_VERSION` in the Dockerfile, the image tag in `GnfinderClientIT` and the tag above,
  then `go install` again (and restart it). The gnfinder version is not part of the finder `configHash`.

**CLB snapshot modules.** `clb.version` is `1.7.1-SNAPSHOT`; `vocab` (`TaxGroup`) and `nomenclature`
(`TaxGroupAnalyzer`) come from the GBIF snapshot repository. When that repository is unreachable (it refused connections
on 2026-11-15), install them from a CLB backend checkout: `mvn -q -DskipTests -pl nomenclature -am install` in
`~/code/col/backend` (reads the checkout only). A fresh clone needs one of the two before the first build.

**Configuration** (environment variables; defaults in each `application.yml`):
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
  `registrations:<date>`) when registrations identified as candidates since the last such note still wait (count, up to
  20 lines with `<public URL>/admin/journals/<id>`; a typed address is marked and defanged, `hxxps://`, as are links in
  page titles). Account merges
  move registrations; `/api/me/export` includes them with their notes. `GARRULUS_WEB_ADDRESS` is the bind address
  (default `127.0.0.1`, loopback only like the indexer; `0.0.0.0` to serve other hosts).
- `indexer`: `GARRULUS_INDEXER_PORT` (8081), `GARRULUS_INDEXER_WORKERS` (8), `GARRULUS_INDEXER_DB_POOL` (24, the
  connection pool; keep it above the workers, each may hold one; `web` keeps Spring Boot's 10),
  `GARRULUS_INDEXER_TYPE_LIMITS` (`RESOLVE_CONTENT=10,LINK_WORK=4,BACKFILL_FILE=4,HARVEST_FEED=3,HARVEST_JSTAGE=2,HARVEST_HTML=2,DISCOVER_FEEDS=2`: at most that many running tasks of a
  type, so slow network-bound tasks leave workers for the others; blank = no caps), `GARRULUS_INDEXER_POLL_INTERVAL`,
  `GARRULUS_INDEXER_MAX_ATTEMPTS`, `GARRULUS_INDEXER_BACKOFF`, `GARRULUS_INDEXER_STALE_AFTER` (1h),
  `GARRULUS_INDEXER_REQUEUE_INTERVAL` (10m), `GARRULUS_INDEXER_HEARTBEAT_INTERVAL` (2m),
  `GARRULUS_INDEXER_SPREAD_TYPES` (`RESOLVE_CONTENT`; blank = plain queue order) and `GARRULUS_INDEXER_SPREAD_SCAN`
  (2000): claims of those types take turns by publisher (the work's DOI prefix, else its journal) among the first 2000
  due tasks, within each priority, a publisher's RUNNING tasks counting as turns taken; one publisher alone still gets
  every slot (`TaskQueue.claimSpread`, ADR-0012). `GARRULUS_HTTP_STATS_INTERVAL` (10m): one INFO line from
  `HttpStatsLogger` with requests, waits for the host's slot, answer times and retries per host and the time per content
  route and top-up since the last line, also stored in `http_stats` (V13, one row per host or step and period, kept 7
  days; a failed write is a WARN) for `GET /api/admin/http?hours=24` (1 to 168) and the admin Status page. The dispatcher's poll, heartbeat and requeue run on a scheduler thread of their own; the cron jobs share `GARRULUS_INDEXER_SCHEDULER_THREADS` (1), so a hung cron job cannot stop task claiming. A QUEUED task waits for its `run_after`: besides deferrals (outage, budget), `RESOLVE_CONTENT` of a work without full text plans rechecks 7, 30 and 90 days after `first_seen_at` (`recheck` 1 to 3), so QUEUED with nothing RUNNING is normal for an idle indexer; the admin Tasks page shows when a queued task runs ("due" or its time). Task delivery is
  at-least-once, so handlers must be idempotent. A finished task claims for the free workers at once; the poll
  (`GARRULUS_INDEXER_POLL_INTERVAL`, 2s) only picks up tasks enqueued by `web` or newly due. `task.started` is the start of the last attempt; `finished - started` is its run time.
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
  authority (the first in the table keeps it, WARN).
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
    service is a failure; GROBID fails on a 503 of a conversion and 502/503/504 of its version, LibreTranslate on
    502/503/504, where a 500 is still an outage for the task). A redirect from a service to another host never changes
    that host's state.
  - Tasks: `TaskDispatcher` treats `ServiceDown` (the exception or a cause; it wins over a wrapping outage or budget
    exception) like a `ServiceOutageException`: the task is QUEUED again, no attempt used, at the service's `next_try` plus
    0 to 60 s of random spread; a task first enqueued more than 24 hours ago logs a WARN on each deferral. Handlers that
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
  - Stats: a fail-fast refusal by `PoliteHttp.get`/`getOnce` is counted per host in `HttpStats` (`fail_fast`, `failFast` in
    `GET /api/admin/http`) and shown as the "Stopped" column of the admin Status page's "Outbound HTTP" table;
    `StreamingGet` and the local clients are not counted there.
- `indexer` harvest (see ADR-0004):
  - `GARRULUS_HARVEST_ENABLED` is the master switch of all scheduled harvests and **defaults to false**. Tasks
    enqueued by hand run regardless.
  - Crons (UTC, six fields): `GARRULUS_HARVEST_OPENALEX_CRON` (`0 0 2 * * *`), `GARRULUS_HARVEST_SWEEP_CRON`
    (`0 0 4 * * SUN`), `GARRULUS_HARVEST_CROSSREF_CRON` (`0 0 3 * * *`). The OpenAlex re-check (`0 30 3 * * *`)
    and the monthly source seeding (`0 0 1 1 * *`) are fixed.
  - `OPENALEX_API_KEY` (recommended, free), `CROSSREF_MAILTO` (optional), `GARRULUS_OPENALEX_MAX_DAILY_USD` (1.00),
    `GARRULUS_OPENALEX_CONTENT_ENABLED` (true), `GARRULUS_OPENALEX_CONTENT_RESERVE_USD` (0.30),
    `GARRULUS_BLOBS_DIR` (`./data/blobs`), `GARRULUS_CONTENT_OPEN_LICENCES`, `GARRULUS_SEED_*` (`GARRULUS_SEED_TAXONOMY_TOPICS`, comma-separated OpenAlex topic ids, default the 17 built-in; an id OpenAlex does not know is logged as a WARN per seeding run),
    `GARRULUS_OPENALEX_BASE_URL`, `GARRULUS_OPENALEX_CONTENT_BASE_URL`, `GARRULUS_CROSSREF_BASE_URL`.
  - Name finding (`FIND_NAMES`): `GARRULUS_FINDER_URL` (a finder service) or else `FINDER_DICTIONARY` (+ `GNFINDER_URL`,
    `FINDER_CONFIG`) builds the finder in process; with neither set the handler is off (one WARN) and the tasks wait.
    `GARRULUS_SPOOL_DIR` (`./data/spool`) holds closed full text until the finder has run (purged after 14 days).
    Admin task `FIND_PENDING` (`{"limit":n}`) enqueues `FIND_NAMES` for works never seen by the finder. A gnfinder
    outage (connection refused, unknown host, connect timeout, HTTP 502/503/504, also from a finder service) defers the
    task 30 minutes without using an attempt. Any other gnfinder or finder error (4xx, 500, a read timeout) fails the
    task like any error: it uses attempts and ends `DEAD`.
  - `GARRULUS_CLB_BASE_URL` (default `https://api.checklistbank.org`) serves the XR and everything but matching when
    `GARRULUS_CLB_MATCH_BASE_URL` is set: a local CLB release bundle for all match calls and the N1 probe, e.g.
    `GARRULUS_CLB_MATCH_BASE_URL=http://localhost:18100` (never 8080/8081). It is for development only, not
    throttled, its `GET /dataset` gives the release key to pin, and a bundle of another release than the pinned one
    defers `MATCH_NAMES` 30 minutes without using an attempt (ADR-0005, "Local bundle matching").
  - Layered harvesting (M6, M6d): `GARRULUS_LAYERS_<OAI|MAGTECH|FEED|EUROPEPMC|BLR|ZENODO|DATACITE|JSTAGE|HTML>_ENABLED` (default true; false also turns the
    layer's handler off, its tasks wait). Live crons, UTC, run only with the harvest switch and the layer switch on:
    `GARRULUS_LAYERS_OAI_CRON` (`0 30 4 * * *`), `..._MAGTECH_CRON` (`0 45 4 * * *`), `..._FEED_CRON`
    (`0 15 */3 * * *`, every 3 hours), `..._EUROPEPMC_CRON` (`0 0 5 * * *`), `..._BLR_CRON` (`0 15 5 * * *`), `..._ZENODO_CRON` (`0 30 5 * * *`),
    `..._DATACITE_CRON` (`0 45 5 * * *`), `..._JSTAGE_CRON` (`0 0 6 * * *`), `..._HTML_CRON` (`0 0 7 * * *`); the route rollout is `GARRULUS_LAYERS_ROLLOUT_CRON`
    (`0 30 0 * * *`) with `GARRULUS_LAYERS_ROLLOUT_PER_NIGHT` (20). A cron enqueues one `LIVE` job per ACTIVE route
    of a harvestable source (none while that route's LIVE job is still queued or running), from 3 days before the
    route's last good run (120 days back if it never ran; Europe PMC always 14 days back); BLR one job from the end of
    its last DONE run (2 days back without one; a window past 9,000 records is cut by day, Zenodo pages no further than
    10,000). The monthly `PROBE_EUROPEPMC` (`0 0 1 1 * *`) needs the harvest and the Europe PMC switch (the handler
    itself is off with the Europe PMC switch); its new route is ACTIVE for a followed journal with an
    OpenAlex id, else VERIFIED (a journal without an OpenAlex id: the rollout onboards it; a candidate: nothing is
    harvested before an admin promotes it, the rollout then gives it its onboarding pass). A route job that fails writes the route's `last_error`; the attempt that makes
    its task DEAD marks the route BROKEN (no more nightly jobs until `VERIFY_ROUTE` or an admin revives it). Page
    continuations keep their task's `run_after` (depth first). A second lost OAI resumption token marks a route BROKEN
    in a LIVE job only; an ONBOARDING or BACKFILL pass starts again a day later. A set-less OAI route with `issns` keeps
    only records that carry one of them; a route with `sourceFilter` (a Java regex, case-insensitive, `find()` against each
    `dc:source`, at most 200 characters, e.g. `^Cainozoic Research\b` for natuurtijdschriften.nl, which has no sets) keeps only
    records with a matching `dc:source` (one without is dropped) and then uses `issns` as no filter; an invalid pattern is a 400 on the
    admin routes endpoint and fails `VERIFY_ROUTE`. OAI requests have their own per-host spacing (2 s), apart from the host's
    other traffic. A response that does not parse is read again cut to the document (from `<?xml`, else `<OAI-PMH`, to
    the last `</OAI-PMH>`: an OJS printing PHP notices around it) and without characters XML 1.0 does not allow.
  - Feed layer (M6d, `layer/feed`, ADR-0013): `GARRULUS_LAYERS_FEED_ENABLED` (`garrulus.layers.feed.enabled`, true),
    `GARRULUS_LAYERS_FEED_CRON` (`garrulus.layers.feed-cron`, `0 15 */3 * * *` UTC, behind the harvest switch): one LIVE job
    (`HARVEST_FEED`, at most 3 running, `HARVEST_FEED=3` in the type limits) per ACTIVE `FEED` route of a harvestable journal, and one per ACTIVE publisher feed (below).
    Route config `{"url":"<feed>"}` (`scope` `journal` (default, also blank) or `multi`, a publisher feed, see "Publisher feeds"; `"pages":false` turns the page reads off). One page = the whole
    feed (RSS 0.9x/2.0, RSS 1.0, Atom; `FeedParser`, our own StAX parser; a body over 20 MB is refused), fetched with the
    stored `If-None-Match`/`If-Modified-Since` (`source_route.http_etag`, `http_last_modified`; a 304 changes nothing;
    ONBOARDING sends none; BACKFILL is an empty last page that marks the route backfilled). New validators are stored
    after the works, and only when no item is left wanting its page (else the next poll is unconditional). `FEED` is the
    last layer with `HTML` (`Layer.FEED(5, 5)`, `Layer.HTML(5, 5)`, equal: the later record wins the group): they fill gaps and no other layer's field loses to them.
    - Items: a title is needed; skipped are placeholder titles, items older than `garrulus.first-year`, and categories or
      titles Editorial, News, Announcement, Call for papers, Event, Obituary; items typed erratum keep that type. Dates:
      `publicationDate`, `dc:date`, `pubDate`, `published`, `updated`, `prism:coverDate` last; a date more than 7 days ahead
      is dropped, and a known work that has a date gets none from the feed. DOI from `prism:doi`, a `dc:identifier`, a
      DOI-labelled text ("doi: 10…", `DOI:` and the like) or a DOI link. Identifiers: DOI, and `URL` for the link and a
      guid that is a different URL (relative links resolved against the feed URL or `xml:base`). A link, guid URL or DOI
      carried by two or more items of the feed is dropped from them; an item left without an identifier is not stored
      (it could not be found again and would be stored on every poll).
    - Abstract: the longest of `description`, `content:encoded`, `summary`, `content`, cleaned (`FeedAbstracts`: citation
      lines, link lists and an "Abstract:" prefix removed, italics kept; a teaser ending in an ellipsis or `[…]`, a title
      repeat or fewer than 100 letters is none) and stored as a JATS abstract with `abstract_jats_source` FEED. It is never
      kept next to plain abstract text, is replaced by any other source, and the abstract top-ups (Europe PMC, Springer,
      SciELO, CiNii) treat it as no abstract; a new item without one is `TITLE_ONLY`.
    - Known items (a DOI or a `URL` within the journal; a feed item carries no strong identifier besides its DOI, so a
      DOI-less item joins its URL's holder whatever its title, see the URL bullet): always a FEED sighting, written through the normal ranked upsert
      (an abstract or licence the work lacked is added).
    - Page reads (`ArticlePages`, the reader Magtech shares: `citation_*`, `dc.*`, `prism.*` meta, abstract, date, DOI, a
      PDF link into `best_oa_url` for an open licence only): a new DOI-less item, and a known work with neither DOI nor
      abstract, at most `GARRULUS_FEEDS_PAGE_REQUESTS_PER_RUN` (`garrulus.feeds.page-requests-per-run`, 50) per job, each
      work at most once in 180 days (`text_lookup` `FEED_PAGE`). A page's DOI is dropped when another item of the run
      carries it or another work of the journal with a different (or no) title key holds it. A refused page leaves the item
      stored from the feed alone. A page read that meets an outage (5xx, timeout, unreadable robots.txt) ends the run's
      page reads (the next poll reads the feed again), and a page abstract two or more pages of the run share (a site's
      tagline) is dropped from them.
    - Route state: a feed with no items sets `last_error` "feed has no items" (status unchanged); items that share one link
      and have no DOI are not stored and set "<n> items share one link and have no DOI: not stored" (both survive a 304, a
      200 without them clears them). A non-feed answer (an HTML page) and a crawl refusal (below) mark the route BROKEN;
      `ROBOTS_UNAVAILABLE` defers as an outage, route unchanged.
    - `VERIFY_ROUTE` for FEED: the URL parses as a feed with at least one item and `FeedCheck` (phase 4, below) says it
      belongs: `YES` passes, `NO` fails (also for a journal without works), `NO_EVIDENCE` fails for a journal that has works
      and passes for one without, but only for a route of origin `ADMIN` (or `SEED`): a `REGISTERED` or `DISCOVERED`
      route passes on `YES` alone (R13); else "items do not belong to this journal". A publisher feed (`multiJournal`)
      fails "a publisher feed of several journals" whatever it says of this journal. The route is ACTIVE at once when its
      journal is onboarded, else VERIFIED and its one-read onboarding pass (the rollout) onboards the journal.
    - `FeedCheck` (`layer/feed`, shared by `VERIFY_ROUTE`, the lookup and discovery): with 5 or more works of the journal
      the item rule (of the first 20 items one, or ceil(n/3) of fewer, is a work of it by DOI, `URL` within the
      journal or the title key of one of its 200 newest works by publication date: `YES`/`NO`; when it says no but more than half of the dated sample items are newer than the
      journal's newest work (`WorkMapper.newestPublicationDate`, dates over 7 days ahead left out), a feed of an issue
      Crossref and OpenAlex have not reached, the evidence rule's `YES` passes it); with 1 to 4 works the item rule can say `YES`; else the evidence rule: an item's
      ISSN (`prism:issn`, `prism:eIssn`) is the journal's, or an item's journal name (`prism:publicationName`,
      `dc:source`) or the channel title has the journal's `JournalTitleKey` (a name may be a citation of it: the title
      followed by a digit or one of `; , : . (`) is `YES`; items with other ISSNs or journal names without digits are
      `NO` (a foreign name with digits says nothing); the rest `NO_EVIDENCE`. Two or more journals on two or more items
      each mark a publisher feed (`multiJournal`, phase 6): never recommended by the lookup, never a discovery winner,
      no "Add as feed route" on the admin pages (shown as "publisher feed"; the lookup offers "Add as publisher feed"
      instead, see "Publisher feeds"), and a journal's `VERIFY_ROUTE` fails it.
  - Publisher feeds (M6d phase 6, V17, ADR-0013 amendment; `FeedPlacement`, `FeedLayer`): a `FEED` route with
    `{"url":…,"scope":"multi"}` belongs to a publisher, not a journal: `source_route.source_id` is null (nullable since V17;
    CHECK `source_route_publisher_feed`: only `FEED` with `coalesce(config->>'scope','') = 'multi'` may have none; partial
    unique index on the URL for source-less rows, so one publisher feed per URL). Each item is placed (`FeedPlacement`):
    its ISSN (`prism:issn`/`eIssn`, matching a source's ISSN or ISSN-L) first: one harvestable journal → stored, a journal
    known but not followed (CANDIDATE, EXCLUDED, CEASED, inactive, not onboarded) → skipped; several sources hold it:
    exactly one harvestable → stored, two harvestable → ambiguous (skipped), none → not followed; else the journal name's title key, exact, else cited (citation form "Zootaxa 5612 (1): 1–20", cut before
    the volume; the longest cited key a harvestable journal has wins), among harvestable journals only (two journals with
    that one title key → ambiguous); no journal found → unknown
    (a name or an unheld ISSN: recorded in `layer_unmatched_title`, below); no name and no ISSN → unplaceable (skipped).
    A placed item is handled like an item of that journal's own feed (skips, dates, DOIs, abstracts, the DOI-holder rule per
    journal, crawling policy, conditional GET) with one page-read budget per run across all its journals; skip rules run
    before placement, so an editorial or identifier-less item is never a discovery signal. Counts per run (placed, not
    followed, ambiguous, unknown, unplaceable) are one INFO line ("Publisher feed route n: …"), not in `harvest_run`.
    `LayerScheduler` polls an ACTIVE source-less `FEED` route (key `r<routeId>`, empty `sourceIds`); source-less routes of
    other layers are skipped. A run's last page only marks the route ok (`RouteLifecycle.lastPage`: no onboarding, no route
    backfill, no status change). A 304 places nothing, so a journal promoted later gets its publisher-feed items only at the
    next 200 and items gone from the feed by then are lost.
    A journal's route with scope `multi` is BROKEN "a publisher feed belongs to no journal". The coverage check counts the
    stored works under their journals (`work.source_id`); rollout, backfill, folds, seeding and identification only read
    routes by source id and never see a publisher feed. A journal fed only by a publisher feed has no `FEED` route, so it is never a
    `FEED` miss candidate; its works count as `FEED` yield under their journal.
    - `VERIFY_ROUTE` of a publisher feed (same fetch, parse, robots and `search=no` rules as a journal feed; `FeedCheck.multiJournal`
      is not consulted): it passes when one of the first 20 items is placed on a followed journal, and is then ACTIVE at once
      (no onboarding); else BROKEN "no item belongs to a followed journal". Any other scope: "unknown feed scope: <v>".
    - `layer_unmatched_title` (V17): one row per item of an unknown journal (`layer`, `item_key` = its DOI, else its
      normalised link, `title_key`, `journal` = the name cut before its volume (`FeedCheck.citedTitle`), else the ISSN, else the key, `issn`, `first_seen`), so the same item on every
      3-hourly poll counts once; an item of a known journal that is not followed is never recorded.
    - Discovery origin `FEED` (`FeedDiscovery`, `DISCOVER_SOURCES {"origin":"FEED"}`, monthly with the other origins):
      groups the table's rows of the last 12 months by `title_key` (a named item keys on its name, even with an ISSN; an ISSN-only item on the ISSN) and keeps groups of at least
      `garrulus.discovery.feed.min-items` (`GARRULUS_DISCOVERY_FEED_MIN_ITEMS`, 2) items; switch
      `garrulus.discovery.feed.enabled` (`GARRULUS_DISCOVERY_FEED_ENABLED`, true; not the `feeds` of `DISCOVER_FEEDS`). A group
      with any ISSN (`min(issn)`) is offered at once (a journal the registry holds only gets the signal, tier unchanged), a name group goes to
      `discovery_title` and is resolved through Crossref as Plazi's titles are. Signal detail `{"items","lastSeen","example"}`;
      its `lastSeen` is not revival evidence (the revival SQL reads BLR's only; FEED signals come from journals Garrulus did
      not know). Phase 1 also purges rows first seen more than 13 months ago, so the table is purged only when this origin runs
      (harvest switch and `garrulus.discovery.feed.enabled` on).
  - Site lookup (M6d phase 4, ADR-0013 amendment, admin only): `LOOKUP_SITE {"lookupId":n}` (LIVE, key `lookup-site:<n>`)
    reads an address and writes the report to `site_lookup.result` (V16; state QUEUED, RUNNING, DONE, FAILED + `reason`;
    rows purged after 7 days, `garrulus.lookup.purge-cron` `0 50 5 * * *`). No side effects: no candidate, signal, route or
    work. `garrulus.lookup.deadline` (`90s`) ends all steps; crawl delays are never shortened (one delay may overrun), and
    feeds are read in a single exchange (`PoliteHttp.getOnce`: no retries, no Retry-After wait; 429/5xx = "site
    unavailable"). It never defers: every failure is the row's `reason` ("robots.txt disallows this page", "the site asks
    not to be searched (search=no)", "site unavailable, try again later", "excluded host", …). Order: read the address
    (`JournalPage`; an address that parses as a feed is the first candidate and its channel link is read as the page) →
    candidates (`FeedCandidates`, at most 6: the address, the page's feed links with the OJS gateway first, the OJS gateway,
    `feed-templates.tsv` rows filled from the page and the matched journals, a WordPress `/feed/`) → fetch and parse →
    match journals (`JournalMatcher`, at most 5, reasons `issn`, `issn-l`, `homepage-host` (only when at most 3 journals
    share the host), `homepage-path` (platform hosts), `route-url`, `title`, `feed-dois`; CEASED and EXCLUDED shown with
    their status) → `FeedCheck` per feed and journal → recommend (feeds that pass for the best match: DOIs, then abstracts,
    then items; never a publisher feed). Report keys: `page`, `matches`, `feeds`, `otherRoutes` (OAI and Magtech hints, never FEED), `notChecked`, `failed`.
    Endpoints: `POST /api/admin/lookups {"url","force"}` (202 `{"id"}`; 400 `{"error"}` when the URL fails
    `RouteConfigCheck.urlProblem`; the same normalised URL within an hour returns that lookup unless `force` or it
    FAILED: a failed lookup is never reused), `GET
    /api/admin/lookups/{id}`, `GET /api/admin/lookups?limit=` (1 to 100, default 20). The Journals page has "Look up a
    website", the result is `/admin/lookups/<id>` ("Waiting in the queue" while QUEUED) with "Add as feed route" (a journal's
    feed), "Add as publisher feed" (a `multiJournal` feed that was read, `POST /api/admin/routes`; once per feed, not per
    matched journal) and the OAI/Magtech/new-journal actions (the existing endpoints).
  - `feed-templates.tsv` (`host<TAB>template<TAB>checked<TAB>note`; host exact, `*.domain` or `*` for `{ojs}` rows;
    placeholders `{issn}`, `{issn_nohyphen}` (each ISSN of the journal, at most 2), `{homepage}`, `{root}`, `{path1}`,
    `{path2}`, `{lastpath}`, `{sub}`, `{ojs}`; a row whose placeholder cannot be filled gives nothing). Rows ship with
    `checked` empty: the lookup uses every row, discovery only checked ones (a live lookup with Markus's go-ahead, then
    the date, `docs/m6d-dev-check.md`).
  - Feed discovery (M6d phase 4): `DISCOVER_FEEDS {"sourceId":n,"auto":false}` for an active, not CEASED followed journal
    without a PENDING, VERIFIED or ACTIVE `FEED` route (else DONE, nothing fetched): its homepage (read leniently: a 404 or
    non-HTML page still lets the templates run), the page's feed links and the *checked* templates whose host matches the
    homepage's (R15: a journal without a homepage gets no template, so a Wiley journal needs its homepage set or a lookup;
    the lookup still fills ISSN-only rows of any host); the journal is the only match. The winner is the best feed that is `YES` (not a publisher feed) → `FEED`
    route, origin `DISCOVERED`, `verified_at` set, ACTIVE when the journal is onboarded, else VERIFIED. Outcome per journal in
    `source_feed_discovery` (`ROUTE_ADDED`, `NO_FEED`, `NONE_BELONGS`, `UNCONFIRMED` (only `NO_EVIDENCE` feeds, a winner the
    journal already has as a route in any status, or a PAUSED feed route), `REFUSED` (robots, `search=no`, excluded or non-public
    host), `NO_HOMEPAGE`) with the candidates, shown on the journal's page. Deadline 10 minutes, retries kept. Only an outage
    of the homepage defers it (no attempt) and only while the task is under 3 days old, then `NO_FEED`; an outage of a single
    candidate feed is its problem. The routes are re-read before the insert. `DISCOVER_FEEDS_ALL {"afterId":0,"batch":200}`
    (admin; `batch` at most 5000) enqueues `DISCOVER_FEEDS` (`auto` false) for the next batch of followed journals without
    a feed route in id order and continues itself per batch (key `discover-feeds-all:<last id>`) while batches come back
    full, both at the sweep task's own priority (at `BACKGROUND` it runs ahead of a snapshot backfill's `BACKFILL`
    tasks; the `DISCOVER_FEEDS` type limit keeps it to two at a time). An OJS announcement feed link
    (`AnnouncementFeedGatewayPlugin`, the journal's news) is a candidate only as the article feed of the same format. Keys: automatic `discover-feeds:<id>`, the sweep `discover-feeds:<id>:manual`, "Discover now"
    `discover-feeds:<id>:now` (R14: a click never waits behind the sweep's BACKFILL task; a journal may then be discovered
    twice, the second run adding nothing once it has a route). `POST /api/admin/sources/{id}/discover-feeds` (202
    `{"id"}`, LIVE, `auto` false).
    Properties: `garrulus.discovery.feeds.enabled` (env `GARRULUS_DISCOVERY_FEEDS_ENABLED`, **false**) gates only the
    automatic triggers (promotion by the seeding, `ADD_SOURCE` or the admin PATCH, the end of `IDENTIFY_SOURCE` of a followed
    journal, the monthly cron); `garrulus.discovery.feeds.cron` (`0 0 2 2 * *` UTC, also behind the harvest switch) enqueues
    journals without a feed route whose last outcome is older than 90 days (`REFUSED`: 180), at most 5000 per run; a journal with no outcome is
    never due, so switching it on starts no sweep; `garrulus.discovery.feeds.exclude-hosts`
    (`GARRULUS_DISCOVERY_FEEDS_EXCLUDE_HOSTS`, default `zobodat.at`, subdomains included): nothing is fetched from them by
    lookup, discovery, templates or a registration's address (`PAGE_UNREACHABLE`), and a redirect into one is not
    followed, not even one of a site's robots.txt (the request is refused as an excluded host, nothing cached). No deploy or migration enqueues discovery.
  - Repository layers (M6d phase 5, `layer/zenodo`, `layer/datacite`, `layer/jstage`, ADR-0013 amendment; ranks and merge
    rules in `docs/merge-ranks.md`): `DATACITE(2, 3)`, `JSTAGE(3, 2)`, `ZENODO(4, 4)`; one LIVE job per ACTIVE route of a
    harvestable journal, `HARVEST_JSTAGE=2` in the type limits (a server that sets `GARRULUS_INDEXER_TYPE_LIMITS` itself
    adds it). Base URLs are configured services (no robots.txt): `garrulus.zenodo.base-url` (zenodo.org, spaced 2 s: 30
    anonymous requests a minute), `garrulus.datacite.base-url` (`https://api.datacite.org`), `garrulus.jstage.base-url`
    (`https://api.jstage.jst.go.jp`); J-STAGE's article pages are journal-site fetches under the crawling policy
    (`garrulus.jstage.page-base-url`, `https://www.jstage.jst.go.jp`; `garrulus.jstage.page-requests-per-run`,
    `GARRULUS_JSTAGE_PAGE_REQUESTS_PER_RUN`, 50 per job in LIVE and ONBOARDING; a BACKFILL job reads every entry of an API
    page that wants its page, the budget being per API page; each work once in 180 days, `text_lookup` `JSTAGE_PAGE`). No PDF
    is fetched. Work schemes `ZENODO` (label "Zenodo", a record id, `https://zenodo.org/records/{v}`) and `JSTAGE`
    (label "J-STAGE", `<cdjournal>/<vol>/<no>/<article code>`, `https://www.jstage.jst.go.jp/article/{v}/_article`);
    DataCite records carry their DOI only. JATS abstract sources `ZENODO`, `DATACITE`, `JSTAGE`.
    - `ZENODO` route `{"community":"zoonova"}` and/or `{"journalTitle":"Basteria"}` (an AND): articles only, RDM JSON
      (`Accept: application/vnd.inveniordm.v1+json`), 25 a page, a window of 9,000 records is cut by day
      (`<page>@<day>`). A community is read through `/api/communities/<id>/records` (an unknown one answers 404: route
      BROKEN; `communities=` would silently answer all of Zenodo and is never used). A title route keeps only records
      whose `journal:journal` title has the route title's `JournalTitleKey` or cites it (", ENTOMOLOGY"); its
      verification sees the newest 25 hits only (the admin can set it ACTIVE). Plazi's citation-line description is no
      abstract. A new Zenodo version of a Zenodo-DOI-only record may create a second work (known limit).
    - `DATACITE` route `{"prefix":"10.48716"}` or `{"client":"…"}`, optional `urlHost` (shared prefix), `types`
      (default `JournalArticle`, `Text`), `query`; cursor paging of the DOIs updated in the window; a cursor that does
      not move ends the job normally (WARN).
    - `JSTAGE` route `{"cdjournal":"venus"}`; ERR_001 (HTTP 200) means no hits: an unknown code fails verification and
      breaks the route, an empty year is probed over all years and ends the job DONE. The abstract and date come from the
      article page; the Japanese title is ORIGINAL only when the page declares `ja`. Its WebAPI terms (read 2026-12-10,
      `docs/m6d-dev-check.md`): non-commercial use needs no application; "Powered by J-STAGE" linked to J-STAGE is
      required (a work J-STAGE saw shows it beside "Sources", and the Attributions page `/attributions`, linked from the
      footer, credits J-STAGE with its terms and every other data source, one heading and paragraph each in alphabetical order, without a "Powered by" line); information from the API may not be stored on a server for 24 hours or more (Art. 3.5), which the layer
      does, so it stays off on garrulus.app (`GARRULUS_LAYERS_JSTAGE_ENABLED=false`) until that is resolved.
  - Seed and one-off for the research's routes (2026-12-09): the end of `routes-seed.tsv` (`SeedRoutesFileTest` holds every
    row to the indexer's route rules); `scripts/m6d-research-journals.sh [--dry-run]` (`GARRULUS_URL` and `ADMIN_TOKEN`
    from the environment only; `--dry-run` prints the calls and needs neither) adds the journals Garrulus lacks (ISSN
    ones by `POST /api/admin/sources`, a 409 is "known"; the five without ISSN with their route) and queues
    `SEED_ROUTES`; run it once after the deploy with Markus's go-ahead, and `SEED_ROUTES` again once the `ADD_SOURCE`
    tasks have run.
  - HTML layer (M6e, `layer/html`, V22, ADR-0014): journals that publish only on their own web pages (no Crossref, OpenAlex,
    feed, OAI) are read by one small Java class each, a `SiteAdapter` bean in `layer/html/sites`; the framework (`HtmlLayer`,
    `HtmlVisit`, `HarvestHtmlHandler`) does scheduling, the crawling policy, state, breakage checks and the hand-over to
    works. `Layer.HTML(5, 5)` ranks with `FEED` (`docs/merge-ranks.md`), JATS abstract source `HTML` (rank 1, "any other
    source"); the work's provenance label is "Journal website". **No routes are seeded**: the adapters ship unused, every
    route is an admin act after a live look. Route config `{"adapter":"<id>"}` plus an optional `"base"` (the site's
    address, a public http(s) URL, overriding the adapter's default; for tests and a moved site); `web` checks only the
    form of the id (`[a-z0-9-]`, 2 to 40 characters) and `base`, the indexer fails an unknown id ("unknown adapter: x").
    The five adapters (id, site, revisit, newest issues read again, cadence the quiet check expects): `kr-coleoptera`
    (Koleopterologische Rundschau, kr.coleoptera.at: `/volumes` then a volume page, one `article` per paper, heading split by
    regex, PDF, abstract when the site has it; 7 days, 2, 12 months), `taiwania` (taiwania.ntu.edu.tw: the inline JSON of
    `/allissues`, an issue page for the article ids and per article the RIS export, which carries the Airiti DOI and the
    abstract with italics, asked only for articles the route does not hold (`SiteContext.known`, the DOI is the PDF's file
    name); 1 day, 2, 4 months), `amm-biol` (Acta Musei Moraviae, ammbiol.com: the archive's tiles, a `li` per
    paper with PDF and full abstract, bilingual titles verbatim; 14 days, 2, 12 months), `bishop-op` (Bishop Museum Occasional
    Papers, hbs.bishopmuseum.org: one cumulative page that is listing and only issue, oldest first, entries are text segments
    read by regex, found again by their PDF; 7 days, 1, 12 months) and `bje` (Belgian Journal of Entomology, srbe-kbve.be:
    the year pages linked from the home page's menu, `h3` sibling pairs, PDF only; 7 days, 2, 6 months). Two newest issues
    are read again so that a paper added late to the issue before the newest is still found. An entry without
    DOI, article URL and PDF URL is not stored (`HtmlEntries.toHarvested` is null: it could not be found again); titles are
    cleaned by `TitleText.clean` (italics dropped, as for every layer), abstracts keep `<i>` through `FeedAbstracts.toJats`;
    no licence is set (closed), so the PDFs, `PdfCandidate` origin `HTML`, go to `pdf-closed` through the PDF route (the
    Bishop and BJE adapters have nothing else to read, their dev check waits for it). Identity needs no new code: DOI,
    `URL` identifier (article URL, else PDF URL) and `WorkUpsert`'s title rule within the journal.
    - Switches and properties: `GARRULUS_LAYERS_HTML_ENABLED` (`garrulus.layers.html.enabled`, true; false also turns the
      handler off), `GARRULUS_LAYERS_HTML_CRON` (`garrulus.layers.html-cron`, `0 0 7 * * *` UTC, behind the harvest
      switch: one LIVE `HARVEST_HTML` job per ACTIVE route of a harvestable journal, `HARVEST_HTML=2` in the type limits; the
      job's `from` matters only while the route holds none of the listed issues, below), `GARRULUS_HTML_PAGES_PER_RUN` (`garrulus.html.pages-per-run`, 50 requests for
      issue pages and their follow-ups per job page; the listing, read again by each page, is not counted; a job goes on
      with a continuation at the next issue, its position JSON `{"next","failed","fresh","held"}`).
    - The visit (one job, `HtmlLayer.page`): a LIVE job does nothing before the UTC day `revisit` after the last visit (no
      request; `html_route.last_visit`; it is due on that day, not that instant, so a daily cron does not slip a tick). It
      reads the listing (conditional with `source_route.http_etag`/`http_last_modified` only through `ctx.listing`, which
      only Bishop uses: a 304 ends the visit, route ok, failure count unchanged; the other four read their listing with
      `ctx.page`, because their issues grow while the listing stays the same; every page is cached for the visit, so reading
      a page twice costs one request), then: `LIVE` reads the newest `reread` issues and the issues listed above the topmost one
      the route holds that it does not hold (an issue below it that it does not hold is history, the backfill's; holding
      none, the onboarding window); `ONBOARDING` the issues dated on or after the job's `from` (120 days; a partial date
      reaches to its last day) and always the newest; `BACKFILL` every issue not read before from `garrulus.first-year`
      on (undated ones too). The rollout, `ROUTE_BACKFILL` and `RouteLifecycle` treat the route like every other layer's:
      the onboarding pass queues `ROUTE_BACKFILL` only for a journal without an OpenAlex id, so for a journal with one an
      admin queues `ROUTE_BACKFILL {"sourceId":n}` once the route is ACTIVE (else the site's history is never read).
    - State (V22): `html_route` (listing count, last visit, last new issue, failed visits) and `html_issue` (issue key,
      label, url, first seen, last read, entry key to content hash, candidate keys the adapter could not parse), both
      cascading from `source_route`. Only entries whose key is new or whose hash changed become works (an unchanged entry
      writes nothing; the same key twice in an issue is one entry); the issue row is written after the works.
    - Expectations (`Expectations`, `ExpectationCheck`), held to every issue read: minimum entries (not asked of the newest
      issue of a listing of several, which may still be filling up, e.g. a new KR volume with its first paper; the issue
      before it, read again, is held to it; the only issue of a listing, Bishop's, keeps it; stored entries an adapter
      skipped as known count toward it), no entry without a
      title, author and link fill (0 = the site has none, not checked), parse rate over the new candidates (from 5 of them;
      with fewer, one new parsed entry is enough; an entry with no key counts as unparsed), an entry-key pattern (Taiwania's
      DOI), and across visits the listing count never decreasing (`ExpectationCheck.listing`; a failed listing check keeps
      the old count). Parse rate 0.9 for all but Taiwania (0.95); AMM tolerates one stray title-less `li` that way. An
      issue that fails stores **nothing** (no work, no `html_issue`) and makes the visit failed; the other issues go on.
    - Breakage: a failed LIVE or ONBOARDING visit puts its first reason into the route's `last_error` and clears the
      listing validators (the next visit reads again); the second failed visit in a row makes the route BROKEN and writes
      the admin notice `HTML_ADAPTER_BROKEN` (key `html-broken:<route>:<day>`); a visit without failure resets the count
      and stores the validators. A BACKFILL job only sets `last_error` (old issues may be laid out differently): it
      never counts toward BROKEN nor touches `html_route` or the validators. A crawling-policy refusal (robots.txt,
      `search=no`) makes the route BROKEN as for any layer, `ROBOTS_UNAVAILABLE` defers, a 5xx, 429 or no answer is an
      outage that defers the job; a 4xx on the listing fails the job like any error (attempts, then BROKEN). A 4xx inside
      one issue (its page, a page it needs such as Taiwania's RIS) or a link there that is no URL fails only that issue,
      like an unmet expectation (`HtmlLayer.issueFailure`): the visit goes on with the other issues and counts as failed,
      and a BACKFILL notes it in `last_error` and reads the rest. A TDM reservation is only recorded (only the PDF route
      stops). `HTML_ADAPTER_QUIET` (key `html-quiet:<route>:<yyyy-mm>`,
      at most one a month): no new issue for 1.5 times the adapter's cadence. The visit counts as fresh (sets
      `last_new_issue`) when a new issue appeared **or** an issue stored an entry key new to it (the cumulative pages of
      Bishop, BJE, AMM and KR's current volume grow in place), so only a site that publishes nothing looks quiet. The
      notices are mailed like the other admin notices.
    - `VERIFY_ROUTE` of an HTML route (`HtmlLayer.verify`, a dry visit: nothing stored, no validators): the adapter exists,
      the listing is not empty and the newest issue yields at least one entry that passes the expectations (when it has
      fewer than the minimum and is not the only issue, the issue after it is read and held to all of them; a 4xx inside
      the issue is the reason); refusals as for a feed. A passing verification **resets `html_route`** (listing count null, failed visits 0; last visit and last
      new issue stay): a site whose listing legitimately shrank must be revivable. The admin ACTIVE override does not reset it.
    - Coverage monitor and layer health count the layer like the other route layers (no zero-yield FAILING without a DONE run).
    - Adding an adapter: a `@Component` implementing `SiteAdapter` in `layer/html/sites` (id, `defaultBase`, `revisit`,
      `reread`, `expect`, `issues`, `entries`) built on the kit (`layer/html/kit`: `Groups`, `Fields`, `Dates`, `Markup`,
      `Pages`, `Ris`, `InlineJson`, `PartialDate`, `Links`: every link URL comes from `Links`, never a raw `absUrl` or
      `URI.create`, which refuse a space or a bracket; an adapter never builds an HTTP client, it reads through the
      `SiteContext`, whose `known(entryKey)` says what the route stored of the issue being read), synthetic fixtures under `indexer/src/test/resources` (the real site's element structure, invented
      titles, authors and abstracts; never a real page, all these sites are rights reserved), a unit test with `FakeSiteContext`
      and a test of its expectations; no route, no seed. Never fetched and no adapter: Australasian Journal of Herpetology,
      Folia Conchyliologica, Zoological Systematics (they refuse automated clients), Entomotaxonomia (TDM), Studies and
      Reports (TLS chain), ZOBODAT, whole-issue-PDF sites, Google Sites (`docs/research/2026-12-09-html-adapter-sites.md`).
  - Crawling policy (M6d, `http/CrawlPolicy` in `PoliteHttp`, ADR-0013): every request to a host that is not a configured
    service or a `garrulus.http.trusted-hosts` entry and not OAI-PMH or the Pensoft channel (feeds, homepages, article pages,
    Magtech sites, `JournalPage`, PDF downloads and DOI landing pages; every redirect hop) obeys that host's robots.txt (RFC 9309, crawler-commons, agent token
    `garrulus`), read once a day per scheme, host and port (memory and `crawl_host`). 2xx: its rules; 3xx left over and 4xx:
    all allowed; 5xx, 429 or no answer: `CrawlRefused` `ROBOTS_UNAVAILABLE`, asked again after 1 hour, treated as an outage
    (task deferred 30 minutes without an attempt, route unchanged, never BROKEN). A disallow is `ROBOTS` and a route meeting
    it is BROKEN ("robots.txt disallows …"). `Crawl-delay` is honoured, capped at 60 s; without one a journal site gets at
    least `garrulus.crawl.min-delay` (`GARRULUS_CRAWL_MIN_DELAY`, 5s) between requests; `garrulus.crawl.host-delays`
    (`GARRULUS_CRAWL_HOST_DELAYS`, empty; `host=duration,...`, e.g. `onlinelibrary.wiley.com=1s`) sets other hosts, and a
    configured `garrulus.http.min-interval.<host>` is never lowered. Opt-outs: `Content-Signal` `search=no` (robots.txt
    group for `garrulus` or `*`, or a response header) refuses (`SEARCH_OPT_OUT`; the route is BROKEN and
    `source_route.opt_out` reads "search=no", shown on the admin pages); `ai-train=no` and `tdm-reservation: 1` (header or
    HTML meta) are only recorded in `crawl_host` (`content_signal`, `tdm_reserved_at`), metadata and abstracts are still
    harvested and mined, but the PDF route asks no host with a reservation (any scheme or port, `tdmReservedHost`) and
    also reads each origin's TDMRep file (see "PDF route"). `PoliteHttp.checkCrawl`, `observeMeta` and `tdmReserved` are the entry points; a failing
    `crawl_host` read or write is logged and the policy goes on from memory.
  - `URL` identifier (M6d, scheme `URL`, label "Web page"; `identifier=URL:<value>`): the landing page URL normalised by
    `WebUrls` (lower-case scheme and host, default port, fragment, `utm_*`, `af`, `rss`, `source=rss`, `ref=rss` and the
    trailing slash dropped). Feed items and OAI records whose `dc:identifier` is a landing page (not a PDF or an OJS
    listing page) carry it; Crossref and OpenAlex do not. It is a weak match: it joins works only within one journal
    (`WorkIdentifierMapper.findWorkIdsInSource`) and never works with different DOIs. A record that also carries a strong
    identifier (OAI, MAGTECH, DOI, ...) joins a URL holder only with the same title (equal `TitleKey`s, or two titles
    without a key equal apart from case; `WorkUpsert.sameTitle`), so a shared OAI `dc:identifier` never merges two
    articles; a URL-only record (a DOI-less feed item) joins the holder whatever its title.
  - Coverage monitor (M6): `GARRULUS_LAYERS_COVERAGE_CRON` (`garrulus.layers.coverage-cron`, `0 30 6 * * *` UTC, not
    behind the harvest switch) enqueues `COVERAGE_CHECK {"day":"<yesterday>"}` (key `coverage-check:<day>`; admin may
    enqueue any day, a rerun overwrites that day). It writes `layer_health` (OK/DEGRADED/FAILING per layer and day) and
    `source_layer_coverage` (28-day sightings and misses per journal). Yield and misses count LIVE-origin works only:
    works of a snapshot backfill or an onboarding pass never count, but a sighting written days after its LIVE work's row, or an
    onboarding pass that sights an existing LIVE work, does add yield on its day (never a miss). A miss is a LIVE work another layer created 3 to 17 days before the
    day (`work.first_seen_at`), in a journal the layer serves (OpenAlex: harvestable sources with an OpenAlex id;
    Crossref: harvestable sources with an ISSN; OAI, Magtech, Feed, Europe PMC: sources with an ACTIVE route of it; BLR none),
    that the layer never saw; a work the layer created itself is no candidate. A layer turning
    FAILING logs a WARN (no mail yet). Thresholds `garrulus.coverage.{fail-days=2, yield-ratio=0.5, miss-share=0.30,
    miss-baseline=0.10}` (env `GARRULUS_COVERAGE_FAIL_DAYS`, `_YIELD_RATIO`, `_MISS_SHARE`, `_MISS_BASELINE`).
    `GET /api/admin/status` adds `layers` (last 7 days), `routes` (layer, status, count) and the 28-day `contribution`
    (first-found and only-found per layer, also `contributionByCountry`, which the admin Layers page no longer shows), as of the last coverage check: the check
    stores them in `layer_contribution` for LIVE works created in the 28 days up to its day, and the endpoint
    reads the newest stored day. A zero-yield day counts for FAILING only with a DONE run that day. The check also writes
    `feed_lead` (V16, one row per day): over LIVE works first seen in the 28 days up to its day, `works` that `FEED` saw
    before Crossref and OpenAlex, `median_hours` and `p90_hours` of the lead, and `only_feed` (works only `FEED` found, 14
    days after their first sighting); `GET /api/admin/status` returns the newest as `feedLead`, the Status page shows it.
  - `GARRULUS_HARVEST_OUTAGE_DELAY` (30m): a harvest or onboarding page that meets an outage is enqueued again after
    this delay instead of failing.
  - Placeholder deposits: a record whose title is a publisher's stand-in (`TitleText.isPlaceholder`: "Title Pending",
    optionally with a number; Meat and Muscle Biology mints DOIs as "Title Pending 26137" dated 10 years ahead) is not
    yet a record of the article. Every harvest skips it (OpenAlex pages, Crossref before its OpenAlex lookup, the
    layers, the snapshot backfill) and none merges it: when only OpenAlex still has the placeholder, Crossref's
    metadata goes in and the re-check treats OpenAlex as not found. The real deposit is indexed again by Crossref (and
    updated in OpenAlex) and comes in as a new work. V7 deleted the placeholder works stored before.
  - Abstract top-up (M6c, `content/topup`, ADR-0010): after the full-text routes, for a work still without an abstract,
    Europe PMC (keyless; `GARRULUS_TOPUP_EUROPEPMC_ENABLED`, `garrulus.content.topup.europepmc.enabled`, default
    true), Springer Nature Meta (`SPRINGER_API_KEY`, free, blank = off; `GARRULUS_TOPUP_SPRINGER_DAILY_CAP`
    100, `api_usage` `SPRINGER_META`), SciELO (`GARRULUS_TOPUP_SCIELO_COLLECTIONS`, `<doi prefix>=<collection>`,
    default `10.1590/=scl`; the PID is the Crossref `alternative-id` of the DOI, the article must carry the same DOI; also asked for parallels and the declared language), CiNii Research (`CINII_APPID`, free,
    blank = off; only abstracts flagged `allow`). Each service at most once in 180 days per work (`text_lookup`; outages
    and spent caps are not remembered; a NO_TEXT work that met either gets the delayed recheck). Base URLs
    `garrulus.content.topup.{springer,scielo,cinii}.base-url`. OAI JATS (`OAI_JATS`) is the first full-text route
    for journals with a `jats` OAI route; it asks nothing with `GARRULUS_LAYERS_OAI_ENABLED=false` or for a CEASED
    journal. A TEI newly reported by OpenAlex re-resolves a
    work (`RESOLVE_CONTENT {"tei":true}`, REPROCESS) at most `GARRULUS_CONTENT_TEI_RECHECK_PER_DAY` (200) a day.
  - PDF route `PDF` (M6d phase 3, V20, ADR-0013 amendment; `content/pdf`): the article PDF, read by a local GROBID, in
    `RESOLVE_CONTENT` after every structured route (OAI JATS 0, Pensoft 1, PMC 2, Europe PMC 3, the paid OpenAlex TEI 4;
    `PdfRoute` is `@Order(5)`) and before the institutional route; free, no keys. Off without `GARRULUS_GROBID_URL`
    (`garrulus.content.pdf.grobid-url`, blank, one WARN; run the lightweight CRF image bound to 127.0.0.1 as for gnfinder,
    `docker compose --profile grobid up -d grobid` locally on 8070) or with `GARRULUS_CONTENT_PDF_ENABLED`
    (`garrulus.content.pdf.enabled`, true). Properties: `garrulus.content.pdf.max-bytes` (104857600; a larger body is
    read no further, `TOO_LARGE`; it replaces the global response cap for that request, mind the heap with
    `RESOLVE_CONTENT=10` downloads of that size), `download-timeout` (`GARRULUS_CONTENT_PDF_DOWNLOAD_TIMEOUT`, 5m: one
    download, headers and body, every hop and retry, is cut off past it and the candidate is `DOWN`, no refusal),
    `grobid-timeout` (`GARRULUS_CONTENT_PDF_GROBID_TIMEOUT`, 5m: GROBID not done with one PDF by then marks it
    unreadable for that version, `UNREADABLE`; only connection refused, other I/O failures, 503 and a failing
    `/api/version` are outages, and an interrupt is one too and never marks a PDF), `daily-cap`
    (`GARRULUS_CONTENT_PDF_DAILY_CAP`, 5000 downloads a UTC day for works not of origin `BACKFILL`, `api_usage` `PDF`) and
    `backfill-daily-cap` (`GARRULUS_CONTENT_PDF_BACKFILL_DAILY_CAP`, 5000 for `BACKFILL` works, `api_usage`
    `PDF_BACKFILL`; stored copies count in neither; spent: the candidate is `CAPPED`, nothing is asked and the task goes
    on without the PDF, `PDF_PENDING` asks it again a day later), `host-refusals` (5), `sync-cron`
    (`0 10 6 * * *` UTC, `-` = off; `GARRULUS_CONTENT_PDF_SYNC_CRON` by relaxed binding), `pending-cron`
    (`GARRULUS_CONTENT_PDF_PENDING_CRON`, `0 40 6 * * *` UTC, `-` = off, behind the harvest switch) with `pending-per-run`
    (`GARRULUS_CONTENT_PDF_PENDING_PER_RUN`, 2000), `max-store-bytes`
    (`GARRULUS_CONTENT_PDF_MAX_STORE_BYTES`, blank = no cap; bytes or a size such as `5TB`: both trees together; reached,
    the route asks nothing, defers a day and writes the admin notice `PDF_STORE_FULL`, one a day), and
    `landing.{enabled,daily-cap,doi-base-url}` (below). `GrobidPdfClient` lives in `content/pdf` (moved from
    `content/institutional`; the institutional route keeps its own `GARRULUS_INSTITUTIONAL_GROBID_URL`).
    - Candidates (`work_pdf_link`: work, URL, origin, licence, repository flag, `last_try`, `outcome`) come from every
      layer in the transaction of the work's write (`PdfLinks.add`: URL normalised by `WebUrls`, over 2000 characters
      skipped): origins `OPENALEX` (every location's `pdf_url`; V20 also seeded the `best_oa_url` that is a PDF), `CROSSREF`
      (`link[]` of type application/pdf), `OAI` (a `dc:identifier`/`dc:relation` that is a PDF or an OJS galley, still never a
      `URL` identifier), `EUROPEPMC` (`fullTextUrlList` pdf; the by-DOI probe adds none), `FEED` (enclosures and links),
      `PAGE` (a page's `citation_pdf_url`, whatever the licence), `MAGTECH`, `ZENODO` (`files.entries` of mime pdf, else
      `<record>/files/<key>?download=1`), `DATACITE` (`contentUrl`), `LANDING`; J-STAGE gives none. A snapshot-backfill
      work gets candidates only when the backfill inserts it. A work merge moves them (`MergeWorksHandler`).
    - Order of tries: open licence (the candidate's, else the work's) first, then repository copies, then the rest,
      `LANDING` last. GROBID's version is asked first (cached an hour, forgotten at once when a conversion is refused or
      lost: connection refused, 503): GROBID down is an outage and nothing is downloaded, not even a landing page. Not asked at all, outcome recorded: a host with a TDM reservation recorded for
      any of its origins (per host name, whatever the scheme or port: `TDM_RESERVED`; also a redirect hop onto one is
      never sent, and a reservation first seen on the PDF answer discards the bytes), a URL the origin's TDMRep file
      reserves (`TdmRep`, `http/`: `/.well-known/tdmrep.json` read before the first PDF or landing request to an origin,
      once a day per origin, in memory and `crawl_host` (`tdmrep_status`, `tdmrep_body`, `tdmrep_fetched_at`, V21), through
      `PoliteHttp` under the crawling policy, at most 64 KB; the first rule whose `location` matches the decoded path and
      query decides, `*` any characters, a final `$` the end, case-sensitive; `tdm-reservation` 1 reserves, another value
      than 0/1 is unset; a file whose first rule is `/`, `/*`, `*`, `/*$` or `*$` with 1 marks the host TDM-reserved, so
      the sweep deletes its closed PDFs; 404, other 4xx, an unparseable file, robots.txt or `search=no` refusing it, a
      body over 64 KB, a refused redirect or an unknown host: no reservation; 5xx, 429, no answer, a file not complete
      within 60 s (`garrulus.http.tdmrep-timeout`, headers and body) or robots.txt
      unreadable: that candidate is `DOWN`, remembered an hour in memory; configured and trusted service hosts are not
      asked) or with
      `pdf_skip_until` (`HOST_SKIPPED`: `crawl_host.pdf_refusals` reaches `host-refusals` in a row, 401/403/429 or a 2xx
      HTML page, a 404 is none; skipped 30 days). `ROBOTS` and `SEARCH_OPT_OUT` come from the crawling policy. Other
      outcomes: `STORED` (downloaded and stored, not converted yet: GROBID went down after the download; a later run
      converts the stored copy and sets `OK`), `OK` (converted), `NOT_PDF` (not 2xx and `application/pdf` or a body
      starting `%PDF-`), `DOWN` (5xx, no answer, past `download-timeout`, `ROBOTS_UNAVAILABLE`, the TDMRep file
      unavailable: tried again, and when every candidate asked was down the route is an outage, 30 minutes), `CAPPED`,
      `TOO_LARGE`, `FAILED`, `UNREADABLE` (GROBID 500/204 or not done within `grobid-timeout`), `NO_TEXT` (TEI without a
      paragraph). A candidate tried within 30 days is skipped, except `DOWN` and `CAPPED` ones. `work_pdf.final_url` (V21)
      keeps the URL that served the PDF when a redirect led elsewhere. Configured service hosts (Zenodo, Europe PMC, PMC, ...) stay exempt from the crawling policy for
      PDFs too, so their TDM header is not read. As for the other non-last-resort routes an outage (GROBID down, all hosts
      down, store full) defers only a reprocess; a live work resolves at abstract level and comes back through the daily
      `PDF_PENDING` (its stored, unconverted PDF, or its `DOWN`/`CAPPED` candidates a day later) or the rechecks.
    - Store (`PdfStore`, under `garrulus.blobs.dir`): `pdf-open/<sha[0:2]>/<sha256>.pdf` only when both the licence it
      was fetched under (the candidate's, else the work's; `work_pdf.licence`) and the work's own are open
      (`LicencePolicy.isOpen`), else `pdf-closed/` (the indexer only; `web` never serves, links or reads it); next to each PDF
      GROBID's TEI `<sha256>.<grobid version>.tei.xml.gz` (and an `<sha>.<version>.unreadable` marker), so TEI of a closed
      PDF is closed too. A stored PDF is never downloaded again, and its TEI is used before GROBID: the current
      version's, else the newest kept of another version; GROBID reads a stored PDF only when it has no TEI at all (and
      not again for a version that marked it unreadable), so one PDF shared by several works costs one call. **A new
      GROBID version re-runs nothing**; only `PDF_REGROBID` does. The answer is `FetchedContent("PDF", "TEI", tei, ...)`
      under the governing licence (the fetch licence when both are open; else the work's when it has one that is not
      open; else the fetch licence when that is not open; else none), for a stored copy too:
      `RESOLVE_CONTENT` keeps the TEI and document as blobs for an open licence and spools the document otherwise;
      provenance label "PDF (GROBID)". Removing all closed PDFs is deleting the `pdf-closed` folder by hand: a missing file
      is never an error, and a work whose CLOSED row's file is gone is never fetched again (no candidate, no landing
      read, no GROBID; it keeps its names), while an OPEN row whose file is gone is repaired from the candidates. A work
      merge does not move such a CLOSED row (nor the younger's candidate of its URL): it deletes them. A copy between the
      trees keeps the file's modification time.
      GROBID `/api/version` answering 5xx or no answer is an outage; a 4xx or an answer that is no version switches the
      route off until restart (one WARN).
    - Landing fallback (`LandingPdf`, `garrulus.content.pdf.landing.enabled` `GARRULUS_CONTENT_PDF_LANDING_ENABLED` true,
      `daily-cap` `GARRULUS_CONTENT_PDF_LANDING_DAILY_CAP` 2000 landing pages a UTC day, `api_usage` `PDF_LANDING`,
      `doi-base-url` `https://doi.org/`, property only): only for a LIVE work (origin not `BACKFILL`) with a DOI and **no
      candidate at all** (a work whose named links all failed never tries it), once in 180 days (`text_lookup`
      `PDF_LANDING`, found or not). The DOI is resolved and the landing page read like any journal page (robots.txt, the
      crawling policy, TDM and `search=no` honoured, a relative `citation_pdf_url` resolved against the host that answered);
      a link found is stored as origin `LANDING` and tried last. The landing host's TDM reservation (any scheme) or its
      TDMRep file reserving the page stops the read (no candidate); an unavailable TDMRep file is an outage. doi.org is
      no trusted service: it is crawled like any site with the 5 s `garrulus.crawl.min-delay`, so
      `GARRULUS_CRAWL_HOST_DELAYS=doi.org=1s` is the recommended deploy setting. Robots/opt-out/404/no link are recorded
      as asked; 5xx, I/O and `ROBOTS_UNAVAILABLE` are not (the route counts as down). A spent landing cap ends the route
      for that work without full text (no wait); the work's rechecks come back to it.
    - Tasks: `PDF_STORE_SYNC` (`{}`, daily by `PdfScheduler`, not behind the harvest switch, REPROCESS, key
      `pdf-store-sync:<date>`; admin may enqueue it): moves a stored PDF and its TEI to the tree its work's current licence
      says (`work_pdf.store`; a file several works share is copied until the last row has left) and deletes the CLOSED PDFs,
      rows and TEI of hosts that now carry a TDM reservation (matched by host name against the URL asked and
      `final_url`, whatever the scheme or port); a missing file leaves the row (one INFO line counts moved, copied,
      deleted, missing). `PDF_PENDING` (`{"limit":n}`, default `pending-per-run`, at most 10000; daily by `PdfScheduler`
      at `pending-cron` behind the harvest switch, key `pdf-pending:<date>`, or by admin): `RESOLVE_CONTENT
      {"workId","freeOnly":true}` at REPROCESS (key `resolve:pdf:<id>`) for at most `limit` works that are not `FULLTEXT`
      and have a candidate never tried, or one `DOWN` or `CAPPED` last tried more than a day ago, or a stored PDF with no
      TEI at all and no unreadable mark of the current GROBID version (checked on disk); works not of origin `BACKFILL`
      first, then by id; no continuation (the next run reads what is still due). It needs GROBID's version: down defers
      it 30 minutes, without a GROBID URL it queues nothing. **The first catch-up after the deploy only with Markus's
      go-ahead** (the cron is behind the harvest switch). `PDF_REGROBID`
      (`{"afterId":0,"batch":200}`, admin only): for stored PDFs without TEI of the current GROBID version (and not marked
      unreadable for it; checked on disk without reading the TEI) runs GROBID, stores that TEI (the old one stays; a PDF
      not done within `grobid-timeout` is marked unreadable and the batch goes on) and enqueues `RESOLVE_CONTENT
      {"workId","reprocess":true}` at REPROCESS (key `resolve:regrobid:<workId>:<version>`) for every work holding that
      file; GROBID down defers 30 minutes without an attempt; without a GROBID URL it is a WARN and a no-op.
    - Status: `GET /api/admin/status` reports `pdf`: `stores` (per tree `OPEN`/`CLOSED`: `files` by distinct sha256 and
      `bytes`), `bytesLast30Days` (a file several works share once), `usageToday` (`PDF`, `PDF_BACKFILL`, `PDF_LANDING`
      calls) and `hosts` (the 20 hosts with most candidates tried in 30 days: `tried` = outcomes other than
      `HOST_SKIPPED`, `TDM_RESERVED` and `CAPPED`, `ok`, `refused` = `ROBOTS`, `SEARCH_OPT_OUT`, `skipped` =
      `TDM_RESERVED`, `HOST_SKIPPED`); the Status page shows them as "PDF store" and "PDF hosts, last 30 days". A closed folder's
      size is the number to watch against `max-store-bytes` (GBIF's NFS: about 5 TB is fine, Markus 2026-12-09).
  - Institutional route `INSTITUTIONAL` (M6c, University of Copenhagen subscriber TDM APIs): **off**,
    `GARRULUS_INSTITUTIONAL_ENABLED` (`garrulus.content.institutional.enabled`, false) plus the allow-list
    `GARRULUS_INSTITUTIONAL_PUBLISHERS` (`ELSEVIER`, `WILEY`; empty). **Switch it on only after the KU library has
    confirmed in writing which licences permit text and data mining for this use** (and whether Garrulus counts as
    research under the EU TDM exception, DSM Art. 3; spec "Institutional access"). Elsevier needs `ELSEVIER_API_KEY`
    (+ `ELSEVIER_INSTTOKEN` outside the KU IP range); Wiley needs `WILEY_TDM_TOKEN` and a local GROBID
    (`GARRULUS_INSTITUTIONAL_GROBID_URL`) for its PDFs, else it is not loaded (WARN). Daily caps
    `GARRULUS_INSTITUTIONAL_{ELSEVIER,WILEY}_DAILY_CAP` (500, counted in `institutional_fetch`). It runs last in
    `RESOLVE_CONTENT`, and only when every earlier route answered (not after one was down or waited for its budget);
    only for DOIs of an allowed publisher, licence not open, no other full text, not answered within
    `garrulus.content.institutional.refetch-after` (365d) and not FAILED (e.g. a body over the size limit) within 30
    days (a reprocess re-fetch asks again); `freeOnly` does not skip it (no cost per call). Every request is a single
    attempt, audited in `institutional_fetch` (work, DOI, publisher, API, status, bytes, outcome) and counted
    against the cap; 429/5xx/IO or GROBID down defers the task 30 minutes, a full cap to 00:05 UTC, a busy publisher
    lock 5 minutes. A 401, or `garrulus.content.institutional.max-consecutive-403` (5) 403s in a row (rows marked
    REFUSED_SYSTEMIC, which block nothing), turns the publisher off until restart. Its text is closed (spool, finder,
    purge), its abstracts are never stored. `GET /api/admin/status` reports `institutional` (per publisher `today`,
    `last30Days`).
- `indexer` matching and index (ADR-0005):
  - `GARRULUS_CLB_BASE_URL` (`https://api.checklistbank.org`): the XR (`GET /dataset/3LXR`) and name matching, not
    throttled. A CLB outage defers `MATCH_NAMES`/`XR_CHECK` 30 minutes without using an attempt. When
    a single match call fails (after the HTTP retries, or with a 4xx), the same match endpoint and release are probed
    with `Animalia`/kingdom: probe ok → the name is at fault, placed `NONE` (not cached, WARN) and the work goes on;
    probe fails retryably → outage; probe 4xx → ordinary failure (attempts, `DEAD`). More than 3 names at fault in one
    task → the whole task is deferred as an outage and nothing is written.
  - A task deferred by an outage that was first enqueued more than 24 hours ago is logged as a WARN on every deferral.
  - `GARRULUS_SPOOL_MAX_AGE` (14d) bounds the spool; it is purged daily at 05:30 UTC.
  - Europe PMC by DOI (`EuropePmcProbe`, ADR-0012): the Europe PMC route, the PMC route and the Europe PMC abstract top-up
    read one answer per DOI from `europepmc_probe` (V12). A DOI without a fresh answer is asked together with up to 19
    DOIs of the next due `RESOLVE_CONTENT` tasks (`DOI:"a" OR DOI:"b"`, `resultType=core`, one batch at a time), so
    www.ebi.ac.uk gets about one search per 20 works at its 200 ms spacing. Answers are kept
    `GARRULUS_CONTENT_EUROPEPMC_PROBE_TTL` (3d, below the 7-day re-check) and purged daily at 05:40 UTC; a miss only
    when its page was complete; Europe PMC's abstract only for a work that had none. A work without a DOI is searched
    by PMCID, and the top-up asks by PMID only when the DOI's answer has no abstract.
  - PMC bucket first (ADR-0012 amendment, 2026-12-11): the `PMC` route (`pmc-oa-opendata` on S3, spaced 25 ms, three
    requests an article) runs before `EUROPEPMC`, so Europe PMC's `fullTextXML` is fetched only for what the bucket
    lacks. It takes any PMCID (`PmcidResolver.anyPmcid`: the work's, else the probe's, open access or not; the bucket's
    listing is the test) and stores one the bucket holds on the work. When the probe meets a retryable problem (Europe
    PMC held down, 5xx, a timeout), the PMCID comes from NCBI's PMC ID Converter (`NcbiIdConverter`,
    `garrulus.ncbi.idconv.base-url`, `GARRULUS_NCBI_IDCONV_ENABLED` true, `NCBI_EMAIL` blank = no `email` parameter;
    `pmc.ncbi.nlm.nih.gov` spaced 350 ms; batched like the probe, up to 100 DOIs, answers kept in memory for an hour,
    never in `europepmc_probe`); when that fails too, Europe PMC's problem propagates. The fallback says nothing of open
    access, so the Europe PMC route still meets Europe PMC's outage itself. Service register id `NCBI_IDCONV`.
  - Layer health (`garrulus.coverage.*`, properties and `GARRULUS_COVERAGE_*`, start values to tune after a month):
    `fail-days` 2 (failed run days), `zero-fail-days` 3 (zero-yield days, counted only on days with a DONE run whose
    expected yield, the median of that weekday over 8 weeks, is at least `zero-yield-min-expected` 3.0; quiet days are
    transparent, a day without a DONE run breaks the streak), `yield-min-median` 14 (the 7-day yield ratio rule applies
    from this weekly median), `yield-ratio` 0.5, `miss-share` 0.30, `miss-baseline` 0.10. `garrulus.public-url`
    (`GARRULUS_PUBLIC_URL`, `http://localhost:5173`) is the link base of admin notices. A layer turning FAILING, still
    FAILING after 7 days and OK again after failing writes an `admin_notice`; `garrulus.layers.oai.max-long-restarts`
    (3): an ONBOARDING/BACKFILL OAI pass restarts a day later at most that many times after losing its resumption token
    again, the next loss makes the route BROKEN and writes a `ROUTE_RESTART_CAP` notice (the count resets on the route's
    last page and on a passing `VERIFY_ROUTE`).
  - `GARRULUS_STATS_CRON` (`0 30 4 * * *`): nightly `REBUILD_STATS` (ubiquity, taxon stats) at `LIVE` priority, which
    then enqueues `CATEGORISE_SOURCES` (taxonomic focus, disciplines and the journal levels, see "follow state and journal levels"). `XR_CHECK` runs daily at `0 0 6 * * *`. Neither is behind the harvest switch.
- `indexer` lifecycle and backfill (ADR-0007):
  - `GARRULUS_CLB_MATCH_PARALLELISM` (8): parallel CLB match calls inside one `XR_PREMATCH` task.
  - `garrulus.xr.max-lost-share` (0.05, property only): the XR gate refuses a release that loses more than this
    share of the keys matched in the current one.
  - `GARRULUS_DICTIONARY_DIR` (blank = off): directory of `dictionary-<xrKey>.bin`. `BUILD_DICTIONARY` builds the file
    of a new release there from `GARRULUS_XR_ZIP_URL` (default
    `https://download.checklistbank.org/col/xr_latest_coldp.zip`) and the in-process finder reloads it. With an empty
    directory the indexer builds the current release's dictionary at start (about 1.4 GB), and `FIND_NAMES` waits
    (30 minutes, no attempt) until it is ready. The build runs inside the indexer: check its `-Xmx` against the
    dictionary build's peak heap before the GBIF deploy. `GARRULUS_XR_ZIP_READ_TIMEOUT` (5m): a zip download silent
    that long is broken off and deferred as an outage.
  - `garrulus.finder.rollout-on-start` (true, property only): at start, a changed finder `configHash` enqueues
    `REPROCESS_NAMES {"all":true,"rollout":hash}`; the first start only records the baseline. After a dictionary
    bootstrap the finder was not ready at start, so restart once before changing the finder config (else that start
    becomes the baseline and the change is not rolled out). Two rollouts that overlap both run in full.
  - `GARRULUS_SNAPSHOT_BASE_URL` (`https://openalex.s3.amazonaws.com`): the free OpenAlex snapshot;
    `GARRULUS_SNAPSHOT_READ_TIMEOUT` (5m): a works file silent that long counts as broken off (the task fails and
    reads the file again).
- `indexer` ISSN-L and the candidate registry (M6b, Task 5): `REFRESH_ISSNL` (`{}`) streams the ISSN IC zip
  (`garrulus.discovery.issnl.url`, env `GARRULUS_DISCOVERY_ISSNL_URL`, default
  `https://www.issn.org/wp-content/uploads/2014/03/issnltables.zip`, 27 MB, `…_READ_TIMEOUT` 5m) into `issn_link` in one
  transaction (COPY into a temp table, then upsert). The table is the entry whose header starts `ISSN<TAB>ISSN-L`, whatever
  its name (since 2026-12-10 the zip holds a readme `ISSN_ISSN-L_table.<date>.txt`, `<date>.ISSN-to-ISSN-L.txt` and the
  reverse table), columns after the second (a register code) are ignored; a zip without it or a table without a valid row
  is a WARN and keeps the table. **Off by default** (`garrulus.discovery.issnl.enabled`, env `GARRULUS_DISCOVERY_ISSNL_ENABLED`, false):
  the scheduler enqueues nothing and a task that runs anyway ends DONE without a call. The zip URL is the
  file the ISSN IC's "on demand" form serves (undocumented); Markus confirmed its use on 2026-12-10, and garrulus.app sets
  `GARRULUS_DISCOVERY_ISSNL_ENABLED=true` (monthly with discovery; once by hand with `REFRESH_ISSNL {}` after the switch). Without the table the `CandidateRegistry` still works and matches by plain ISSN, then OpenAlex id.
- `indexer` `DISCOVER_SOURCES` (`{"origin":"DOAJ"|"PKP_BEACON"|"PLAZI"|"COL_REFERENCES"|"BLR"|"FEED",…position}`, M6b Tasks 7 and 8; continuation key
  `discover:<origin>:<sha12 of the payload>` at the task's priority; offers to the `CandidateRegistry` go in at
  `BACKGROUND`): nothing is harvested, a discovered journal is a `CANDIDATE` until an admin promotes it. Each origin's switch
  `garrulus.discovery.<origin, lower case, hyphens>.enabled` (default true) is read on every run: a disabled origin
  ends DONE with an INFO and no call. An outage defers the task without an attempt. **DOAJ**: one page of 100 per task
  over `garrulus.discovery.doaj.lcc-codes` (env `GARRULUS_DISCOVERY_DOAJ_LCC_CODES`, comma-separated, blank =
  `QL1-991,QK1-989,QH1-278.5,QR1-502,QH540-549.5,QE701-760`, about 600 journals; Biology (General) QH301-705.5 has 482
  and is left out), position `{"code","page"}`; signal detail `{"doajId","lcc":[…]}`, raw `DOAJ_LCC` rows. **PKP Beacon**
  (one task): streams `garrulus.discovery.pkp-beacon.url` (env `GARRULUS_DISCOVERY_PKP_BEACON_URL`, default
  `https://dataverse.harvard.edu/api/access/datafile/14084919`, `beacon.tab` of doi:10.7910/DVN/OCZNVY v7, CC0, 32 MB,
  `…_READ_TIMEOUT` 5m), replaces `pkp_beacon` with every row that has an ISSN (COPY, one transaction: a broken download
  changes nothing), then offers the rows that pass the filter with a PENDING `OAI` route hint `{"base","set","prefix":
  "oai_dc","issns"}` and signal detail `{"context","records2025","oaiUrl"}`. Filter: a topic term at a word start of the
  accent-folded lower-cased context name (`garrulus.discovery.pkp-beacon.include`, comma-separated, blank = built-in
  zoolog, taxonom, entomolog, botan, mycolog, fauna, flora, natural history, museum, ... museu, museo), none of
  `….exclude` (blank = museolog, museum studies, veterinar, medic, pharmac), endpoint not unresponsive, and
  `records2025 >= 5` or a last OAI response within 365 days (a zero count alone never excludes: Zootaxa reports 0).
- `indexer` discovery from titles and BLR (M6b Task 8), all offers at `BACKGROUND`, a signal per journal (`signal_key` empty,
  or the title key for a journal found through a title). **Titles** (Plazi, COL references) are kept in `discovery_title`
  (`origin`, `title_key` = `JournalTitleKey`, `refs`, `datasets`, `detail`, `resolved_issns`, `resolved_at`) and phase 2
  (`{"origin","resolve":true,"after":key}`, 100 rows per task) asks Crossref `/journals?query=` (5 items) and takes the
  first whose title key equals the row's: found → offer with the row's detail; else only `resolved_at` is set, and a row is
  looked at again after 180 days. **Plazi** (`PLAZI`, phase 1 `{}`): `garrulus.discovery.plazi.base-url` (default
  `https://tb.plazi.org/GgServer/srsStats/stats`, 1 s per request) for the current year and the two before, summed per
  journal label (labels without a letter such as "183" skipped), `plazi.min-articles` (3) articles, detail
  `{"treatments","articles","label"}`. **COL references** (`COL_REFERENCES`, phase 1 `{}`): streams
  `garrulus.finder.xr-zip-url` (read timeout `garrulus.finder.xr-zip-read-timeout`, outages as `BUILD_DICTIONARY`),
  reads `Reference.tsv|txt|csv` (headers with or without `col:`), groups by normalised `issn` else by title key of
  `containerTitle`; groups with `col-references.min-references` (10) references: ISSN groups are offered at once, title
  groups (the `col-references.max-titles` = 2000 largest) go to `discovery_title`; detail `{"references","datasets","title"}`.
  **BLR** (`BLR`, one task, no call): `layer_unmatched` DOIs of the last 12 months by ISSN, `blr.min-dois` (2) or more
  offered, detail `{"dois","lastSeen","example"}`; `lastSeen` (newest first sighting) is the dated evidence of life.
  Switches `garrulus.discovery.<plazi|col-references|blr|feed>.enabled` (default true; `FEED` is described under Publisher feeds). `DiscoveryScheduler`
  (`garrulus.discovery.cron`, default `0 15 1 1 * *` UTC, behind `garrulus.harvest.enabled`) enqueues per month
  `DISCOVER_SOURCES` for each enabled origin of `DOAJ,PKP_BEACON,PLAZI,COL_REFERENCES,BLR,FEED` (key `discover:<o>:<yyyy-mm>`)
  and `REFRESH_ISSNL` (key `issnl:<yyyy-mm>`) only when `garrulus.discovery.issnl.enabled` is true (default false); a
  disabled origin enqueues nothing. The OpenAlex seeding (`SEED_SOURCES`, origin `SEED_TOPIC`) stays on its own cron; it now
  writes a `SEED_TOPIC` signal `{"taxonomyWorks","broadWorks","totalWorks"}`, adopts an ISSN-only candidate (sets its OpenAlex
  id) instead of adding a second row, and never re-tiers a CEASED source.
- `indexer` candidate sampling and score (M6b Task 10). `SAMPLE_SOURCE` (`{"sourceId":n}`, BACKFILL, key `sample:<id>:<yyyy-mm-dd>`;
  skipped for a CEASED or EXCLUDED source; handler off without a finder) reads the newest articles of a candidate (or of a
  followed journal, for calibration: no score) and stores **one aggregate row** in `source_sample` (`route`, `articles`,
  `with_abstract`, `names_per_article` = distinct non-OTU names per article, `species_per_article` (V27) = distinct species-level names
  (`BINOMIAL`, `TRINOMIAL`, `ABBREVIATED`) per article, `act_share`, `taxgroups` = shares of the 5
  biggest groups of up to 60 names matched in the current release through `ClbClient` + `TaxGroups`, and since V25
  `titles` = `[{"title","names","act"}]` of the articles, newest first, `TitleText.clean`ed, at most 300 characters); the
  articles are otherwise transient and nothing goes to `work`, `mention`, `name_string` or `name_match`.
  `SAMPLE_FOLLOWED` (`{"tier":"FOLLOWED"|"CANDIDATE","limit":200}`, `tier` default FOLLOWED, any other value fails the task;
  admin only, `limit` at most 5000, no continuation) queues `SAMPLE_SOURCE` at its own priority (key `sample:<id>:followed`)
  for that many random active, not ceased journals of that tier, whatever their number of works, that are due and have no
  task queued. Due: no sample of the last 365 days, or a newest sample that has articles but no `species_per_article`
  (taken before levels, so it counts as missing; a sample with no articles at all is never due again for that): the
  calibration and the level of journals the index cannot measure (ADR-0009 amendments 2026-12-12 and 2026-12-13). Queue it
  at `BACKGROUND` (ahead of the history) or `REPROCESS`, never `LIVE`: `SAMPLE_SOURCE` has no type limit. Routes in order, the first with at least 5 articles of the last 2 years wins (at most 20, newest
  first; with none the route with most articles is kept): Crossref by ISSN (`filter=issn:…,from-pub-date:…,type:journal-article`,
  `sort=published&order=desc`), an OAI route of the source (status VERIFIED or ACTIVE: **an unverified (or BROKEN, PAUSED) route's host is
  never fetched**; at most 3 pages from 2 years ago), Europe PMC by ISSN (`FIRST_PDATE`, `P_PDATE_D desc`), OpenAlex by source id
  (through the budget; a spent budget defers). A finder that is not ready or down, CLB, or any route that is down defers 30
  minutes without an attempt. The score (`CandidateScore`, 0 to 1; weights `garrulus.candidates.score.*`, properties
  only: see `application.yml`) is `0.7 * sample + 0.3 * signals` with a sample of at least 5 articles, else `0.5 * signals`;
  signals count distinct origins, Plazi `articles` and COL `references` (**summed over all signal keys** of a source), and a
  registration. `CandidateScorer.rescoreAll` recomputes every active CANDIDATE and writes only changed scores. `SampleScheduler`
  (`garrulus.candidates.sample-cron`, default `0 30 1 * * *` UTC, env `GARRULUS_CANDIDATES_SAMPLE_CRON`; behind
  `garrulus.harvest.enabled` and `garrulus.candidates.sampling.enabled`, env `GARRULUS_CANDIDATES_SAMPLING_ENABLED`,
  default true): rescoring, then `SAMPLE_SOURCE` (never for a source that already has a QUEUED or RUNNING one; the handler skips a source sampled within 365 days unless `"force":true`) for up to `garrulus.candidates.sample-per-night` (200, env
  `GARRULUS_CANDIDATES_SAMPLE_PER_NIGHT`) active, not ceased candidates and followed journals with fewer than
  `garrulus.levels.min-works` recent indexed works (their level comes from a sample), due as above (`dueForSampling`):
  registered candidates first, then followed journals, then never sampled, then by score descending.
- `indexer` `IDENTIFY_SOURCE` (`{"sourceId":n}`, M6b Task 6; queued by the registry for every new candidate, key
  `identify:s<n>`): completes the source step by step, each written at once: ISSN-L and siblings from `issn_link`;
  Crossref `/journals/{issn}` (ISSNs, the title while it is still an ISSN, a missing publisher); OpenAlex by id or
  `/sources/issn:` (id, ISSN-L, ISSNs, country, host, OA flags, raw subfields/topics; a spent budget skips the step);
  DOAJ (`GARRULUS_DOAJ_BASE_URL`, default `https://doaj.org/api/v4`; switch `garrulus.discovery.doaj.enabled`,
  env `GARRULUS_DISCOVERY_DOAJ_ENABLED`, true: its ISSNs, `in_doaj` (DOAJ alone sets it while switched on), raw
  `DOAJ_LCC`, `doaj_discontinued`, `successor_issns`, a missing country); a PKP Beacon row of its ISSNs gives a PENDING
  OAI route (`VERIFY_ROUTE` only for a followed source) unless an OAI route with that base and set exists; then `PROBE_EUROPEPMC` and the derived
  disciplines. A CEASED or deleted source is skipped; an outage defers the whole task. After every identity write
  (locked transaction) any other source sharing an ISSN, the ISSN-L or the OpenAlex id is a duplicate (`SourceFold`):
  the loser is chosen by foldability, not by age: only a `CANDIDATE` without works, without an `ACTIVE` route that has
  harvested (`last_ok`/`onboarded_at`), without admin curation (`tier_set_by`/`discipline_set_by` ADMIN) and without a
  different OpenAlex id folds (ISSNs, OpenAlex id, signals, routes, raw rows, samples, registrations, follows move;
  duplicates dropped; the loser is deleted). So a candidate folds into a followed, curated or EXCLUDED partner whatever
  the ids, and of two foldable candidates the younger into the older; when neither may fold, WARN and both stay (a held
  OpenAlex id is then not written, nor that OpenAlex answer's ISSNs). The fold's delete only removes a candidate without
  admin curation (a concurrent promotion wins; the fold's transaction fails and the task retries), and a registration
  that lands on an EXCLUDED journal counts as a direct hit (no "declined" mail). Folding runs to a fixpoint (the
  survivor's grown keys are scanned again); when the identified source is folded away, the remaining steps (DOAJ,
  Beacon, Europe PMC probe) run for the survivor, and stop when it is CEASED. `CandidateRegistry.offer` folds the same
  way after it adds keys to an existing source and names the survivor; seeding and `ADD_SOURCE` write through
  `SeedUpsert` (locked find by OpenAlex id, adoption of an ISSN-only candidate, upsert, the tier, fold). Only a lost
  database deadlock (SQLState 40P01) in identify, offer or a seed write defers the task by one minute without an
  attempt; a lock timeout uses attempts. Only offers with identity evidence (`Candidate.evidence`: DOAJ discovery, a
  title resolved by Crossref) widen a known source's ISSNs; PKP Beacon, COL ISSN groups, BLR and registrations only add
  their signal there (a PKP Beacon offer also adds its OAI route to a known live journal: PENDING, `VERIFY_ROUTE` at
  once only when followed). `Issn.normalise` rejects the placeholder `0000-0000`. Stored ISSNs are upper case in the
  hyphenated form, so ISSN lookups use the indexes.
- `indexer` `IDENTIFY_SOURCE {"registrationId":n}` (M6b Task 9; enqueued by `web` at `LIVE`, key `identify:r<n>`): a
  no-op unless the registration is `IDENTIFYING`. ISSN as given; DOI: Crossref's work (ISSNs, container title,
  publisher), else OpenAlex's source of the work, else `DOI_UNKNOWN`; URL: `JournalPage` reads the page only from public
  hosts on the ports 80/443/8080/8443 (`PublicHost` in `store`, the rule `RouteConfigCheck` uses too): its own Apache
  HttpClient with the DNS answer pinned to the checked addresses (no rebinding), redirects by hand (at most 3, every hop
  checked), status/header lines ≤ 8 KB and ≤ 100 headers, `text/html` only, at most 2 MB, one 60 s deadline for the
  whole fetch (a timer cancels it); no retries. The page is read by a linear scanner (`PageMarkup`: first 512 KB, tags
  ≤ 4 KB, 2 s budget, else `LOOKUP_FAILED`). ISSNs (at most 4) from `citation_issn`/`prism.issn`/`prism.eissn`/
  `dc.identifier` metas, else the first 3 in the text, else a Magtech path `/CN|EN/<ISSN>/`; title (≤ 500 code points)
  from `citation_journal_title` or `og:site_name`; "Powered by Beijing Magtech" or the Magtech path gives a `MAGTECH`
  route hint `{"site","issn"}`, an OJS generator meta an `OAI` hint on `<journal>/oai`; the page's feed link adds a `FEED` hint `{"url"}` (the OJS gateway `/rss`, else the first `rel=alternate` feed; only a feed on the page's own host, case and `www.` ignored, never on an excluded host or a trusted authority (R12); never a WordPress `/feed/` or `?feed=` query feed), so a registration can carry several hints, all stored PENDING and fetched by nothing before the promotion. Reasons: `DOI_UNKNOWN`,
  `ADDRESS_NOT_PUBLIC`, `ADDRESS_UNKNOWN`, `PAGE_UNREACHABLE`, `NO_ISSN_FOUND`, `LOOKUP_FAILED` (any non-outage lookup
  error; state `NOT_IDENTIFIED`). Else an offer (origin `REGISTERED`, signal key = registration id, detail
  `{"registrationId":n}`, at `LIVE`): outcome `NEW_CANDIDATE`, `EXISTING` or `CEASED`, `tier_at_identification` recorded.
  A page's ISSNs that hit more than one source or a non-CANDIDATE only add the signal to the best match (no identity
  widening, no fold). Crossref/OpenAlex outages and a spent OpenAlex budget defer.
- `indexer` routes found by registration or discovery (origin `REGISTERED`/`DISCOVERED`) stay `PENDING` and get no
  `VERIFY_ROUTE` (it skips them) until their journal is FOLLOWED; a promotion to it (admin PATCH in `web`, `ADD_SOURCE`,
  the seeding) enqueues `VERIFY_ROUTE` for the source's PENDING routes.
- `indexer` `PoliteHttp` follows redirects itself (the client is `Redirect.NEVER`; 301/302/303/307/308, at most 5,
  never https→http) and checks the start URL and every hop with `PublicHost`. Exempt are only the exact authorities
  (scheme, host, port) of the configured service base URLs it fetches (`HarvestConfig.SERVICE_URLS`: OpenAlex, CLB and
  CLB match, Crossref, Europe PMC, DOAJ, PMC, the PMC ID Converter, Pensoft (a template: trusts nothing), Zenodo, DataCite, J-STAGE's API, Plazi, snapshot, XR zip,
  ISSN-L, Beacon, the link lookups (Wikidata, IPNI, Biodiversity PMC), the top-ups (Springer, SciELO, CiNii) and the
  institutional APIs; each with its default in `application.yml`, else it trusts nothing; never `public-url`, gnfinder,
  a finder service, GROBID or LibreTranslate) and the entries of `garrulus.http.trusted-hosts` (comma-separated
  `host:port` or URL; a bare host trusts every port of it), and only while the chain never left them: a public site
  cannot redirect into a trusted local service. A source folded into a followed one gets `VERIFY_ROUTE` for its
  PENDING routes. A name that does not resolve (in the check or at connect) is looked up once more after 2 s before it
  is an unknown host (non-retryable, a route BROKEN; an outage for the fixed API hosts). The JDK client resolves again
  when it connects (DNS rebinding is a known limit, ADR-0009). In
  production list `host:port` in `garrulus.http.trusted-hosts` (env `GARRULUS_HTTP_TRUSTED_HOSTS`) only for a local
  service; a route URL equal to a trusted (dev, local) authority is fetched with trust.
- `indexer` ceased journals and disciplines (M6b Tasks 2 and 11, ADR-0009). `source.publication_status` ACTIVE or CEASED
  (`ceased_reason` STOPPED, TITLE_CHANGE, MERGED, UNKNOWN; `last_issue_year`, `continued_by`; set through the admin PATCH).
  A CEASED journal is skipped by every layer job, the harvests, sampling and identification; a batch trimmed of it while a
  cursor is in flight restarts with cursor `*`. Dormancy proposals (coverage check, `dormant_since`/`dormant_evidence`,
  active followed only) and revival proposals are shown in the admin list, never applied. Disciplines: vocabulary
  `discipline` (9 codes, `replaced_by` for retired ones) with crosswalks `discipline_mapping` (`OPENALEX_SUBFIELD`,
  `DOAJ_LCC`, `TAXGROUP`); `DisciplineService` derives them from `source_classification_raw` (first rule wins: OpenAlex
  subfields, DOAJ LCC, taxonomic focus) unless an admin set them (`discipline_set_by`). Seeding (`SourceSeeder.tierFor`)
  makes a journal that passes either topic rule `FOLLOWED` (it sets no level), else `CANDIDATE`; thresholds
  `garrulus.seed.{core-min-works=20, core-min-share=0.30, broad-min-works=30, broad-min-share=0.50,
  candidate-min-works=10}` (env `GARRULUS_SEED_*`; the names are history: the first is the taxonomy-topic rule, the second
  the wider biodiversity-topic rule).
- `indexer` follow state and journal levels (2026-12-13, ADR-0009 amendment "Following and levels", spec
  `docs/superpowers/specs/2026-12-13-journal-levels-design.md`; V26 to V28). **Two separate things.** `source.tier` is only the
  follow state, `FOLLOWED`, `CANDIDATE` or `EXCLUDED` (V26 rewrote `CORE`/`BROAD` to `FOLLOWED`, also
  `source_registration.tier_at_identification`, and removed the `tier` key from every follow's filters): it is the only thing
  that decides harvesting, so every check that read `CORE`/`BROAD` reads `= 'FOLLOWED'` (CORE and BROAD are history in
  this document). `source.level` describes a journal and is measured, never set by the follow state: `TAXONOMIC`,
  `SPECIES`, `BROAD`, `NONE` or null (never measured). Rules, the first met wins: `TAXONOMIC` acts in at least 5% of works
  (`garrulus.levels.taxonomic-act-share`, 0.05); `SPECIES` at least 1.0 species-level name per work (`species-names`);
  `BROAD` at least 0.1 names of any rank but OTU per work (`broad-names`; genera and families count, so a fossil journal is
  BROAD; 2026-12-14, was 0.2 species-level names); else `NONE`. Thresholds compare as floats (1 act in 20 works meets 0.05, and a figure
  read back from the column gives the same level). `LevelProperties` is the one reader of `garrulus.levels.*`
  (env `GARRULUS_LEVELS_*`, five rows in the README; `min-works` 20, `min-articles` 5); `web` reads `min-articles` and
  `taxonomic-act-share` (same defaults) for the calibration. They replace `garrulus.admin.proposals.candidate-*`.
  - Figures: species-level names count when `BINOMIAL`, `TRINOMIAL` or `ABBREVIATED` (`name_string.kind`, the `NameKind` name;
    uninomials, `INFRAGENERIC` and `OTU` do not), names of any rank when not `OTU` (V30 `source.names_per_work`, the sample's
    `names_per_article`), both once per work (distinct name string in the index, distinct text in a sample), and only in
    the title or abstract outside the references (`work_name.in_title OR in_abstract`, not `only_reference`); an act counts when a
    mention with an act type stands in a `TITLE` or `ABSTRACT` block (not `work.has_acts`, which also counts the body). So the
    index and a sample measure the same thing. Stored on `source`: `level`, `level_set_by` (`MEASURED` default, `ADMIN`),
    `level_measured_at`, `species_per_work`, `names_per_work`, `act_share`, `level_works` (works or articles counted), `level_basis` (`INDEX` or
    `SAMPLE`); `source_sample.species_per_article`. V28 dropped `journal_type`, `name_density`, `act_rate` and the
    `TAXONOMIC_ACT_RATE` rule (a journal is no longer TAXONOMIC because its tier was CORE).
  - Writers (`SourceMapper.writeLevel`, the level `CASE` runs only while `level_set_by = 'MEASURED'`; a pinned journal still gets
    its figures): `CATEGORISE_SOURCES` (nightly after `REBUILD_STATS`; keeps taxgroups, codes and disciplines) writes
    `INDEX` levels for every followed journal with at least `min-works` `INDEXED` works of the last 3 years (`levelBase`;
    CEASED ones too); `SAMPLE_SOURCE` writes a `SAMPLE` level from a new sample of at least `min-articles` articles (act share =
    share of articles with an act) for any candidate and for a followed journal with fewer than `min-works` such works; a smaller
    sample leaves the level, and a sample of a 20-work journal never overwrites its index level. After the index levels,
    `CATEGORISE_SOURCES` also works out every `SAMPLE`-based level again from that journal's newest usable sample (at least
    `min-articles` articles, both figures; `sampleLevelBase`), so a threshold change reaches them the next night without
    sampling again. Not measured: `level` stays as it
    was (null for a journal never measured). Leaving or never entering FOLLOWED keeps the level (a candidate's is its proposal,
    an excluded one's history); a pin stays whatever the follow state.
  - Pinning (admin): PATCH `{"level":"TAXONOMIC|SPECIES|BROAD|NONE"}` (any case; sets `level_set_by` ADMIN) and
    `{"releaseLevel":true}` (back to MEASURED, the level kept until the next measurement); both together is a 400; the journal page
    has "Pin level" and "Release pin".
  - The paid OpenAlex TEI route (`OpenAlexTeiRoute`) runs for a followed journal with `level = 'TAXONOMIC'` (was: tier CORE).
    A journal without a level, or one that falls below TAXONOMIC, gets none from then on; works already resolved are not
    resolved again. The follow check stays because a candidate's level is only a proposal.
  - Public: a repeatable `level` filter and facet on `/api/works`, `/api/sources`, the public feeds and a follow's filters (see
    "Public API"); `tier` and `journalType` are gone there (a follow filter with either key is a 400).
  - **After the deploy** levels appear without a hand step: the nightly `REBUILD_STATS` (04:30 UTC, not behind the harvest
    switch) chains `CATEGORISE_SOURCES`, which fills the index-based levels on the first night, and the nightly `SampleScheduler`
    (behind the harvest switch and `GARRULUS_CANDIDATES_SAMPLING_ENABLED`) re-samples journals whose newest sample has no
    species count, up to `sample-per-night` (200; candidates first, then small followed journals; some fall through to
    OpenAlex, so its daily budget applies). The hand steps only speed this up, each only with Markus's go-ahead:
    `CATEGORISE_SOURCES {}` brings the first night forward, then `SAMPLE_FOLLOWED {"tier":"FOLLOWED","limit":5000}` and
    `{"tier":"CANDIDATE","limit":5000}` at `BACKGROUND`. To hold the re-sampling back until he agrees, set
    `GARRULUS_CANDIDATES_SAMPLING_ENABLED=false`. Empty level filters for the first day or two are accepted.
- `indexer` identifier lookups (M6c; `LINK_WORK`, `LINK_SOURCE`): `garrulus.links.enabled` (master) and
  `garrulus.links.<name>.enabled` (default true) for `crossref openalex europepmc biodiversitypmc zenodo-blr plazi
  wikidata ipni crossref-journal bhl-doi`. Behind the harvest switch: `GARRULUS_LINKS_SOURCE_CRON` (`0 45 1 2 * *`,
  `LINK_SOURCE` for every journal monthly) and `GARRULUS_LINKS_RETRY_CRON` (`0 15 6 * * *`, due misses: tasks of
  5000 ids, at most `GARRULUS_LINKS_RETRY_PER_DAY`, 100000, subjects per entity and day; the works budget left over
  goes to listed works no lookup has seen yet). A lookup whose service is
  down or whose daily cap is spent is skipped for the rest of the task: its targets get `next_try` = the retry time
  without counting a try (`link_attempt.attempts` 0) and the next lookup and page go on; only a task in which no lookup
  could ask anything is deferred. `garrulus.links.biodiversitypmc.max-requests-per-day` (200): Biodiversity PMC
  answers about 860 KB a document and cannot be asked for less, so that lookup applies only to works with acts or from
  a Plazi/BLR journal and counts its requests per UTC day in `api_usage` (`biodiversitypmc`); when the cap is spent its
  targets wait for 00:05 UTC. A batch whose answer passes the response cap (`garrulus.http.max-response-bytes`, 50 MB;
  one huge document) is asked again one id at a time, each request counted as sent even past the cap, and an id whose
  answer alone passes it is taken as found (WARN). Base URLs: `garrulus.links.{plazi,wikidata,ipni,biodiversitypmc}.base-url`.
- `indexer` languages (M6c, ADR-0010): `garrulus.language.{min-margin=0.10, min-title-words=3, min-text-letters=100,
  min-confidence=0.80, high-accuracy=false, title-margin=0.20}` (properties only). A title's detection decides alone
  only from `title-margin`; below it the detection agreeing with OpenAlex, then the abstract's, wins. An OpenAlex
  language the detector lacks (Uzbek) is kept unless the journal's known languages lack it, and only a clear English
  detection overrides it. Lingua's confidence is max-normalised, so the margin
  over the second language is the gate; `high-accuracy` costs about 1 GB of heap. The body, when read, decides first:
  a vote of its PARAGRAPH blocks by letters (up to 20,000), its FULLTEXT confidence the winner's share, used from
  `min-confidence`, so a translated summary at the top does not decide. A title is read with its found names masked
  (`FIND_NAMES`: the finder's TITLE mentions; `DETECT_LANGUAGE`: the stored ones). After a change, `DETECT_LANGUAGE
  {"all":true}`. Titles: `GARRULUS_TRANSLATION_ENABLED` (false), `GARRULUS_TRANSLATION_URL` (blank = off),
  `GARRULUS_TRANSLATION_MODEL` (`libretranslate-1.9.6/argos`), `GARRULUS_TRANSLATION_TIMEOUT` (30s); see
  "LibreTranslate".
- `indexer` salience (properties only, no env variables; set them in `application.yml`, `.env` or as `-D`/args):
  `garrulus.salience.{title=0.40, abstract=0.20, act=0.35, heading=0.15, share=0.25, repeat=0.15, ubiquity=0.50,
  ubiquity-full-share=0.02, threshold=0.35}`. A name with salience >= threshold is a main subject of the work.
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
  `index.html`. With it, `/work/*`, `/name/*`, `/taxon/*` and `/source/*` answer that file with the page's own
  `<title>`, description, Open Graph tags, `og:url` and canonical link (`PagePnewspaperController`; an unknown id is the
  unchanged file with 404, so the SPA shows its "not found"). The file is read again when it changes. Apache proxies
  those four paths to `web` (`ProxyPassMatch` in the vhost); deploy `web` with the variable before the vhost change.
- `finder-service`: `FINDER_DICTIONARY` (required), `GNFINDER_URL`, `FINDER_CONFIG` (a JSON file of pipeline overrides),
  `FINDER_SERVICE_PORT` (8095) and `FINDER_SERVICE_ADDRESS` (default `127.0.0.1`, loopback only; `0.0.0.0` to serve
  other hosts). A text or block over 100,000 code points (`maxChunkCodePoints`) is a 413; invalid documents are a 400.
- Both apps also read a local `.env` (git-ignored, see `.env.example`) from the working or the parent directory. In
  the indexer, `garrulus.dotenv` replaces that import list; the ITs use it to read no `.env` at all.
- Port clash (for example a CLB `WsMatchingServer` on 8080 or 8081): `SERVER_PORT=9080 mvn -pl web spring-boot:run`.

## Search (Elasticsearch)

The public work search runs on Elasticsearch only (2026-12-14, ADR-0016, spec
`docs/superpowers/specs/2026-12-14-search-elasticsearch-design.md`; Markus: nothing over 1 s, goal under 100 ms, no
Postgres fallback). The cluster is the CoL one (hosts in the private deploy repo, never in this one); Garrulus creates,
writes and deletes only indices named exactly `<prefix>-v<N>-<yyyyMMdd-HHmmss>` or `<prefix>-scale-<yyyyMMdd-HHmmss>` and the
alias `<prefix>-v<N>` (`SearchSchema.ours`, prefix `garrulus.search.index`), so another installation whose prefix starts with
ours plus `-` (`garrulus-works-dev`) is never touched. Postgres stays the source of truth: the index holds nothing that
cannot be rebuilt from it.

- **What is in ES:** one document per listed work (state `INDEXED` or `NOTIFIED`), `_id` the work id, `_source` off. Work
  fields (`source`, `year`, `listDate`, `feedDate`, `codes`, `taxgroups`, `hasActs`, `hasNames`, `language`, `identifiers`,
  `actTypes`, ...), `text` (title, English title, cleaned JATS abstract else the plain one: what `work.fts` indexed),
  `names` (nested, one per `work_name` row outside the references) and `refNames` (the name ids of reference-only rows).
  No journal fields: `web` resolves `level`, `subfield`, `oa` and `country` to journal ids at query time and filters on
  `source`. `JournalFacts` holds them for the followed journals and every journal with a listed work (not the registry's
  candidates), read from Postgres by `web`'s `JournalFactsRefresh` every minute (on its scheduler, the first time at start; `web`'s
  scheduler has two threads, `spring.task.scheduling.pool.size`, so a long digest run never holds the refresh up);
  a request reads Postgres only when nothing was ever read, and a failed refresh keeps the facts it has (one WARN a minute).
  Level `''` (NONE or unmeasured, or no journal) is asked in the shorter of two equal forms, the works of no measured journal
  or those of an unmeasured journal or of none, in the filter and the facet alike. ES returns work ids; `web` loads the
  summaries by id from Postgres and keeps ES's order. `works-index.json` holds mapping and settings.
- **Served from ES** (`WorkSearch`): `/api/works` (list, total, every facet, `q`), `/api/taxa/{colId}/works`, the journal
  page's year counts, recent works and languages (`/api/sources/{id}`) and the public feeds (`/feeds/{taxon,source,name,taxgroup}/`).
  Same sort as before: `listDate` descending, then id descending (feeds: `feedDate`). Totals are exact (`track_total_hits`).
- **Stays in SQL:** name search (`/api/names?q=`), the taxon tree and the other statistics, the work detail, the private
  feeds (`hit`), and follow matching: `SearchMapper.workMatches` (with its `where` fragment) is what `HitMatcher` runs in
  `EVALUATE_HITS` on the one work being indexed, and the oracle of `WorkSearchAgreementIT` (every filter, facet and the
  paging must agree with it; `q` has fixed expectations instead).
- **Names:** alias `<prefix>-v<N>` (`SearchSchema.alias`, `garrulus-works-v1` with the default prefix), physical index
  `<prefix>-v<N>-<yyyyMMdd-HHmmss>` (UTC). `web` always searches the alias of its own `SearchSchema.VERSION`. Shards:
  `garrulus.search.shards` (5) when an index is created; replicas 1 when settled; `max_result_window` 10,100;
  `index.mapping.nested_objects.limit` 100,000 (a work over it is refused by ES, logged and listed on the admin page).
- **Outbox and sync (V33).** Triggers on `work` (insert, delete, and update of a column the document reads, when listed
  before or after), `work_name`, `mention` and `work_identifier` (statement level, one row per distinct work) fill
  `search_outbox (seq, work_id, xid, queued)`, so every writer is covered (indexer, `web` admin edits, merges, migrations). A
  position is `(xid, seq)` read only below the reader's snapshot xmin, so a slow transaction never makes a row appear below a
  cursor; a long writing transaction delays the sync by its length. `SearchSync` (indexer, `garrulus.search.sync-interval` 2s
  on its own scheduler thread `SchedulerConfig.SEARCH`, `garrulus.search.sync-batch` 1000; `garrulus.search.sync-enabled`
  false switches the sync, the bootstrap, the retirement and the two handlers off, as the indexer ITs do) reads rows after
  the LIVE index's cursor (`search_index`), takes the register's `ELASTICSEARCH` permit (held down: nothing is read from
  Postgres), builds the documents of their distinct works from Postgres (a work that is no longer listed is deleted from the
  index), writes them, then stores the cursor; a full batch loops at once. `WorkDocWriter` sends a write in bulks under
  16 MB (each document serialized once and measured; one larger than that goes alone), well below the cluster's
  `http.max_content_length`; a 413 all the same splits the bulk in half, and a single document refused with 413 is a refusal
  of that work, not an outage. It holds `SearchWriteLock` per batch (a rebuild's swap waits at most one batch), purges the
  outbox rows that every LIVE and BUILDING index under the prefix, of any schema version, has passed (the older version's
  frozen LIVE index resumes from its own cursor after a rollback), and never throws: a failure leaves the cursor, is stored
  as `search_index.last_error` and logged at most once a minute, and an outage is reported to the register as
  `ELASTICSEARCH` (30 s hold). While ES is down the outbox waits and nothing else is held up. A document ES refuses for good
  goes to `search_failure` (one row per work and index, shown on the admin page) and the cursor moves on. A change shows in
  search within about 3 s (ES refresh 1 s).
- **`SEARCH_REBUILD`** (`{}` or `{"batch":2000}`, batch at most 10000; admin, `POST /api/admin/search/rebuild`; bootstrap
  key `search-rebuild:v<VERSION>`, queued at start of the indexer when its schema version has no live index or no alias;
  continuations always at LIVE; ES unavailable defers a task 5 minutes without an attempt): never more than two copies of the
  index on the shared cluster (about 60% full). The start refuses (non-retryable) a third copy (this version and an older one both
  LIVE), a disk that the new copy would push past the cluster's low watermark (`DiskCheck`: the largest live index's
  primaries plus 20%, spread over the data nodes; admin notice `SEARCH_DISK_LOW`), and does nothing while a build runs.
  Otherwise, holding `SearchBuildLock` (JVM-local; one indexer runs) throughout, it sets FAILED any BUILDING row no task
  holds (a conditional update on the key it read: a build whose batch recorded a new key meanwhile is left alone and the
  start does nothing), deletes the indices under the prefix that are neither live, nor a build, nor the alias target, writes
  the new BUILDING row, then drops every live index to 0 replicas and creates the new index (0 replicas, refresh off; a
  failure there sets the row FAILED), and writes every listed work in id order in batches; the finish catches up through the
  outbox from the build's start (before each batch the row must still be BUILDING and the index there, else the task fails
  for good and the build is FAILED: nothing ever writes to a missing index), sets refresh 1 s, waits for green, then under
  the write lock drains the last rows, moves the alias with one `_aliases` call and marks the index LIVE (the old one
  RETIRED); then, holding `SearchBuildLock` (never with the write lock), it deletes the old index and raises the new one to
  1 replica unless a build has started; `SearchRetirement` checks and raises under the same lock. A build whose index is
  gone is FAILED with its `search_failure` rows deleted. While a build of a new schema version
  runs, the older version's index is frozen (the new indexer no longer syncs it). While a build runs, search reads single
  copies. No rollback task: a bad index is fixed by rebuilding. A rebuild within one version (better processing) needs no deploy.
- **Schema version and the two-step deploy.** `SearchSchema.VERSION` (1) is bumped by hand whenever the mapping or the
  document builder changes in a way `web`'s queries depend on. `SearchSchemaTest` pins the SHA-256 of `works-index.json`
  (and `_meta.schemaVersion` = `VERSION`), so a changed mapping fails the build until its author has decided: bump
  `VERSION`, or update the hash and queue `SEARCH_REBUILD` after the deploy. The document builder is not pinned: a
  builder change that `web` depends on needs the bump by hand. **A commit that bumps it says "search schema vN: deploy the indexer first"
  in its message, and deploys in two steps** (Jenkins `TARGET`): (1) `indexer`: it builds `v<N>` beside `v<N-1>`, which the old `web` keeps
  searching, fast but frozen; (2) when `GET /api/admin/search` shows `v<N>` live, `web`. `web` writes its version to
  `search_reader` every minute (`SearchReaderHeartbeat`); `SearchRetirement` (every minute) deletes the older version's index
  and raises the new one to 1 replica once the new `web` has been seen and no old one for 10 minutes. The first deploy
  (2026-12-15) was the same two steps, but the old `web` had no Index tab: the alias `garrulus-works-v1` on the cluster
  (`_cat/aliases`) was the signal. A `web` whose version has no alias answers search with 503 (so `TARGET=all` on a bump costs search until the
  build is live, nothing worse). A deploy that leaves `VERSION` alone is `TARGET=all` as ever.
- **When ES fails:** the search endpoints answer 503 `{"status":503,"error":"search is unavailable"}` (`ApiErrors`; the feeds
  answer 503 with no body, `FeedController`), never a reason, and the SPA shows its error state; one WARN a minute from
  `WorkSearch`. A timeout is a 503 too (`garrulus.search.timeout` 2s socket, connect 1 s; the indexer's calls use
  `bulk-timeout`, 60s, property only). A partial answer (a failed shard) is never served. Both apps start without ES (the clients
  connect lazily). There is no SQL fallback.
- **Admin:** `GET /api/admin/search` and `POST /api/admin/search/rebuild` (see the endpoint list above), the Status page's "Index"
  tab with "Rebuild search index" behind a confirmation.
- **`SEARCH_SCALE_TEST`** (`{"copies":9,"runs":20,"batch":1000,"keep":false}`, admin only, no scheduler; **only with
  Markus's go-ahead**, it writes a large scratch index to the shared cluster): refuses while a build runs and when work ids reach 1e9;
  disk-checks `copies + 1` times the live primaries (notice `SEARCH_DISK_LOW`, key `search-scale-disk-low:<date>`); writes every
  listed work `copies + 1` times (copy k under id `id + k * 1e9`) into `<prefix>-scale-<stamp>` at 0 replicas, logs works/s
  (the rate is write-only: Elasticsearch bulk time, loading from Postgres counted apart), documents, primary bytes and
  the load time; then runs the requests of `scripts/search-latency.sh` `runs` times each through a `WorkSearch` on it
  (the same names, so the two outputs compare line by line) and reports p50, p95 and max per request as INFO and the admin
  notice `SEARCH_SCALE_TEST`. The scratch index is deleted unless `keep` (and always when the test fails). The target is
  10M works and 60M names: p50 under 100 ms, every request under 1 s. The levers if one misses, in order: more shards, a
  `size: 0` request for the aggregations in the same `_msearch` (ES's shard request cache), a longer refresh interval.
- **`scripts/search-latency.sh <base URL> [runs=3]`:** times the nine requests of the spec's measured table and its chips
  against a deployed `web` (default list with its seven facets, the Insects and `hasActs` chips, `facet=mentionedIn`,
  `taxgroup=Plants` in the title, `/api/taxa/V2/works`, `/api/sources/440`, the Insects feed, `source=440` by year) with
  `curl`, prints median and max per request and exits 1 when a run took over 1 s or did not answer 200. Run it after a
  deploy: `scripts/search-latency.sh https://garrulus.app`. Only GETs, no credentials.
- **Local and tests:** `docker compose up -d db es` (Elasticsearch 9.3.0, 127.0.0.1:9200, single node, no login). ITs that
  search extend `AbstractSearchIT` (`search` module test sources): one Postgres and one Elasticsearch Testcontainer per JVM
  (`EsTestContainer`), an index prefix `garrulus-test-<random>`, the sync off; `SearchFixtures.indexAll` writes the fixture
  works through the real loader and writer and refreshes. Indexer ITs set `garrulus.search.sync-enabled=false` (the
  `AbstractPostgresIT` default) unless they test the sync.
- **V34 (later, with Markus's go-ahead, after the new `web` is out and each shown to have no other reader):** drops `work.fts`
  with `work_fts_idx`, `work_list_date_idx`, `work_list_date_named_idx` and `work_language_idx`. V33 left them in place because the
  old `web` still reads them; `workMatches` still has a `q` clause on `fts`, which goes first.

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

- Task types: `SEED_SOURCES`, `ADD_SOURCE`, `MERGE_SOURCE` (see "Merging journals"), `ONBOARD_SOURCE`, `HARVEST_OPENALEX` (`window` LIVE or SWEEP),
  `HARVEST_CROSSREF` (`date`), `OPENALEX_RECHECK`, `RESOLVE_CONTENT` (PDF tasks: see "PDF route"). Only onboarded FOLLOWED sources are harvested.
- Index task types (M3): `FIND_NAMES` (`workId`) → `MATCH_NAMES` (`workId`) → the work is `INDEXED`; `XR_CHECK` (`{}`),
  `REBUILD_STATS`, `CATEGORISE_SOURCES`, `EVALUATE_HITS` (`workId`; enqueued after a work is `INDEXED` and by `RESCORE_SALIENCE` for works with a new main subject: writes `hit` rows for matching subscriptions once per subscription, work and kind; `NOTIFIED` is unused), `RESCORE_SALIENCE` (`{"afterId":0,"batch":500,"all":false}`: recomputes salience, main subject and the work's codes/taxgroups/has_acts from stored mentions and the current ubiquity, placements untouched, continues per batch at REPROCESS; targeted at works with a name whose ubiquity penalty moved by more than 0.05 since `name_ubiquity.scored_share`, `REBUILD_STATS` enqueues it when there is one; admin `{"all":true}` rescores everything, e.g. after changing salience properties), the one-off admin `CLEAN_TITLES` (`{"afterId":0,"batch":1000}`: runs `TitleText.clean`, which the harvest applies to every incoming title (entities decoded, markup stripped, whitespace collapsed), over the stored work titles in id order, continues per batch at REPROCESS, writes only changed titles; a named work whose document changes with its title gets `FIND_NAMES` at REPROCESS) and the admin-only `FIND_PENDING` (`{"limit":n}`, default 100), which enqueues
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
- Lifecycle task types (M5, ADR-0007):
  - `FIND_NAMES` also takes `"force":true` (run the finder again on the same document; a listed work goes to the pending
    index) and `"refetched":true` (set by a reprocess re-fetch: if the text is gone again, keep the names). `RESOLVE_CONTENT`
    also takes `"freeOnly":true` (skip paid routes) and `"reprocess":true` (no free full text, or a route that failed
    for good: keep the names, write nothing; a route that is down defers it 30 minutes).
  - `REPROCESS_NAMES` (`{"afterId":0,"batch":1000,"all":false,"force":true,"source":null,"workIds":null,"yearFrom":null,
    "yearTo":null,"rollout":null}`, batch at most 10000): forced `FIND_NAMES` at REPROCESS for works the finder has seen,
    continues per batch. Does nothing without a filter or `"all":true`; `force:false` enqueues plain `FIND_NAMES`, which
    does not name an already named document again but runs its `MATCH_NAMES` again (re-placed in the current release,
    `indexed_at` set; no `ARTICLE` for a follow that matched before).
  - `MATCH_PENDING` (`{"limit":n}`, default 1000, admin): enqueues `MATCH_NAMES` for listed works whose pending index has
    no QUEUED or RUNNING `MATCH_NAMES` (its task ended DEAD, or its enqueue was swallowed by a dedup key still held).
    `XR_FINISH` runs the same sweep (up to 100,000 works).
  - `XR_SWITCH` (`{"key":k,"refuse":false,"force":false}`; `auto` is set by `XR_CHECK`): starts PREPARING for release k.
    `refuse:true` also marks the old release REFUSED (rollback hold: no automatic switch back). `force:true` skips the
    gate. A refused key is cleared by an admin switch. Refused while another switch is running (also while the last
    one is SWITCHING).
  - `XR_PREMATCH` (`{"key","gen","afterName","afterHint","batch":2000}`) → `XR_GATE` (`{"key","gen"}`) → flip →
    `BUILD_DICTIONARY` (`{"key":k}`) and `XR_REPLACE` (`{"key","batch":500}`) → `XR_FINISH` (`{"key"}`). All steps are
    chained and idempotent; do not enqueue them by hand except to recover. `XR_CANCEL` (`{"key","refuse":false}`) puts a
    PREPARING, PREPARED or gate/admin-refused release back to SEEN (or REFUSED); after the flip it is an ERROR no-op.
  - `BACKFILL` (`{"fromYear":2000,"toYear":<this year>,"files":null,"fromFile":0}`, all optional): reads the snapshot
    manifest, creates a run and one `BACKFILL_FILE` (`{"runId","idx","records"}`, never by hand) per file of the slice at
    priority `BACKFILL`. Imports articles and reviews of active FOLLOWED sources, `origin=BACKFILL`, and queues
    `RESOLVE_CONTENT`; an existing work (same OpenAlex id or DOI) is never changed. A repeated identical `BACKFILL` of a
    RUNNING run re-enqueues only the files not done (a DEAD file gets a new task); of a DONE run it starts a new run.
    A deploy (restart) during a backfill can use up attempts of the files being read; re-run the same `BACKFILL` to
    revive files that ended DEAD.
- `LINK_WORK` / `LINK_SOURCE` (M6c): `{"workId"}`/`{"sourceId"}`, `{"ids":[…]}` (at most 5000) or
  `{"afterId":0,"batch":…,"schemes":[…]}` (continues per batch). `LINK_WORK` is enqueued at `BACKGROUND` when a work is
  indexed the first time, except for works of origin `BACKFILL` (snapshot backfill, route backfills, the Crossref
  history, any layer's records older than the live window) and while no work lookup is on; the daily sweep catches
  those up (listed works without any `link_attempt` row, cursor `job_cursor` `link-untried:W`, within
  `retry-per-day`; a work no lookup applies to gets a marker row, lookup `none`). `LINK_SOURCE` after a journal's
  completion and monthly. A miss is asked again after 30 and 180 days, then never. `LINK_WORK {"afterId":0}` at
  `BACKGROUND` is an optional speed-up (after the M6c deploy or the full backfill); a new lookup back-fills with
  `{"afterId":0,"schemes":[…]}`.
- `TRANSLATE_TITLE` (M6c): `{"workId":n,"force":false}` or `{"all":true,"afterId":0,"batch":500,"force":false}` (non-Latin
  scripts first, continues per batch). Enqueued when a named work's language is not English and it has no English title;
  off (DONE, INFO) without the translation switch and URL. Stores a MACHINE `work_text` title, never `work.title`.
- `DETECT_LANGUAGE` (M6c, `{"afterId":0,"batch":1000,"all":false}` or `{"workIds":[…]}`, admin): detects the language from title,
  abstract and retained full text and decides again. By default only works whose `language_source` is null (legacy rows) or
  `UNDECIDED` are read; `"all":true` re-decides every work (after changing the detector or `garrulus.language.*`);
  `workIds` always decides the works named. `LanguageService.decide` is the only writer of `work.language`/`language_source`.
  Queue `DETECT_LANGUAGE {}` once after the M6c deploy.
- Re-indexing: a work that is `INDEXED` stays `INDEXED` and listed while a new `FIND_NAMES` result waits in
  `mention_pending` / `classification_context_pending`; `MATCH_NAMES` swaps it in one transaction, without a gap.
  A re-index gives a follow an `ARTICLE` hit only if the follow did not match the previous index (ADR-0006,
  amendment), judged at the text level that index was built from (`work.names_text_level`) and placed in the
  current release; this holds for any `MATCH_NAMES` of a listed work, with or without a pending index. An XR switch never writes a hit. The first release-based match of a 5M-work index is a large CLB load.

```
# pin the XR (first key seen), then name and index every resolved work
curl ... -d '{"type":"XR_CHECK","payload":{},"priority":"LIVE","dedupKey":"xr-check:manual"}'
curl ... -d '{"type":"FIND_PENDING","payload":{"limit":100000},"priority":"REPROCESS","dedupKey":"find-pending:manual"}'
```

```
# M5 by hand (18080, $ADMIN_TOKEN as above)
# switch to a release by key (also back to an older one); add "refuse":true to hold the old release, "force":true to skip the gate
curl ... -d '{"type":"XR_SWITCH","payload":{"key":315557},"priority":"REPROCESS","dedupKey":"xr-switch:manual"}'
# cancel before the flip, optionally refusing the key
curl ... -d '{"type":"XR_CANCEL","payload":{"key":315557,"refuse":false},"priority":"LIVE","dedupKey":"xr-cancel:manual"}'
# reprocess one journal's works with the current finder (source = source.id), then everything
curl ... -d '{"type":"REPROCESS_NAMES","payload":{"source":42,"batch":500},"priority":"REPROCESS","dedupKey":"reprocess:manual:src42"}'
curl ... -d '{"type":"REPROCESS_NAMES","payload":{"all":true},"priority":"REPROCESS","dedupKey":"reprocess:manual:all"}'
# backfill a slice: 3 snapshot files from file 10, years 2020 to 2024 (omit for 2000 to now, all files)
curl ... -d '{"type":"BACKFILL","payload":{"fromYear":2020,"toYear":2024,"files":3,"fromFile":10},"priority":"BACKFILL","dedupKey":"backfill:manual"}'
```
- `GET /api/admin/sources?tier=&active=&q=&origin=&country=&publicationStatus=&dormant=&registered=&proposal=&level=&revival=&missingRoute=&homepage=&sort=&limit=&offset=`
  lists sources as `{"total":n,"items":[…]}` (**breaking for scripts that read the old array**; limit at most 500,
  default 100; `sort` is `score` (default for `tier=CANDIDATE`; candidate score, unscored last), `title` or `id`; `q`
  finds a title containing it, an ISSN or ISSN-L with or without the hyphen, or an OpenAlex id, also as a URL, and (M6d phase 4) a web address (`http(s)://…` or one bare token with a dot,
  `SiteQuery`) finds the journals whose homepage or a route's `url`/`base`/`site` it names (scheme, `www.`, case, trailing slash
  ignored; the host alone finds every journal on it, a path finds the journal at or above it); the
  Journals page searches every tier when `q` is set and no tier is chosen; `missingRoute=<layer>` (one of the route layers, else 400) keeps
  the journals without a PENDING, VERIFIED or ACTIVE route of that layer, a BROKEN or PAUSED one counting as missing, and
  `homepage=true|false` those with or without a homepage: the page's "Without a working route" and "Has a homepage"). An item
  carries origin, country, candidate score, the origins of its signals, its newest sample, its routes by status, the
  number of registrations, its level with the figures it was measured from, and the proposals, which are shown and never
  applied: `proposal` (from the level, ADR-0009 amendment 2026-12-13: a candidate measured `TAXONOMIC`, `SPECIES` or `BROAD`
  gets `FOLLOW`, a candidate measured `NONE` `EXCLUDE`, a followed journal measured `NONE` `UNFOLLOW` (the admin chooses
  candidate or excluded); an excluded, an unmeasured or a followed journal above `NONE` has none; `proposal=true|false` (also
  1/0, yes/no, on/off; blank is none) or one value of `FOLLOW`, `EXCLUDE`, `UNFOLLOW` (any case), else 400) and `level=` (one
  of `TAXONOMIC`, `SPECIES`, `BROAD`, `NONE`, `UNMEASURED`, any case, else 400; also a key of the bulk filter). Items and the
  detail carry `level`, `levelSetBy`, `levelBasis`, `levelWorks`, `speciesPerWork`, `actShare` and `levelMeasuredAt`, the
  sample view `speciesPerArticle`. `GET /api/admin/sources/sample-stats` is the calibration:
  `{"tiers":[{tier,journals,sampled,p10..p90,withActs,levels:{TAXONOMIC,SPECIES,BROAD,NONE,UNMEASURED}}],"proposals":{FOLLOW,EXCLUDE,UNFOLLOW}}`
  for FOLLOWED and CANDIDATE: `sampled` = journals whose newest sample has `species_per_article` and at least
  `garrulus.levels.min-articles` articles, the percentiles are of species-level names per article of those samples, `withActs`
  counts them at `taxonomic-act-share`; no thresholds in the answer. The Journals page has "Level" and "Proposal" filters, a
  Level column, per-row sample titles, the "Sample calibration" table per follow state and ticked rows with "Follow", "Make
  candidate" and "Exclude": one PATCH each after a
  confirmation; with no row ticked the same buttons act on all journals of the filter, every page: `POST
  /api/admin/sources/bulk-tier` `{"filter":{<the list's query parameters as strings, no sort or paging>},"tier","expected"}`
  (`tier` `FOLLOWED`, `CANDIDATE` or `EXCLUDED`, else 400)
  sets the tier on each in a transaction of its own as the PATCH does (onboarding, route verification, feed discovery),
  skips those already at it and answers `{"changed","unchanged","failed":[{id,title,error}]}`; 409 `{"total"}` and nothing
  changed when the filter no longer holds `expected` journals, 400 for an unknown filter key or tier, more than 5000 or no
  `expected`), `dormant` (the coverage check's proposal) and `revival` (a CEASED journal with dated signs of life: a BLR `lastSeen` or a REGISTERED
  signal newer than the status change; an EXCLUDED one: a REGISTERED signal of the last 90 days; a signal's `last_seen`
  and PKP records are no evidence).
- `GET /api/admin/sources/{id}` is the detail: signals (a `REGISTERED` one with the user's note and display name),
  samples, routes, registrations, disciplines with who set them, raw classifications, status and dormancy evidence.
- `PATCH /api/admin/sources/{id}` with any of `tier` (`FOLLOWED`, `CANDIDATE`, `EXCLUDED`), `level`, `releaseLevel` (see "follow state and journal levels"), `active`, `publicationStatus` (+ `ceasedReason`, `lastIssueYear`,
  `continuedBy`), `dismissDormant`, `disciplines` (codes of the vocabulary, not retired; sets them as ADMIN),
  `releaseDisciplines` (back to the derivation) or `title` (whitespace collapsed, at most 500 code points; written with
  `source.title_set_by` ADMIN, which the monthly seeding's `upsertSeed` then keeps). `homepage` (a public http(s) URL, the route URL rule, at most 2000
  characters; JSON null or "" empties it; written with `source.homepage_set_by` ADMIN, which the seeding and `IDENTIFY_SOURCE` keep: OpenAlex's
  `homepage_url` in full, then DOAJ's, fill only an unset one). `addIssns` (valid ISSNs; one another journal holds is a 409 `{sourceId,title}`, one this
  journal holds is skipped; a new one queues `IDENTIFY_SOURCE {"sourceId":n}` in the same transaction) and `removeIssns` (as stored, no
  validation; the ISSN-L goes with it; nothing is queued). Admin ISSN edits are kept (V15 `issns_added_by_admin` / `issns_removed_by_admin`): the
  seeding (`upsertSeed`), every identity write (`updateIdentity`: identification, registry widening, folds) and a fold write
  `(incoming + kept + added) - removed` and never an ISSN-L that was removed; a fold carries both lists (and the homepage, an admin's winning) to the
  survivor, the loser's removals without the ISSNs the survivor holds (ISSN or ISSN-L). A promotion to FOLLOWED of an active, not yet onboarded source
  enqueues its onboarding (`ONBOARD_SOURCE`; for a journal without an OpenAlex id and without a PENDING, VERIFIED or ACTIVE
  route that is a 120-day Crossref `ONBOARDING` pass, key `onboard-crossref:<id>`, whose last page onboards it) and
  verifies its PENDING routes. When `VERIFY_ROUTE` marks the last PENDING/VERIFIED/ACTIVE route of such a followed,
  not yet onboarded journal BROKEN, it enqueues `ONBOARD_SOURCE` again at once. The PATCH runs in one transaction: with
  `addIssns`/`removeIssns` it first takes the indexer's identity locks (`IssnLinkMapper.lockIdentity`), then the row lock;
  otherwise the row lock comes first. A concurrent fold waits and then finds it promoted; a fold's second identity-lock
  round can still deadlock with an ISSN edit, and a PATCH that loses (40P01) answers 500. 404 for an unknown id, 400 for a bad value or no recognised field.
- Homepages (2026-12-12): `FILL_HOMEPAGES` (`{"afterId":0,"batch":200}`, batch at most 1000, admin only; continues per batch
  at its own priority, key `fill-homepages:<last id>`) fills the homepage of every journal of any tier and state that has
  none and none an admin set or emptied: OpenAlex's `homepage_url` by the journal's own OpenAlex id (50 per list call,
  budget), else Wikidata's official website (P856) of the item holding one of its ISSNs (50 journals per SPARQL query; a
  journal with two items or an item of two journals gives none; an encoded query such as `.php%3Fid%3D2` is decoded), else
  its routes without a request (`RouteHomepage`: Magtech `site`, HTML `base` or the adapter's default, the journal of an
  OJS OAI base `…/index.php/<j>/oai` or OJS feed `…/index.php/<j>/gateway/plugin/…`; not BROKEN routes, not OJS's `index`).
  The monthly Wikidata journal lookup (`LINK_SOURCE`) also writes P856 as the homepage of a journal without one. Both
  write through `setHomepageIfUnset`, never over an admin's. Queue it with `"priority":"BACKGROUND"`.
- `POST /api/admin/sources/{id}/sample` (202) queues `SAMPLE_SOURCE` with `"force":true`, key
  `sample:<id>:manual:<yyyy-mm-dd>` (a candidate or followed journal; the indexer skips EXCLUDED and CEASED ones).
- Merging journals (2026-12-11, ADR-0009 amendment, V18 `source_redirect`): `POST /api/admin/sources/{id}/merge` with `{"into":n}`
  makes `{id}` vanish into `n` (202 `{"id"}` = the task `MERGE_SOURCE {"from","into"}`, LIVE, key `merge-source:<from>`). 400 for a
  missing `into` or `into` = `{id}`; 404 for an unknown journal, and `{"mergedInto":n}` for one already merged (`from` or `into`);
  409 `{"error","into","taskId"}` when a
  merge of `{id}` is queued with another target ("a merge of this journal is already queued", `into` = that queued target) or the target is
  itself queued to be merged away ("the target journal is already queued to be merged away", `into` = the target's own queued target);
  an identical repeat is 202 with the same task id (`TaskQueue.live`). The reverse order (A to B queued, then B to C) is accepted: if B
  to C runs first, A to B follows the redirect and merges A into C. Two concurrent POSTs with different targets can both answer 202 with
  the first task's id (a seconds-wide race, known). `GET /api/admin/sources/duplicates` lists groups of two or more journals with one
  `JournalTitleKey` as `[{"titleKey","sources":[{id,title,tier,publicationStatus,issns,openalexId,homepage,works}]}]`
  (groups in which every pair of journals is marked "not duplicates" are left out; `?dismissed=true` lists exactly those; `?title=` ignores
  the marks; works counted only for the grouped ids; the Journals page's "Possible duplicates", Keep radio per group and a "Merge <removed> into
  <kept>" button per other row, "Not duplicates" per group (marks every pair of it), "Show dismissed" with "Undo");
  `POST /api/admin/sources/duplicates/dismiss` and `/undismiss` `{"ids":[…]}` (2 to 20 existing ids, 204; 400 for a bad list, 404 for an
  unknown id; `source_distinct`, V19, a<b pairs) mark or unmark every pair of them; a journal that joins the group (a new pair is unmarked)
  brings it back. `?title=` gives the group of that title (at most one, which may hold a single journal; `[]` for none; 400 for a title without a
  letter) and warns both add forms (ISSN and ISSN-less) on title blur (it never refuses); `POST /api/admin/sources` with an ISSN answers 202
  `{"id","similar":[{id,title,tier}]}` (any journal with the same `JournalTitleKey`, nothing refused) and the form says "Queued. Journals with the
  same title: …" (the add is only queued; the list is read before the task is queued, so the journal never names itself). The journal page has "Merge or successor" (one journal picker; "Continued by…", "Change successor…" once ceased, is the
  other button: one PATCH marks this journal CEASED with `TITLE_CHANGE` or `MERGED`, the last issue year, `continuedBy` and
  `removeIssns` for the ISSNs both hold (ticked by default), and a second PATCH gives an active, unfollowed successor the
  old tier when asked; both journals stay. Its "Merge…" button)
  (target by id or search, in a labelled radio group; a numeric search that finds nothing says so; a confirmation naming both journals
  with tier, status, ISSNs, OpenAlex id, works ("counting…", "unknown" on a failed read) and routes, "This cannot be undone", a swap
  button, and two warnings that never block: the removed journal has an OpenAlex id the kept one lacks, or ISSNs while the kept one has none at all ("usually
  keep the journal with identifiers"; print/online pairs do not warn), and the removed journal is followed while the kept one is not followed, inactive or CEASED ("will
  not be harvested or shown publicly, "Promote it first" for a tier that is not followed, "Activate it or change its status first" for an inactive or CEASED one)); the admin detail of a merged id is 404 `{"mergedInto"}` and the page says
  where it went. A malformed payload (no `from` or `into`) fails like any error (attempts, DEAD); only a journal that is gone ends DONE.
  - The task (`MergeSourceHandler`, `registry/`): `IdentityLocks` of both journals' keys (ISSNs, ISSN-L, OpenAlex id), row locks in id
    order (the keys include each journal's OpenAlex aliases), re-read, a second lock round for keys that changed meanwhile; then `moveWorks` (only moved, **no work deduplication**: two
    copies of one article stay two works), `SourceFold.moveAll` (signals, lookup identifiers, journal languages, `carryAdminData`,
    `moveToHolder`: routes, raw classifications, samples, registrations, coverage, sightings, follows deduplicated per user,
    `continued_by`, and redirects pointing at the loser; a route, raw classification (per scheme) or coverage row the survivor has an
    equal one of is dropped, not moved; a private feed token of the removed follow of a user who follows both is kept on the survivor's
    follow when that has none, `SourceMapper.keepFeedTokens`), `carryHarvestState` (`onboarded_at` and `crossref_history_at`: the survivor's,
    else the loser's; `last_harvested` the later), `addRedirect` (before the delete: `to_id` cascades), `deleteMerged`, and only then
    `SourceFold.fillIdentity` (`updateIdentity`: OpenAlex id, ISSNs, ISSN-L, publisher, country, host only where the survivor lacks them;
    the delete comes first because `openalex_id` is unique; ISSNs the survivor's admin removed never come back). The survivor keeps its
    title, tier, status, disciplines and curation. In the same transaction (the queue writes the same database, so a crash after the commit cannot lose them
    and a rollback leaves none): `VERIFY_ROUTE` for the PENDING routes of a followed survivor, `IDENTIFY_SOURCE` when it gained an ISSN,
    `ONBOARD_SOURCE` (key `onboard:<into>`, BACKFILL) when it is followed, active, not CEASED and still not onboarded. When `into` is
    gone but has a redirect (it was merged away since the task was queued), the merge goes into that survivor and every refusal runs
    against it (from equal to it: DONE with an INFO). Refusals end DONE (WARN/INFO, nothing changed): `from` or
    `into` gone (without a redirect), equal ids.
    A lost deadlock (40P01, also at the second lock round or after the works moved: all rolled back) defers one minute without an
    attempt. The automatic fold (`SourceFold.foldPair`) shares `moveAll`/`fillIdentity`, also repoints `source_redirect` and
    now writes a redirect from the folded candidate to the survivor (so its id resolves and gets `mergedInto`), and its INFO line counts
    signals, identifiers and other rows.
  - OpenAlex aliases (2026-12-11, V19 `source_openalex_alias`: `openalex_id` PK → `source_id`, cascade): a merge of journals that both have an
    OpenAlex id is allowed (no 409, no refusal); the removed id becomes an alias of the kept journal, and the removed journal's aliases and
    "not duplicates" marks (`source_distinct`, moved to the kept one; the automatic fold moves them too but still never merges two OpenAlex ids)
    go with it. When the kept journal is followed (active, not CEASED) and onboarded, `ONBOARD_SOURCE {"sourceId","alias":"S…"}`
    (BACKFILL, key `onboard-alias:<alias OpenAlex id>`, plus `:<pos>` on continuations; in the merge transaction) reads the alias's last 120 days, filed under the kept journal,
    without touching `onboarded_at`; when both had ids and the kept journal was not onboarded, `onboarded_at` is not taken from the removed
    one, and its normal onboarding reads `<id>|<aliases>`, frozen in the continuation payload (`"ids":[…]`, carried by every continuation, budget deferral
    and outage retry, so a merge landing mid-pagination never changes the filter under a cursor); at its last page the pass queues an alias pass
    (`onboard-alias:<alias>`) for any alias that came meanwhile and was not in the frozen list; it marks the journal onboarded first and reads the aliases after, so a merge overlapping the last page either sees it onboarded and queues the alias pass itself or has committed its alias before the read (one key, one pass). An OpenAlex id is never both an alias and a `source.openalex_id` (no trigger:
    writers find the holder through `SourceMapper.findByOpenalexId`, which also finds by alias). Aliases count wherever an OpenAlex source id
    maps to a journal or fetches its works: the live and sweep harvest (a batch holds 50 ids, own plus aliases, a journal never split; a
    resumed batch maps stored ids through aliases), onboarding, snapshot backfill, the Crossref harvest's OpenAlex lookup and the re-check
    (`OpenalexSourceIds`); the registry, seeding and identification treat an alias as the kept journal (seeding an alias writes only a
    `SEED_TOPIC` signal with `signal_key` = the alias id; `ADD_SOURCE` of an alias acts on the kept journal; identification takes an answer
    equal to the journal's own alias as its own); the seeding tiers a journal that has aliases from the sum of its own id's and its aliases'
    taxonomy, broad and total counts of the run (an id the run did not see counts 0, a kept journal the run did not see itself is tiered too, but gets no zero-count signal of its own; sums
    are made before any tiering, so the order of the OpenAlex pages does not matter; an admin-set tier is untouched), while the signals stay
    separate. The merge, fold partners, identification, adoption and `ADD_SOURCE` lock a journal's aliases with it (`IdentityLocks.lock(issns,
    openalexIds)`); the invariant rests on the `oa:<id>` lock every writer of an OpenAlex id takes. Not in sampling, `LINK_SOURCE`, the Europe PMC probe, route checks or layer health. Admin only: the source
    detail has `aliases`, admin `q` finds an alias, the journal page shows "OpenAlex aliases", the merge dialog notes that the removed id
    becomes an alias; no public API change.
  - Tasks that name a removed journal end DONE with an INFO instead of DEAD: `ONBOARD_SOURCE`, `ROUTE_BACKFILL`, `IDENTIFY_SOURCE`,
    `SAMPLE_SOURCE`, `LINK_SOURCE`, `DISCOVER_FEEDS`, `PROBE_EUROPEPMC`, `VERIFY_ROUTE` (a route the merge dropped as a duplicate; logs a WARN)
    and every layer `HARVEST_*` job (`LayerHarvestHandler.goneJob`: gone ids are dropped from `sourceIds`; a job with a route runs for
    that route, which keeps its id, under the survivor; a journal-only job whose ids are all gone, or whose route is gone, ends DONE and
    closes the `harvest_run` its earlier pages started, as does a continuation that finds its journal ceased); `HARVEST_OPENALEX` and
    `HARVEST_CROSSREF` name no journal and are unaffected. `GoneSource` words the log line ("source n is gone (merged into m)") for
    onboarding, route backfill and the layer jobs only.
  - Known limits: a merge cannot be undone; duplicate works stay (see above); the survivor's source stats (categorisation, languages)
    are stale until the nightly `REBUILD_STATS`; the Crossref history of ISSNs gained by the merge is not read unless
    `ROUTE_BACKFILL {"force":true}`; `PATCH /api/admin/sources/{id}` and the admin `discover-feeds`, `sample` and routes endpoints answer a plain 404 (no `mergedInto`) for a merged id.
- `POST /api/admin/sources/{id}/discover-feeds` (202) queues `DISCOVER_FEEDS` for the journal ("Discover now", see Feed
  discovery); the source detail carries `feedDiscovery` (`runAt`, `outcome`, `candidates`). The lookups endpoints are
  under Site lookup.
- `GET /api/admin/registrations?state=&limit=&offset=`: what users registered, newest first, with the source's current
  tier and publication status. `GET /api/admin/layers?days=28` (1 to 90): daily layer health, 28-day contribution (in
  total and by country) and the 200 coverage rows with most misses.
- `POST /api/admin/sources` with `{"openalexId":"S123","tier":"FOLLOWED"}` enqueues `ADD_SOURCE` (202). A journal OpenAlex
  does not have: `{"issn":"0253-116X","title":"…","tier":"FOLLOWED|CANDIDATE"}` (valid ISSN, title required; key
  `add-source:issn:<issn>`); a journal that already holds the ISSN is a 409 `{"sourceId","title"}` and nothing is
  queued. The indexer offers it to the `CandidateRegistry` (origin and signal `MANUAL`, key `admin`; a new journal gets
  `IDENTIFY_SOURCE`), in the same transaction writes the admin's tier and, for a journal it created or one whose title
  is still an ISSN, the admin's title; FOLLOWED then onboards as a promotion does (a route, else the Crossref pass).
  A journal with neither ISSN nor OpenAlex id (M6d): `{"title","homepage","tier","route":{"layer","config"}|null}` (title and a public
  http(s) homepage required; the route is checked as `POST /api/admin/sources/{id}/routes` does, `RouteConfigCheck.routeProblem`); a
  journal with the same `JournalTitleKey` and homepage host (lower case, `www.` ignored) is a 409 `{"sourceId","title"}`, else key
  `add-source:site:<host>:<12 hex of sha1(title key)>`. The handler inserts it directly (`SourceMapper.insertManual`: origin MANUAL,
  title, homepage and tier set by ADMIN, a MANUAL signal `admin`; the registry needs a key, so it is bypassed; a duplicate found
  again in the transaction is only logged), stores the route PENDING (origin ADMIN) and, for FOLLOWED, verifies it; no
  `IDENTIFY_SOURCE`, no Crossref pass: the route's onboarding pass onboards the journal. The Journals page has the form ("Add a journal"); a journal's page renames it ("Rename").
- Routes (M6, `source_route`): `GET /api/admin/sources/{id}/routes`; `POST /api/admin/sources/{id}/routes` with
  `{"layer":"OAI"|"MAGTECH"|"EUROPEPMC"|"FEED"|"ZENODO"|"DATACITE"|"JSTAGE"|"HTML","config":{…}}` stores the route PENDING (origin ADMIN) and enqueues
  `VERIFY_ROUTE` (202; 409 if the source has that route; 400 unless the config's `base`/`site`/`url` (FEED: `{"url":…}`, `scope` `journal`, or blank; `multi` is a 400 here ("a publisher feed belongs to no journal: add it on the Routes tab"; the bare phrase is the BROKEN reason of a journal's route), add it with `POST /api/admin/routes`; any other scope "unknown feed scope: <v>") is an http(s) URL of a
  public host: the name is resolved there, the only outbound request of `web`, and every address must be public, not
  loopback, link-local or private; single-label and unresolvable names are refused too); `PATCH /api/admin/sources/{id}/routes/{routeId}`
  with `{"status":"PAUSED"|"ACTIVE"}`. ACTIVE is an admin override: it skips `VERIFY_ROUTE`, also for a PENDING or
  BROKEN route (the journal page asks before it activates such a route). `POST
  /api/admin/sources/{id}/routes/{routeId}/verify` queues `VERIFY_ROUTE` again (202, LIVE, key `verify-route:<id>`, so a
  queued check is not doubled; 404 for a route of another journal). `GET /api/admin/routes?layer=&status=&q=&limit=&offset=`
  lists the routes of all journals, newest first, as `{"total","items"}` with the journal's id, title, tier, active flag
  and publication status (`q`: the journal title or the config text, e.g. a base URL or set; limit at most 500): the
  admin Routes tab, with Pause, Activate and Verify again. Routes are added on the journal's page. Publisher feeds (phase 6)
  have no journal: `POST /api/admin/routes` with `{"layer":"FEED","config":{"url":…,"scope":"multi"}}` (the URL passes the
  same public-host check) stores one PENDING (origin ADMIN, `source_id` null) and queues `VERIFY_ROUTE` (202 `{"id": routeId}`;
  400 for another layer or scope or a bad URL; 409 `{"routeId","sourceId","sourceTitle"}` when any `FEED` route, a journal's or
  a publisher's, reads that URL, and the same 409 from `POST /api/admin/sources/{id}/routes` when a publisher feed holds the
  URL); `PATCH /api/admin/routes/{routeId}` (`PAUSED`|`ACTIVE`) and `POST /api/admin/routes/{routeId}/verify` work for any
  route, while the per-source endpoints answer 404 for a publisher feed. The 409 compares the URL string exactly. `GET
  /api/admin/routes` lists them with null journal fields; the Routes tab shows "publisher feed" for them and has "Add a
  publisher feed".
  - OAI Dublin Core: a `dc:title` that starts with the journal's own title and a slash or colon ("Linzer biologische
    Beiträge / Synopsis of …", as epub.jku.at writes every title) loses that start (`JournalTitleKey` comparison), and
    a CC licence named in words in `dc:rights` ("CC BY 4.0", "CC0 1.0") maps like its URL.
- Unmapped licences: a record none of whose licence values maps to a code is counted in `licence_unmapped` (V5; origin
  `CROSSREF` licence URLs, `OAI` dc:rights and JATS license hrefs, `JATS` a content route's `<license>` element, `PMC`
  the bucket's `license_code`; value trimmed, whitespace collapsed, at most 300 characters; `info:eu-repo/semantics/…`
  skipped, every copyright statement one value, also "Derechos de autor …", "Авторське право (c) …" and the like; the
  first record's DOI or id as example). The indexer counts
  in memory (`LicenceMisses`, at most 5,000 distinct values between flushes) and `LicenceMissFlusher` writes every
  `garrulus.licences.flush-interval` (10m) and at shutdown, at most `garrulus.licences.max-per-origin` (2000) values per
  origin; a new value is logged once at INFO ("Unmapped licence from …"). `GET /api/admin/licences?origin=&limit=`
  (most seen first, limit at most 2000) and the admin Status page (top 50) show them: a value that names an open
  licence is a mapping to add. A value that names no licence (a publisher's terms or TDM page, a copyright notice) is
  ignored there (`PATCH /api/admin/licences` `{"origin","value","ignored":true|false}`, `licence_unmapped.ignored_at`,
  V10): still counted, listed only with `?ignored=true` ("Show ignored values"). V10 ignored the 129 values
  garrulus.app listed on 2026-12-07 and deleted those mapped since (CC0's `public-domain/cc0/` page, the JATS "Creative
  Commons Deed, Attribution 2.5, which does not permit commercial exploitation" as `cc-by-nc`, a US Government work
  as `public-domain`). Crossref licence URLs, OAI and JATS hrefs and the content routes share one parser
  (`LicencePolicy.normalise`/`isCode`/`urlCode`: CC codes, `cc0`, `public-domain` and `ogl`, the UK Open Government
  Licence in any version, from its URL, SPDX id or name; `ogl` is open by default, `GARRULUS_CONTENT_OPEN_LICENCES`
  defaults to `cc-by,cc-by-sa,cc0,public-domain,ogl,boai`; the web shows GOV.UK's OGL symbol, 41px wide as its
  guidelines ask), which also reads deposited forms such as `licenses/bync/4.0/`,
  `licenses/cc-by-nc/4.0/`, "licences" and `share-your-work/public-domain/cc0/`; V6 rewrote stored codes of the first
  two kinds ("cc-bync", "cc-cc-by-nc"). A journal policy page deposited as the licence URL maps only when listed in
  `indexer/src/main/resources/licence-pages.tsv` (page without scheme, query and fragment → code, read by hand): a
  page naming a CC licence gives its code, one granting reuse in the Budapest Open Access Initiative's words alone
  `boai` ("Open access (BOAI)", open by default); a page that only says the journal is free to read stays unmapped.
  Pages differ per journal on the same platform (the Elpub template `/jour/about/editorialPolicies#openAccessPolicy`),
  so read each one before listing it; V11 forgot the unmapped rows of the 11 pages listed on 2026-12-08.
  - Task types: `SEED_ROUTES` (`{}`, the routes of `indexer/src/main/resources/routes-seed.tsv` for the journals with
    those ISSNs), `VERIFY_ROUTE` (`{"routeId":n}`: pass → VERIFIED, or ACTIVE when the route was onboarded before or
    its journal has an OpenAlex id and is not onboarded yet; a FEED route: ACTIVE when its journal is onboarded, else
    VERIFIED; fail → BROKEN with the reason; a crawl `ROBOTS_UNAVAILABLE` defers it; a route of a layer whose `garrulus.layers.<layer>.enabled` is false is not verified: the task ends DONE with an INFO, the route stays as it is and nothing is requested, "Verify again" after switching on), `LOOKUP_SITE`, `DISCOVER_FEEDS`,
    `DISCOVER_FEEDS_ALL` (phase 4, see the feed layer), `HARVEST_<OAI|MAGTECH|FEED|EUROPEPMC|ZENODO|DATACITE|JSTAGE|HTML>`
    (a layer job, enqueued by the crons and rollout; by hand `{"scope":"r<routeId>","routeId":n,"sourceIds":[sourceId],
    "from":"yyyy-mm-dd","until":null,"mode":"LIVE"|"ONBOARDING"|"BACKFILL"}`), `ROUTE_BACKFILL`
    (`{"sourceId":n,"force":false}`: the journal's ACTIVE routes not yet backfilled in `BACKFILL` mode from 2000 to
    120 days ago, plus `HARVEST_CROSSREF_HISTORY` by its ISSNs unless it ran before (`source.crossref_history_at`);
    `force` reads both again; a job with a live page is never started twice). The history reads one publication year
    per offset listing (sorted by DOI creation), a year past Crossref's 10,000 offsets month by month; a month past
    them is cut and noted on the run's error.
  - The nightly rollout (`garrulus.layers.rollout-cron`, `0 30 0 * * *` UTC, behind the harvest switch) starts the
    `ONBOARDING` pass (120 days, `REPROCESS`) of up to `garrulus.layers.rollout-per-night` (20) VERIFIED routes of
    active followed journals (not one whose onboarding pass went DEAD since its last verification). The pass's last
    page makes the route ACTIVE; for a journal without an OpenAlex id it
    also onboards the journal (then `PROBE_EUROPEPMC`) and starts its route backfill. An OAI backfill reads the whole
    repository (no `from`), a Europe PMC backfill asks by `FIRST_PDATE`.
- `GET /api/admin/status`: task counts by type and state, work counts by state and text level, today's (UTC) `api_usage`
  rows, the last 20 harvest runs, source counts by tier, and (M5) `xrReleases` (key, alias, state, current, `keysTotal`,
  `keysLost`, `switchStarted`, `switchedAt`), `backfillRuns` (years, snapshot date, files total and done, records read and
  kept, works created) and `finderRollouts` (config hash, started, enqueued, baseline), each the newest 20, and
  `taskFlow` per task type: QUEUED `due` now by priority and `waiting` for a later `run_after` (re-checks, deferrals),
  `doneLastHour`, `doneLastDay`, `medianSeconds`/`p90Seconds` of the last hour's run times and `oldestDue` (the earliest
  `run_after` of a due task). The admin pages show one tab at a time (`?tab=` in the address; 2026-12-14): the Tasks page
  has "By type" (`tasks`, every count a link to the list), "Flow" (`taskFlow`), "Errors" and the task list; the Status page
  has Services (default), Harvest (runs, API usage, feed lead, sources by tier), Outbound HTTP (from `/api/admin/http`:
  hosts by wait plus answer time, then the content routes and top-ups with calls, hits and time), Index (works, XR
  releases, backfill runs, finder rollouts), PDFs and Licences; `/api/admin/status` is asked only by a tab that shows it.
  Only COUNT/GROUP BY queries, but they scan the whole task and work tables, which grow with the backlog: poll it every
  few minutes, not in a tight loop.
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
- `GET /api/admin/tasks?type=&state=DEAD&error=&limit=50&offset=` (state QUEUED, RUNNING, DONE or DEAD, default DEAD;
  limit at most 500): `{"total","errors","items"}`, the tasks newest first with payload, attempts, `lastError`,
  `created`, `started`, `finished`, and `errors`, the last errors of all tasks of that type and state grouped by their
  first 300 characters with every run of digits written `#` (top 30); `error=<such a key>` keeps one group. The admin
  Tasks page (`/admin/tasks`): its "Errors" tab groups them, a group opens the list tab (`?tab=list`, named after the
  state, "Dead tasks" by default) filtered by it; a link with `type`, `state` or `error` but no `tab` opens the list. DEAD
  tasks are never purged.

## Public API (`web`, no token)

`/api/works` (filters `taxon`, `name`, `code`, `taxgroup`, `subfield`, repeatable `level`, `oa`, `country`, `source`,
`yearFrom`, `yearTo`, `hasActs` (an act of the work's own, `work.has_acts`; with `taxon`, `name` or `taxgroup` the act
must be on a name of it, under the taxon, the name itself or a main subject of the group, that meets the other name
conditions (`mainSubjectOnly`, `mentionedIn`) outside the references, `actsOnNames` in `SearchMapper.xml` and `FilterQueries.actsOnNames`
in the search module, which agree (`WorkSearchAgreementIT`): the list, its facet, the feeds and `/api/taxa/{colId}/works` are
Elasticsearch queries now, the SQL is only the follow matching's; what a follow's "new names only" and the tree's `act_works` count, so a new mite
that names its host plant is no act paper of the plant; decided 2026-12-14; `actType` the same, an act of that type),
`hasNames`, `hasSpecies` (a species-level name in title or abstract outside the
references, as the journal levels count; the journal page's "Show papers" toggles and its clickable year chart use it with
`hasNames`, `hasActs` and the year, 2026-12-14), `actType`, `mainSubjectOnly`, `q`, `identifier=<SCHEME>:<value>`, repeatable
`mentionedIn` (`TITLE`, `ABSTRACT`, `BODY`; any suffices; also on `/api/taxa/{colId}/works`); `limit` ≤ 100,
`offset` ≤ 10000; repeatable `facet`; the `mentionedIn` facet gives TITLE, ABSTRACT and BODY, each the total with that part alone, ignoring the request's own `mentionedIn`, as one `filters` aggregation of three nested queries: its name conditions repeat those of the filter), `/api/works/{id}`, `/api/names?q=`, `/api/names/{id}`, `/api/taxa/{colId}/works` (`mainSubjectOnly` defaults
to true), `/api/taxa/{colId}/stats`, `/api/sources` (filter `publicationStatus`; ceased journals are listed), `/api/sources/{id}` (a merged-away id answers its survivor, with the survivor's id; likewise `/feeds/source/{id}.atom`, the `/source/{id}` link preview (canonical and `og:url` name the survivor), `/api/works?source=` and a SOURCE follow of a removed id, which follows the survivor; redirect chains collapse; a survivor that is not public (inactive, or not followed) answers 404 on `/api/sources/{id}`, the source feed and the preview, while `/api/works?source=` and a SOURCE follow resolve to it without that check; the SPA replaces the address), `/api/xr`, `/api/info` (`firstYear`),
`/api/stats/taxa` (the taxon tree, 2026-12-14, spec `docs/superpowers/specs/2026-12-14-taxon-tree-design.md`: `taxon`
= focus, `source` (a journal, all years) or `yearFrom`/`yearTo`, not both (400), `hasActs=true` (counts `act_works`, V32:
papers with an act on a name under each taxon; `false` is a 400), `all`; answers the path from the lowest
common root to the focus and the focus's children, first 20 by works; several top taxa share a root "All" with null id
and count; an unknown focus is 404; read only from `taxon_node` and `source_taxon_stats` (V31, rebuilt by the nightly
`REBUILD_STATS` with `taxon_stats`, from the current release's `name_match` classifications, synonyms no nodes) and
`taxon_stats`, never counted live; the SPA's "Taxa" tree in the search sidebar shows only while the other filters are at
most years, one journal and `hasActs=true` (`treeScope`), the journal page's always shows the journal over all years and
follows its "With nomenclatural acts" toggle; a click sets the
`taxon` filter), `/api/stats/languages` (works per language and year, `taxgroup/code/country/yearFrom/yearTo`; read from `language_stats`, as are a taxon's and a source's `languages` from `taxon_language_stats` and a live per-source count; `REBUILD_STATS` fills them), repeatable `language` filter and facet on works (`none` = undecided; the facet shows undecided as `''`), `taxgroup=none` for works none of whose main subjects has a group (the taxgroup facet counts them as `''`; the UI's "Unknown", which offers no feed or follow), `/api/vocab/taxgroup`, `/api/vocab/discipline` (`discipline` is an alias of the `subfield` filter; a retired code resolves to
its replacement). `level` (`LevelParam`; works, `/api/sources`, the four feeds as `?level=`): repeatable, any case, an exact match on the
journal's measured level, values OR-ed (`level=TAXONOMIC&level=SPECIES` is both, not "SPECIES or better"); `none` (the empty
value of the facet) selects journals with level `NONE` or none measured; an empty `level=` or an unknown value is a 400
(`unknown level X`); without it every listed work shows whatever its journal's level, and the `level` facet counts
`COALESCE(NULLIF(level,'NONE'),'')`. A follow's filter key `level` takes one value (or `none`), checked against the journal's
level when the hit is matched (`HitMatcher`). Journal items and details carry `level` (null for `NONE` or unmeasured) and
`speciesPerWork`/`actShare` in place of `tier` and `journalType`; `/api/taxa/{colId}/works` takes no `level`. The SPA's sidebar
facet "Journal level" is multi-select, the follow dialog has a "Journal level" select, and the Journals page a segmented
All/Taxonomic/Species/Broad control (All sends no `level`); the About page explains the three rules. `hasNames` (and its facet) reads `work.has_names` (V24): the work has a main-subject name outside the
references (what `mainNames` shows), set by `IndexMapper` with codes, taxgroups and `has_acts` (index, rescore, XR
placement). Absent, the API lists every work; the SPA's work list (both designs) sends `hasNames=true` unless its address
says `hasNames=all` (sidebar "Names": "Has scientific names", on by default, and "Has nomenclatural acts"). The Newspaper
front page gives its six big slots to works with acts, then works with a main name of a species or below (`isSpeciesLevel`:
the usage's rank, else the parsed one, else the binomial shape), then the newest others (`arrangeFront`). Work and journal details carry `identifiers` (scheme, label, value, url); a work detail also
`languageSource`, `titleLang`, `abstractLang` and `titles`/`abstracts` with their `kind` (ORIGINAL, PARALLEL, MACHINE: a
machine translation is always labelled). Only
`INDEXED` works are listed; taxon filters ignore names that occur only in references. The full text of a work is served
only when its content is retained (open licence). `/api/works/{id}` sends the abstract (the Crossref JATS one as plain
paragraphs, else OpenAlex's) with `abstractMentions` (stored mentions located by verbatim, like `titleMentions`) and,
when no text is served, one body `snippets` entry per name (never title, abstract or references). The act markers
("sp. nov.") are not stored: `abstractActs` and the `acts` of text blocks and snippets find them again with
`ActPatterns` (in `finder-api`), each going to the nearest name before it with that act, as `ActTagger` does. `q`
searches the title, the English title and the same abstract, JATS first (the index's `text` field, analysed like `work.fts`'s
`simple` configuration; `q` keeps `websearch_to_tsquery` words, quoted phrases, `or` and `-word`; `workMatches` still reads `work.fts`; at most 500
characters, a longer `q` is a 400: Elasticsearch's clause limit would otherwise answer it as "search is unavailable"). `/api/works/{id}` also carries `provenance`: `layers` (per harvest layer that saw the work, in the order first seen: layer, label, first seen, a record link built from the work's identifiers (null without one), roles `metadata`/`abstract`/`fulltext`) and top-level `abstract` and `fulltext`, which name a top-up or content route that is no layer (Europe PMC, PMC, ...) or a layer that has no line (e.g. Crossref for a BLR-created work); `content.source_url` is never exposed, a work stored before sightings has empty `layers`, and the work page shows it as "Sources" (hidden when `layers` is empty). Against a manual run on 18080, start Vite with a scratch config whose
proxy targets `http://localhost:18080` on another port (never edit `vite.config.ts` for it).

## Accounts and alerts (M4, `web`)

- `/api/me/**` (session; `GET /api/me`, `PATCH`, `POST /api/me/email`, `DELETE`, `/export`, `/subscriptions`,
  `/subscriptions/{id}/feed-token`, `/hits`), `/api/auth/**` (`POST /link`, `GET /config`, `POST /verify-email`,
  `POST /api/auth/logout`), `/api/unsubscribe` and ORCID under `/oauth2`, `/login`, and `/api/admin/**`. XSRF cookie only on those paths.
  Public reads carry no cache headers; `/api/me/**`, `/api/auth/**`, `/login/**` and `/api/admin/**` send
  `Cache-Control: no-store` (ADR-0006).
- Journal registration (M6b Task 9): `POST /api/sources/register` (session and XSRF) with exactly one of `issn`
  (`Issn.normalise`, a bad check digit is a 400), `doi` (≤ 300 characters) or `url` (http(s), a host, no user info,
  ≤ 2000 characters) and an optional `note` (≤ 500); body ≤ 8 KB (413); the 21st within 24 hours is a 429, and so is any
  registration once all users together made `garrulus.registration.daily-cap` (200, env
  `GARRULUS_REGISTRATION_DAILYCAP`) in 24 hours ("paused for today"; not locked, parallel requests may pass it by a
  few); deleting the account deletes the `REGISTERED` signals of its registrations; the same
  input again while one is identifying or identified answers that registration's id. `web` stores the row (`IDENTIFYING`), enqueues
  `IDENTIFY_SOURCE {"registrationId":n}` and answers 202 `{"id":n}`; no outbound call. `GET /api/me/registrations`
  (newest first, 100), `GET`/`DELETE /api/me/registrations/{id}` (another user's is 404; DELETE sets `WITHDRAWN` and
  deletes its `REGISTERED` signal, the source stays). `status` is read from the source's current tier: `COVERED`,
  `CANDIDATE`, `DECLINED`, `CEASED` (plus `IDENTIFYING`, `NOT_IDENTIFIED`, `WITHDRAWN`).
- Taxgroup (works search, `/feeds/taxgroup/`, TAXGROUP follows and hits) counts main-subject names only, with or without `mentionedIn`; a TAXGROUP follow ignores `mainSubjectOnly` (decided 2026-11-24).
- Feeds: `/feeds/{taxon,source,name,taxgroup}/<id>.atom[?mentionedIn=TITLE&mentionedIn=ABSTRACT|BODY][&hasActs=true]` (public; the same part and acts filters as `/api/works`; empty value = anywhere) and `/feeds/s/<token>.atom` (private, per follow).
- Admin: `POST /api/admin/digests/run` with `{"userId":n}` and the admin token sends that user's digest now.
- Dev sign-in: `docker compose --profile mail up -d mailpit` (SMTP 1025, UI http://localhost:8025) and
  `spring.mail.host=localhost`, `spring.mail.port=1025` in `.env`. Vite listens on 127.0.0.1:5173 (it proxies `/api`,
  `/oauth2`, `/login`, `/feeds` with `changeOrigin: false`, so the `Host` header stays; a scratch config may point at
  18080 but keeps 127.0.0.1:5173). For ORCID, open the SPA at `http://127.0.0.1:5173` and set
  `GARRULUS_PUBLIC_URL=http://127.0.0.1:5173`: production ORCID rejects `http://localhost` redirect URIs but accepts
  `http://127.0.0.1:5173/login/oauth2/code/orcid`. ORCID allows one public client per person; Garrulus shares the
  existing client registered for Blixa for now.

## Evaluation (`eval`)

Run the CLI after `mvn -B -DskipTests install` with `mvn -q -pl eval exec:java -Dexec.args="<command> ..."`; `--help`
on any command lists its options.

- **Prerequisites:**
  - A running native gnfinder for the gnfinder and pipeline finders (`GNFINDER_URL`, default
    `http://localhost:8778`; see "gnfinder").
  - The COL dictionary for pipeline, mode B and tune: `--dictionary <file>` or `FINDER_DICTIONARY`.
- **Dictionary** (not committed): `build-dictionary --xr https://download.checklistbank.org/col/xr_latest_coldp.zip
  --out eval/work` writes `eval/work/dictionary-<releaseKey>.bin` (format v2, about 46 MB).
  Rebuild it for a new XR and after a format change; an old format fails with a message saying so.
- **Corpora** (committed): `eval/corpus/pensoft` is the silver set (300 CC-BY articles, 100 dev / 200 test, rebuilt by
  `rebuild-pensoft`). `eval/corpus/curated` holds the manifest and the hand-fixed gold `gold.jsonl.gz` (imported
  2026-11-18 by `ls-import --out eval/corpus/curated/gold.jsonl.gz` from the Label Studio project "Garrulus curated": 111
  documents, 860 names, 109 acts, 21 main-subject names).
  - `ls-export` writes the Label Studio tasks (`eval/work/curated-tasks.json`, not committed). Its pre-tags are the union
    of italics, gnfinder and pipeline, rejected pipeline candidates included, each region scored (judge score, else
    1.0). It needs gnfinder and the dictionary.
  - `ls-export --min-score 0.1` (default) leaves out name pre-tags scoring below 0.1 (rejected common words such as
    "The"). Pipeline acts are pre-tagged too: an `Act` region with its `act_type` and an `act_of` link.
  - `curated-add-acts` added the ACTS stratum on 2026-11-15 (12 documents, 2 dev): act-rich excerpts of three CC-BY PDFs
    (GROBID, `--pdf path|docId|doi|licence|language|source`) and one abstract with act markers per journal (`--journal
    S…[:lang]`). It appends to `manifest.tsv` and `eval/work/curated-picks.jsonl.gz` and writes the new picks alone to
    `eval/work/curated-picks-acts.jsonl.gz`, for `ls-export --picks … --out eval/work/curated-tasks-acts.json`.
  - `eval/corpus/live` (2026-12-02, `live-select`, see its `README.md`): 196 title-and-abstract documents drawn from what
    https://garrulus.app indexes (`--api`), one per journal, English and zh/es/fr/de/pt/ru, rebuilt as production reads
    them (Crossref JATS italics kept). Test is random and kept untouched; dev is the most uncertain third of a random pool.
    It writes the manifest, `eval/work/live-picks.jsonl.gz` and the Label Studio tasks `eval/work/live-tasks.json`, which
    also pre-fill Authorship and Context regions and production's main subjects. Texts that may not be stored come back
    from `eval/work/live-cache`, else from the API and Crossref (docId `garrulus:<work id>`).
  - `ls-import` infers what the annotation leaves out, unless `--strict` is given (explicit values always win):
    an Act without act_type gets its type from `ActPatterns` (plus "nom. rest." as STAT_REV, "<higher rank abbrev> n." as
    HIGHER_NOV); an Act without an `act_of` relation links to the nearest Name ending before it in the same block, with no
    other Name or Act in between and at most 80 code points of gap; a Context without ranks text and rank word gets
    "rank: Name" pairs, else names split on ":" or "," ranked by the COL dictionary (`--dictionary` or `FINDER_DICTIONARY`),
    then suffix rules, else UNRANKED. Every inferred value is listed in `eval/work/ls-import-inferred.tsv` (docId, region id,
    kind, region text, value, gap); check it after each import. Failures of all tasks are reported together.
  - The curated gold also has authorships: an `Authorship` region belongs to the `Name` right before it (spaces,
    commas, `*`, `+`, `\` and linked `Act` regions may lie between, "Bacillidae* subcl. n. Cavalier-Smith"). Reports on the
    curated corpus add an `authorship` row (matched spans only, whitespace ignored); other corpora have none.
- **Runs:** `run --finder italics|gnfinder|pipeline|remote:<url> --corpus eval/corpus/pensoft --split dev|test --mode A|B`
  (`--match STRICT|OVERLAP`, `--doc-level`, `--label <variant>`).
  - Reports land in `eval/reports/{date}-{finder}[-{label}]-{corpus}-{split}-{mode}-{match}[-doc].md` plus `.json`, and
    are committed. The JSON holds the names counts per document (`namesByDocument`); span reports also count `absorbed`,
    the missed gold names lying inside a longer candidate (accepted or rejected).
  - `compare --base <report.json> --new <report.json>` gives the names F1 difference of two runs on the same documents
    with a 95% interval (paired bootstrap over documents, `--iterations 10000`, `--seed 42`) and a verdict (better, worse,
    no significant difference).
  - `tune`, `train-judge` and `llm-judge` start from the defaults with `FINDER_CONFIG` merged in, like `run`.
  - `build-lexicon --xr <XR zip> --geonames <dir> --out <file>` builds the finder's lexicon resource of author surnames
    (authorship columns of the XR, seen twice) and one-word places (GeoNames cities1000, admin1/admin2 codes,
    countryInfo; download them from https://download.geonames.org/export/dump/). The config key `lexicon` names the
    resource (`lexicon-v2`); a rebuilt resource gets a new name, which changes the configHash. A word that is the uninomial
    of an accepted COL usage (genus or higher) is in neither list (else a genus such as Rana or Rosa would be blocked).
  - `gap --corpus <dir> --split dev|test [--finder <name>]` counts the gold names whose first word (all caps read as
    "Carabidae") the COL dictionary knows as neither genus nor uninomial, abbreviations apart, and with `--finder` how
    many of those that finder finds with the exact span (mode A).
  - `gold-suspects --corpus <dir> --split dev,test [--high 0.8 --low 0.2]` lists where the judge (defaults plus
    `FINDER_CONFIG`) and the gold disagree strongly: confident candidates no gold name touches (UNTAGGED), confident
    candidates overlapping a gold name with another span (BOUNDARY), gold names the judge firmly rejects (DOUBTFUL), into
    `eval/work/gold-suspects.tsv` (`--out`), and which features mark the untagged ones (a silver corpus's conventions).
  - `gold-fix --corpus eval/corpus/curated [--annotated <LS export>] [--dry-run]` applies the hand fixes listed in
    `<corpus>/gold-fixes.tsv` (add, remove, respan, authorship; spans named by text and occurrence, never offsets) and
    writes the gold back; run it after every `ls-import` of that corpus. With `--annotated` (the Label Studio export the
    gold came from, e.g. `eval/work/ls-export-curated.json`) a document whose OpenAlex text changed since the annotation
    is rebased onto the new text (`GoldRebase`; lost spans and new text are printed) instead of being left out of every
    run. Applied 2026-12-02: 67 fixes (names inside classifications, Darwin Core fields, spans) and 11 rebased documents,
    860 to 912 names; the curated test is 80 documents again (71 since OpenAlex changed 9 of its abstracts).
- **Mode B** (PDF path):
  - Start GROBID with `docker compose --profile grobid up -d grobid` (`GROBID_URL`, default `http://localhost:8070`).
  - `fetch-pdf --corpus eval/corpus/pensoft` fills `eval/work/pdf/`: per document the PDF, GROBID's TEI and the source
    URL. PDFs come from the PMC open data copy on AWS when there is one (identical in spot checks (MD5)); pensoft.net is the fallback
    and is throttled to a few KB/s.
  - `run --mode B` reads that cache, fetches what is missing, and always scores names per document. With
    `--cache-only` it skips uncached documents instead, so all finders score the same set. Skipped documents are listed
    in the report.
- **Salience tuning:** `tune-salience --corpus eval/corpus/curated --split dev [--report eval/work/salience-tuning.md]`
  runs the pipeline finder (needs gnfinder and the dictionary), builds the salience inputs per document with the
  indexer's code (ubiquity 0) and searches title, abstract, act, heading, share, repeat and threshold by coordinate
  descent (two starts: the defaults and flat 0.2 weights; grids 0 to 0.5 and 0.20 to 0.60) for the best micro F1 of main-subject
  names against the curated labels (documents with at least one label only). It prints `garrulus.salience.*`
  overrides; copy them into `indexer/src/main/resources/application.yml` by hand. A document with only TITLE/ABSTRACT blocks counts as abstract-only.
- **Tuning stage hand-over** (fixing the gold, import, baselines, tune, tune-salience, rescore): `docs/tuning-stage.md`.
- **Trained judge (M7, `docs/m7-judging.md`):** `train-judge --corpus eval/corpus/curated --corpus eval/corpus/pensoft
  --mode-b --test` fits every judge weight and the bias by logistic regression on the dev candidates (mode B from the PDF
  cache, GROBID running) and prints the overrides for `pipeline-defaults.json`; a feature no training candidate has
  keeps its weight. The threshold comes from held-out predictions (5 folds by article, so mode A, mode B and the `#abs`
  variant of one article share a fold): of the thresholds within one bootstrap standard error of the best held-out F1,
  the one nearest 0.5 (the curve is flat around its top). Also `--split dev,train` (with `eval/work/pensoft-train`, see
  `eval/corpus/pensoft-train-manifest.tsv`), `--abstracts` (abstract-only targets), `--balance` (every target weighs
  the same) and `--by-corpus` (every weight gets a shared copy and one per corpus, curated or Pensoft, so Pensoft's
  tagging conventions stay in its copy; the curated judge is printed). `llm-judge ... --overrides-file <file> --model <ollama model>` measures a local Ollama model
  (`--ollama`, default `http://localhost:11434`) deciding the trained judge's gray zone (`--low 0.2 --high 0.8`);
  answers are cached in `eval/work/llm/`. `run --finder pipeline` merges the JSON file `FINDER_CONFIG` into the defaults,
  to compare judges on the same documents. A curated abstract whose OpenAlex text changed since its annotation is left
  out with a warning.
- **Tuning:** `tune --corpus eval/corpus/pensoft --split dev --modes A,B` is a grid search over the judge threshold and
  weights.
  - It prints the best overrides; copy them into
    `finder-core/src/main/resources/org/catalogueoflife/garrulus/finder/pipeline/pipeline-defaults.json`. That changes
    the finder's `configHash`.
  - Tune on dev only; reports quote test. Mode B is in the objective because GROBID TEI has no italics (ADR-0002).
- **ITs:**
  - `GnfinderClientIT` runs in every `verify`.
  - `GrobidIT` is excluded unless `-Pgrobid` is given, because the GROBID image is 1.2 GB.
- **Never commit** `eval/work/` or `eval/reports/OVERLAP/`.

## Modules

- `finder-api`: `NameFinder` SPI, the document model and its JSON contract `finder-api.yaml`, and the act marker
  table `ActPatterns` (also used by `web`).
- `finder-core`: `PipelineNameFinder` (built by `PipelineFactory`), the generators (gnfinder client or our own
  dictionary-free `ShapeGenerator` (SHAPE, off in the defaults: measured as a gnfinder replacement and not adopted,
  ADR-0011 and `docs/replace-gnfinder-results.md`), COL dictionary, suffix, markup), the stages, the judge SPI, the JATS/TEI converters
  and `RemoteNameFinder`. `NameShape.follow` is the name grammar the dictionary, italic and SHAPE generators share
  (subgenus also after an abbreviated genus, interposed qualifiers cf./aff./nr./gr., infrageneric ranks sect./ser./subg.,
  named hybrids ×). Judge evidence beyond the generators: context (`Citations`, initials, group and rank words, act
  markers, classification parentheses, example cues), `DocumentEvidence` (the word vouched for elsewhere in the document,
  or written in lower case there) and the `Lexicon` of author surnames and places. `OtuIdentifierGenerator`
  emits BOLD BINs and UNITE SH codes as certain `NameKind.OTU` mentions (`hints.scheme`) that bypass merge, parser and judge;
  the eval scorer counts them apart from names. `AllCapsNames` handles all-caps text, where gnfinder reads every word as
  a uninomial ("PEGANUM HARMALA" as Peganum and Harmala): a COL genus-epithet pair is joined into one binomial, and a
  multi-word name found in mixed case elsewhere in the document is copied (`hints.caseFrom`; the copy takes its source's
  outcome and is never judged on its own). Title case is not handled.
- `finder-service`: thin HTTP wrapper exposing `/v1/find` (plus `/find/text`, `/find/jats`), reusable by CLB and Blixa.
- `search`: the Elasticsearch side of the work search, used by both apps (`org.catalogueoflife.garrulus.search`): `SearchProperties`,
  `SearchSchema` (version, alias and index names), the clients (`SearchConfig`), the documents (`doc/`: `WorkDocLoader` builds
  them from Postgres, `WorkDocWriter` writes bulks), the queries (`query/`: `WorkSearch`, `FilterQueries`, `Facets`,
  `JournalFacts`), index administration (`admin/`: `SearchIndices`, `DiskCheck`) and `works-index.json`. Needs `store`; `web`
  searches through it, the `indexer` writes through it.
- `store`: the shared schema, Flyway migrations and MyBatis mappers; used by both apps.
  The migrations were squashed into one baseline `V1__initial_schema.sql` on 2026-11-26, before the first deploy;
  every schema change from now on is a new `V2`, `V3`, ... (never edit V1 again). Postgres 19 everywhere (VM,
  `docker-compose.yml`, Testcontainers).
- `indexer`: the worker app for harvesting, analysis and matching; applies the Flyway migrations; port 8081, bound to 127.0.0.1.
- `web`: the user-facing read app and the admin task endpoint; validates the schema but does not migrate; port 8080, bound to 127.0.0.1.
- `eval`: evaluation harness for the finder: corpora, scorer, reports, mode B and tuning (see above).
- `frontend`: Vite, React and Mantine SPA (not a Maven module).

## Read first

- `docs/design.md`: the approved design. Goals, constraints, components, data model, workflows, roadmap.
- `docs/merge-ranks.md`: which layer's value a work keeps, field by field (layer ranks, abstract ranks, fill-only
  fields, the language order). **Update it in the same commit** as any change to `Layer`, `WorkMerger`, the abstract
  ranks, `LanguageDecider.DECLARED_ORDER` or the top-up rules; `MergeRanksDocTest` checks the layer table.
- `README.md` "Protocols" and "Configuration", and the web page `/protocols` (`frontend/src/pages/ProtocolsPage.tsx`).
  **Update them in the same commit** as a change to what Garrulus reads, honours or offers (a new layer, service, format,
  crawling rule, endpoint or feed) or to an environment variable. `ProtocolsDocTest` fails for a `Layer` missing from
  the README or the page (`layer: 'CODE'`); `ConfigurationDocTest` fails for an `application.yml` variable missing
  from the README, one it no longer reads, or a property or default that differs. A variable no `application.yml`
  names (relaxed binding, tools) goes under "Not in application.yml".
- `docs/adr/`: later decisions, one file each (0004: onboarding gate, harvest windows, budget, keyless limits; 0005:
  index pipeline, spool, XR pin, placement, salience, categorisation, OpenAPI; 0008: work identity, layered harvest, routes, coverage;
  0009: journal registry and its fold, discovery, registration, the SSRF design, admins and notices, disciplines, sampling, ceased journals;
  0010: identifier schemes and lookups, language decision, English and machine titles, abstract top-ups, the KU route, mentioned-in;
  0011: gnfinder kept, with our own name grammar, evidence and the judge in `pipeline-defaults.json`).

## Ground rules (from the design)

- **Stack:** Blixa's stack (`~/code/col/blixa`): Spring Boot 4.1, **JDK 25**, MyBatis, Flyway, Postgres 19,
  React + Mantine. CLB modules and name-parser versions come from `org.catalogueoflife:clb-bom` via one `clb.version`
  property.
- **Two Spring Boot apps sharing one database.** They never call each other.
  - `web`: user-facing, mostly read, always on.
  - `indexer`: harvesting, analysis, matching; can be stopped at any time.
  - The schema lives once, in the shared `store` module.
- **Free by default.** Nothing may depend on a paid or metered service.
  - Every such integration (OpenAlex beyond the free allowance, OpenAlex content downloads, LLM judge) has a config
    switch and a cost cap.
  - The backfill uses free sources only.
- **The name finder sits behind the `NameFinder` SPI and its JSON contract** (`finder-api`), so alternative
  implementations can be swapped in. The default is gnfinder plus our own stages.
- **Never store a name that doesn't point at an exact span of source text.** No LLM-invented names.
- Keep full text only for open-licensed works; for everything else, only derived data and short snippets.
