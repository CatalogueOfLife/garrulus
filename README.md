# Garrulus

Garrulus follows the journals of biodiversity science, finds scientific names in abstracts and open-access full text,
organises them on the latest COL XR and notifies users who follow taxa, journals or names. See
[docs/design.md](docs/design.md) for the design.

## Getting started

1. Install JDK 25 (`sdk env`, see `.sdkmanrc`), Docker, Go and Node 24.
2. `docker compose up -d db es` (Postgres and the Elasticsearch of the work search), and gnfinder natively on port 8778 (see [CLAUDE.md](CLAUDE.md#gnfinder)):
   `go install github.com/gnames/gnfinder@v1.5.0`, then `gnfinder -p 8778`.
3. `mvn -B -DskipTests install` once (the apps resolve the sibling modules from `~/.m2`), then `mvn -B verify` for
   the Java build and tests and `cd frontend && npm install && npm test`.
4. Optional: `cp .env.example .env` for local settings (read by both apps). Run the apps: `mvn -pl indexer spring-boot:run` and `mvn -pl web spring-boot:run`, plus `npm run dev` in `frontend/`.

The full command list and module overview are in [CLAUDE.md](CLAUDE.md#commands), the reference for each part in [docs/](docs/); every environment variable is under
[Configuration](#configuration) below.

## Protocols

What Garrulus reads, what it honours on the sites it reads, and what it offers. The web page `/protocols` says the same
for readers and publishers. Every harvest layer (`Layer` in `store`) has a row here and an entry on that page
(`ProtocolsDocTest` checks both).

### Harvest layers

| Layer | Protocol and format | What it gives |
|---|---|---|
| `CROSSREF` | Crossref REST API (JSON): works by ISSN and date, `/journals` | Metadata, DOIs, licences, JATS abstracts |
| `OPENALEX` | OpenAlex REST API (JSON); the OpenAlex snapshot (gzipped JSON Lines on S3) for the backfill | Journals, metadata, abstracts, topics |
| `EUROPEPMC` | Europe PMC REST API (JSON search by ISSN or DOI, JATS XML full text) | Metadata, abstracts, open full text |
| `DATACITE` | DataCite REST API (JSON:API, cursor paging) by DOI prefix or client | Repository DOIs and abstracts |
| `OAI` | OAI-PMH 2.0: `Identify`, `ListSets`, `ListRecords` with sets, `from` and resumption tokens; `oai_dc` and JATS metadata | Metadata, abstracts, licences, JATS full text of OJS journals |
| `JSTAGE` | J-STAGE WebAPI (XML) and the article pages (HTML meta) | Japanese journals: metadata, abstracts (off on garrulus.app) |
| `MAGTECH` | The RSS feeds and article pages (HTML meta) of Beijing Magtech journal sites | Chinese journals: metadata, abstracts |
| `BLR` | Zenodo records API (JSON), the Biodiversity Literature Repository community | Taxonomic papers deposited by Plazi |
| `ZENODO` | Zenodo InvenioRDM API (JSON) by community or journal title | Journals that publish on Zenodo |
| `FEED` | RSS 0.9x and 2.0, RSS 1.0 (RDF), Atom 1.0, read with conditional GET (`ETag`, `Last-Modified`); journal and publisher feeds | New papers within hours, abstracts |
| `HTML` | One adapter per journal website (HTML, RIS export, inline JSON) | Journals with no feed, OAI or DOI deposit |

### Full text, names and journals

- **Full text:** JATS XML (OAI JATS, Pensoft, the PMC Open Access bucket on S3, then Europe PMC for what the bucket
  lacks; NCBI's PMC ID Converter (JSON) finds the PMCID of a DOI when Europe PMC is down or too slow), TEI XML (the OpenAlex
  content API, paid and capped, for journals of level Taxonomic; GROBID for PDFs), article PDFs read by a local GROBID (REST), article and DOI landing
  pages (HTML meta: Highwire `citation_*`, Dublin Core, PRISM). Subscriber TDM APIs of Elsevier and Wiley exist and are
  off. Sampling a candidate journal whose site gives no abstracts (a journal-site HTML route) reads the text of up to five
  of its PDFs through the same GROBID, once and transiently: nothing is stored, the downloads count under the same daily
  caps and the same host rules (excluded hosts, TDM reservations, robots.txt).
- **ZOBODAT** (zobodat.at, the Zoological-Botanical Database; live on garrulus.app, elsewhere off until `garrulus.zobodat.enabled`; ZOBODAT confirmed
  the agreement on 2026-12-21; while the switch is off no request of any kind is sent to the site): the site has no feed, OAI or API, so the weekly `ZOBODAT_SERIES` job crawls its
  publication series index and series pages (HTML), and the `zobodat` adapter of the `HTML` layer reads the volume
  and article pages and the article PDFs, from `garrulus.first-year` on (a PDF is read by GROBID for names, acts and
  snippets). Agreed with ZOBODAT on 2026-12-18: Garrulus may use and store the PDFs, never passes them on, and shows
  snippets only. The pace is one request per second to the site, one at a time across all tasks (held so while the switch
  is on, whatever `garrulus.http.max-in-flight` says; `garrulus.crawl.host-delays`), with a daily cap on PDFs (`garrulus.content.pdf.host-daily-caps`). The site is behind
  Anubis: its owner agreed that Garrulus answers the challenge itself (the exception below), and an IP allow-list
  may follow later. The series join the collection `zobodat`.
- **Abstract top-ups:** Europe PMC, Springer Nature Meta API, SciELO ArticleMeta, CiNii Research (all JSON).
- **Names:** gnfinder (HTTP, JSON), the COL XR as a ColDP zip (dictionary), the ChecklistBank API (JSON matching);
  LibreTranslate (HTTP, JSON) for English titles.
- **Journals:** DOAJ API (JSON), the PKP Beacon (TSV), the ISSN-L table of the ISSN International Centre (zip),
  Plazi's statistics, the Crossref journals API; journal websites from OpenAlex, DOAJ and Wikidata (SPARQL).
- **Identifier lookups:** Wikidata (SPARQL), IPNI, Plazi, Biodiversity PMC (SIBiLS), Zenodo, Crossref, OpenAlex,
  Europe PMC.
- **Work search:** Elasticsearch 9 (HTTP and JSON, through its Java client), an index of Garrulus's own on the CoL
  cluster, kept in step with the database by the indexer; every public work list, count, facet and feed is answered from
  it, and the search answers 503 while it is down. Garrulus touches only indices under its own prefix.

### What Garrulus honours on the sites it reads

- `robots.txt` (RFC 9309) with the agent token `garrulus`, read once a day per site; `Crawl-delay` up to 60 s, else at
  least 5 s between two requests to a journal site.
- The User-Agent `Garrulus/<version> (+https://www.catalogueoflife.org)` on every request.
- A site's bot challenge ([Anubis](https://github.com/TecharoHQ/anubis)) is a refusal and is not worked around, with one
  exception: a site whose owner agreed in writing that Garrulus answers it (`garrulus.http.challenge-hosts`, empty by
  default). For those hosts only, Garrulus computes the SHA-256 proof of work itself (bounded in time and difficulty,
  never any other challenge), keeps the token cookie in memory until it expires and sends it to that host only; the
  User-Agent stays Garrulus's own and the challenge requests obey the same spacing and one-at-a-time limits.
- `Content-Signal`: `search=no` (in `robots.txt` or a header) stops all reading of the site; `ai-train=no` is recorded.
- The TDM Reservation Protocol (W3C TDMRep): a `tdm-reservation` header or meta tag, or `/.well-known/tdmrep.json`,
  keeps Garrulus from downloading PDFs there. Metadata and abstracts are still read.
- A site that keeps failing (three calls in a row over at least 5 minutes that end in a 502, 503 or 504 or without an
  answer) gets no request for 30 minutes, then one that tests whether it is back (`garrulus.http.site-pause`).
- HTTP: `Retry-After`, conditional GET for feeds; 5xx and 429 are treated as an outage and asked again later. Without a
  `Retry-After` a host is left alone for 10 seconds after a 429 or 503; Crossref, whose limits count per second, for 2, 4,
  then 8 seconds after a 429, and it is asked more slowly after each one (up to 10 seconds between two requests), then
  gradually faster again while it answers.
- A journal policy page deposited as an article's licence counts only after an admin has read and mapped it; it is
  read again monthly and only its policy text is compared. A changed or vanished policy suspends the mapping: full text
  under it is no longer kept or served until an admin reviews the page.
- A major service (Crossref, Europe PMC, OpenAlex, ...) found down, after 3 failures in a row (a 502, 503 or 504, or no
  connection; a 500 or a 429 is an answer), is not asked again for its hold (10 minutes by default); after it one request
  tests it.

### What Garrulus offers

- **REST API** (JSON) under `/api`, described in OpenAPI 3 at `/api/openapi.yaml`. `/api/taxa/**` allows CORS GETs from
  the COL portal.
- **Atom 1.0 feeds:** `/feeds/{taxon,source,collection,name,taxgroup}/<id>.atom` (a collection by its slug; filters
  `mentionedIn`, `hasActs`, `level`) and private feeds per follow, `/feeds/s/<token>.atom`.
- **Collections:** `/api/collections` and `/api/collections/{slug}` list the named groups of journals (curated ones and
  the automatic one per website domain); `collection=<slug>` filters `/api/works`, `/api/sources` and `/api/stats/taxa`.
- **Link previews:** Open Graph tags and canonical links on work, name, taxon, journal and collection pages.
- **Sign-in:** ORCID (OAuth 2.0) or a link by email. Digest mails carry `List-Unsubscribe` with one-click unsubscribe
  (RFC 8058).
- **Finder service:** HTTP JSON `POST /v1/find` (also `/v1/find/text`, `/v1/find/jats`), contract
  [`finder-api.yaml`](finder-api/src/main/resources/finder-api.yaml), served at `/v1/openapi.yaml`;
  optionally with a bearer token.

## Configuration

Both apps and the finder service are configured by environment variables, or a git-ignored `.env` file in the
working or the parent directory (see `.env.example`). The tables list every variable the `application.yml` files read,
with the property it sets and its default; `ConfigurationDocTest` fails when a variable is missing, gone, or its
property or default differs. Any other property can be set too, by Spring's relaxed binding: `garrulus.links.enabled`
is `GARRULUS_LINKS_ENABLED` (dots become underscores, dashes are dropped or become underscores). Properties without a
variable of their own, with their defaults, are in each module's `application.yml` and in the reference files under [docs/](docs/).

### Shared

Read by more than one app.

| Variable | Property | Default | What it does |
|---|---|---|---|
| `GARRULUS_DB_URL` | `spring.datasource.url` | `jdbc:postgresql://localhost:5434/garrulus` | JDBC URL of the Postgres database both apps share. |
| `GARRULUS_DB_USER` | `spring.datasource.username` | `garrulus` | Database user. |
| `GARRULUS_DB_PASSWORD` | `spring.datasource.password` | `garrulus` | Database password. |
| `GARRULUS_FIRST_YEAR` | `garrulus.first-year` | `2000` | First publication year kept: every harvest layer skips older works, backfills start on 1 January of it; `web` shows it on the About page. Set it once for both apps. |
| `GARRULUS_PUBLIC_URL` | `garrulus.public-url` | `http://localhost:5173` | Public address of the site: links in mails, feeds and admin notices. |
| `GARRULUS_BLOBS_DIR` | `garrulus.blobs.dir` | `./data/blobs` | Folder of stored texts and PDFs. Relative to the working directory: give both apps the same absolute path. |
| `GARRULUS_HIT_WINDOW_DAYS` | `garrulus.feeds.window-days` (web), `garrulus.hits.window-days` (indexer) | `90` | Days back a paper counts as new: the public feeds (`web`) and the alerts (`indexer`). |
| `FINDER_DICTIONARY` | `garrulus.finder.dictionary` (indexer), `finder.dictionary` (finder-service) | blank | The COL dictionary file (`dictionary-<key>.bin`). In the indexer it builds the name finder in process when no finder service is set (with one, it only undoes line-break hyphens in PDF text). The finder service needs it or `FINDER_DICTIONARY_DIR`. |
| `GNFINDER_URL` | `garrulus.finder.gnfinder-url` (indexer), `finder.gnfinder-url` (finder-service) | blank | Address of gnfinder; blank means `http://localhost:8778`. |
| `FINDER_CONFIG` | `garrulus.finder.config` (indexer), `finder.config` (finder-service) | blank | A JSON file of finder pipeline overrides, merged into the defaults (changes the finder's config hash). |
| `GARRULUS_SEARCH_ES_URLS` | `garrulus.search.es-urls` | `http://localhost:9200` | Elasticsearch hosts of the work search, comma-separated `http://host:port`. Set the same for both apps. |
| `GARRULUS_SEARCH_INDEX` | `garrulus.search.index` | `garrulus-works` | Prefix of the work search's aliases and indices; Garrulus touches no other index. Set the same for both apps. |

### web

| Variable | Property | Default | What it does |
|---|---|---|---|
| `GARRULUS_WEB_ADDRESS` | `server.address` | `127.0.0.1` | Address `web` listens on: loopback only by default, `0.0.0.0` serves other hosts. |
| `GARRULUS_COOKIE_SECURE` | `server.servlet.session.cookie.secure` | `false` | Send the session cookie only over HTTPS: `true` behind HTTPS. |
| `GARRULUS_MAIL_FROM` | `garrulus.mail.from` | `Garrulus <noreply@localhost>` | Sender of all mails. |
| `GARRULUS_SIGNING_KEY` | `garrulus.signing-key` | blank | Key that signs unsubscribe links. Blank: a random key per start (WARN), so older links stop working. |
| `GARRULUS_DIGEST_CRON` | `garrulus.digest.cron` | `0 5 * * * *` | When alert digests are mailed (UTC, six fields; `-` = off). |
| `ORCID_CLIENT_ID` | `garrulus.orcid.client-id` | blank | ORCID client id; the ORCID sign-in button shows only with it. |
| `ORCID_CLIENT_SECRET` | `garrulus.orcid.client-secret` | blank | ORCID client secret. |
| `ORCID_BASE_URL` | `garrulus.orcid.base-url` | `https://orcid.org` | ORCID server; `https://sandbox.orcid.org` for a sandbox client. |
| `ADMIN_TOKEN` | `garrulus.admin.token` | blank | Enables the admin endpoints for requests that send it in `X-Admin-Token`. With neither it nor admin ORCID iDs, the admin endpoints answer 404. |
| `GARRULUS_ADMIN_ORCIDS` | `garrulus.admin.orcids` | blank | Comma-separated ORCID iDs whose ORCID sign-in is an admin session (also the addressees of admin notices). |
| `GARRULUS_ADMIN_MAIL_CRON` | `garrulus.admin.mail-cron` | `0 */5 * * * *` | When admin notices are mailed (`-` = off). |
| `GARRULUS_REGISTRATIONS_MAIL_CRON` | `garrulus.registrations.mail-cron` | `0 */5 * * * *` | When users are told that a journal they registered was accepted or declined (`-` = off). |
| `GARRULUS_REGISTRATIONS_ADMIN_NOTE_CRON` | `garrulus.registrations.admin-note-cron` | `0 0 7 * * *` | When the daily admin notice of waiting journal registrations is written. |
| `GARRULUS_WEB_CORS_ORIGINS` | `garrulus.web.cors-origins` | `https://www.catalogueoflife.org,https://dev.catalogueoflife.org,https://preview.catalogueoflife.org` | Origins allowed to call `/api/taxa/**` from a browser (GET only). |
| `GARRULUS_WEB_SPA_INDEX` | `garrulus.web.spa-index` | blank | Path of the deployed SPA `index.html`; with it, work, name, taxon, journal and collection pages get link previews (blank = off). |
| `GARRULUS_SEARCH_TIMEOUT` | `garrulus.search.timeout` | `2s` | Socket timeout of a work search; slower than that is a 503 (the connect timeout is 1 s). |

### indexer: tasks

| Variable | Property | Default | What it does |
|---|---|---|---|
| `GARRULUS_INDEXER_PORT` | `server.port` | `8081` | Port of the indexer (bound to 127.0.0.1). |
| `GARRULUS_INDEXER_DB_POOL` | `spring.datasource.hikari.maximum-pool-size` | `24` | Database connections of the indexer; keep it above the workers. |
| `GARRULUS_INDEXER_WORKERS` | `garrulus.indexer.workers` | `8` | Tasks run at the same time. |
| `GARRULUS_INDEXER_TYPE_LIMITS` | `garrulus.indexer.type-limits` | `RESOLVE_CONTENT=10,LINK_WORK=4,BACKFILL_FILE=4,HARVEST_FEED=3,HARVEST_JSTAGE=2,HARVEST_HTML=2,DISCOVER_FEEDS=2,PDF_FETCH=4,PDF_READ=2,TOP_UP_ABSTRACT=2` | At most that many running tasks of a type, `TYPE=n,…` (blank = no limits). `PDF_READ` is how many PDFs of the history GROBID reads at once. |
| `GARRULUS_INDEXER_TYPE_TIMEOUTS` | `garrulus.indexer.type-timeouts` | `RESOLVE_CONTENT=30m,PDF_FETCH=30m,PDF_READ=30m,TOP_UP_ABSTRACT=30m` | The longest run of a task of a type, `TYPE=30m,…` (blank = no limits): then it is stopped, logged with the place where it stood, and tried again. Made for the content tasks; harvests and imports may run for hours. |
| `GARRULUS_INDEXER_POLL_INTERVAL` | `garrulus.indexer.poll-interval` | `2s` | How often the queue is asked for tasks enqueued by `web` or newly due. |
| `GARRULUS_INDEXER_SCHEDULER_THREADS` | `garrulus.indexer.scheduler-threads` | `1` | Threads the cron jobs share. |
| `GARRULUS_INDEXER_MAX_ATTEMPTS` | `garrulus.indexer.max-attempts` | `5` | Attempts before a task is DEAD. |
| `GARRULUS_INDEXER_BACKOFF` | `garrulus.indexer.backoff` | `1m` | Wait after a failed attempt before the next. |
| `GARRULUS_INDEXER_STALE_AFTER` | `garrulus.indexer.stale-after` | `1h` | A RUNNING task without a heartbeat for that long is queued again (a task that hangs keeps its heartbeat: `GARRULUS_INDEXER_TYPE_TIMEOUTS`). |
| `GARRULUS_INDEXER_REQUEUE_INTERVAL` | `garrulus.indexer.requeue-interval` | `10m` | How often stale tasks are looked for. |
| `GARRULUS_INDEXER_HEARTBEAT_INTERVAL` | `garrulus.indexer.heartbeat-interval` | `2m` | How often running tasks report that they are alive. |
| `GARRULUS_INDEXER_RELEASE_INTERVAL` | `garrulus.indexer.release-interval` | `10s` | How often tasks that wait for a service held down are looked at: they run once it is up. |
| `GARRULUS_INDEXER_SPREAD_TYPES` | `garrulus.indexer.spread-types` | `RESOLVE_CONTENT,PDF_FETCH` | Task types whose claims take turns by publisher (blank = plain queue order). |
| `GARRULUS_INDEXER_SPREAD_SCAN` | `garrulus.indexer.spread-scan` | `2000` | Due tasks of such a type looked at for those turns; the DOIs asked along at Europe PMC and NCBI come from 1,000 more. |
| `GARRULUS_SEARCH_SYNC_INTERVAL` | `garrulus.search.sync-interval` | `2s` | How often the indexer carries the changes of the work tables (the search outbox) to the live Elasticsearch index. |
| `GARRULUS_SEARCH_SYNC_BATCH` | `garrulus.search.sync-batch` | `1000` | Outbox rows per bulk request of that sync (a tick repeats while a full batch comes back). |
| `GARRULUS_SEARCH_SHARDS` | `garrulus.search.shards` | `5` | Primary shards of a new search index (`SEARCH_REBUILD`); the live index keeps its own until the next rebuild. |
| `GARRULUS_STATS_CRON` | `garrulus.stats.cron` | `0 30 4 * * *` | Nightly rebuild of the statistics (ubiquity, taxon and language stats). |
| `GARRULUS_HTTP_STATS_INTERVAL` | `garrulus.http.stats-interval` | `10m` | Period of the outbound HTTP statistics (log line and admin Status page). |
| `GARRULUS_HTTP_RESPONSE_TIMEOUT` | `garrulus.http.response-timeout` | `5m` | Longest time one answer may take, body included, from the moment it is asked for (PDF downloads have `GARRULUS_CONTENT_PDF_DOWNLOAD_TIMEOUT`, a robots.txt at most 60 seconds). Past it the request is cancelled and its task tries again later. |
| `GARRULUS_HTTP_SITE_PAUSE` | `garrulus.http.site-pause` | `30m` | How long a journal site is left alone that keeps failing (3 calls in a row over at least 5 minutes with a 502, 503 or 504 or no answer); then one request tests it. `0s` = never. The services of the Status page have `GARRULUS_SERVICES_HOLD`. |
| `GARRULUS_HTTP_MAX_IN_FLIGHT` | `garrulus.http.max-in-flight` | blank | Hosts that allow only `n` requests in flight at once, whatever the number of workers: `host=n,…`, by limiter key (a host name, `*.pensoft.net`, `zobodat.at` for that site and its subdomains; `www.zobodat.at` is read as `zobodat.at`). While `garrulus.zobodat.enabled` is on, `zobodat.at` is 1 whatever this says. `api.crossref.org` has its published limit unless it is listed: 3 with `CROSSREF_MAILTO`, 1 without. Other hosts are only spaced. |
| `GARRULUS_HTTP_CHALLENGE_HOSTS` | `garrulus.http.challenge-hosts` | blank | Hosts (and their subdomains) whose owner has agreed in writing that Garrulus answers their Anubis bot challenge: `host,…`; for any other host a challenge page stays a refusal. The VM sets `zobodat.at`. |
| `GARRULUS_HTTP_CHALLENGE_TIME_LIMIT` | `garrulus.http.challenge-time-limit` | `30s` | The longest a proof of work for such a challenge may run; past it the challenge is a refusal with an admin notice (`CHALLENGE_UNSOLVED`, one a day per host). |
| `GARRULUS_HTTP_CHALLENGE_MAX_DIFFICULTY` | `garrulus.http.challenge-max-difficulty` | `6` | The highest difficulty (leading zero hex digits of the SHA-256) tried; a harder challenge is a refusal with an admin notice. |
| `GARRULUS_SERVICES_HOLD` | `garrulus.services.hold` | `10m` | How long a major service (Crossref, Europe PMC, OpenAlex, CLB, GROBID, ...) that failed is held down: its requests fail fast and their tasks wait without an attempt; after the hold one request is the test. |
| `GARRULUS_SERVICES_FAILURES` | `garrulus.services.failures` | `3` | Failures in a row (502, 503 or 504, or no connection; a 500 is an answer) that mark a service down. |
| `GARRULUS_SERVICES_FAIL_FAST` | `garrulus.services.fail-fast` | `true` | Refuse requests to a service held down; `false` still keeps and shows the states. |
| `GARRULUS_SERVICES_TEST_POLL` | `garrulus.services.test-poll` | `5s` | How often the indexer looks for "Test now" requests of the admin Status page. |
| `GARRULUS_SERVICES_ELASTICSEARCH_HOLD` | `garrulus.services.elasticsearch.hold` | `30s` | The hold of Elasticsearch (the work search) after it failed: short, because the search sync tries again on the next tick. |

### indexer: OpenAlex and Crossref

Cron expressions are UTC with six fields.

| Variable | Property | Default | What it does |
|---|---|---|---|
| `GARRULUS_HARVEST_ENABLED` | `garrulus.harvest.enabled` | `false` | Master switch of all scheduled harvests and discovery. Tasks enqueued by hand run regardless. |
| `GARRULUS_HARVEST_OPENALEX_CRON` | `garrulus.harvest.openalex-cron` | `0 0 2 * * *` | Daily OpenAlex harvest. |
| `GARRULUS_HARVEST_SWEEP_CRON` | `garrulus.harvest.sweep-cron` | `0 0 4 * * SUN` | Weekly OpenAlex sweep. |
| `GARRULUS_HARVEST_CROSSREF_CRON` | `garrulus.harvest.crossref-cron` | `0 0 3 * * *` | Daily Crossref harvest. |
| `GARRULUS_HARVEST_OUTAGE_DELAY` | `garrulus.harvest.outage-delay` | `30m` | A harvest page that meets an outage is tried again after this delay. |
| `GARRULUS_HARVEST_OUTAGE_ROUTE_LIMIT` | `garrulus.harvest.outage-route-limit` | `3d` | A route's harvest page that has met an outage this long (or a 401, 403, 404 or 410, on a route that worked before) is given up: a LIVE or onboarding route becomes BROKEN. An OpenAlex batch is given up after the same time and the run goes on with the next. |
| `GARRULUS_OPENALEX_BASE_URL` | `garrulus.openalex.base-url` | `https://api.openalex.org` | OpenAlex API. |
| `OPENALEX_API_KEY` | `garrulus.openalex.api-key` | blank | OpenAlex API key (free, recommended). |
| `GARRULUS_OPENALEX_MAX_DAILY_USD` | `garrulus.openalex.max-daily-usd` | `1.00` | Daily OpenAlex spending cap. |
| `GARRULUS_OPENALEX_CONTENT_BASE_URL` | `garrulus.openalex.content.base-url` | `https://content.openalex.org` | OpenAlex content API (full text TEI, paid). |
| `GARRULUS_OPENALEX_CONTENT_ENABLED` | `garrulus.openalex.content.enabled` | `true` | Use the paid OpenAlex content route. |
| `GARRULUS_OPENALEX_CONTENT_RESERVE_USD` | `garrulus.openalex.content.reserve-usd` | `0.30` | Part of the daily cap kept back from content downloads. |
| `GARRULUS_SNAPSHOT_BASE_URL` | `garrulus.snapshot.base-url` | `https://openalex.s3.amazonaws.com` | The free OpenAlex snapshot (backfill). |
| `GARRULUS_SNAPSHOT_READ_TIMEOUT` | `garrulus.snapshot.read-timeout` | `5m` | A snapshot file silent that long counts as broken off. |
| `GARRULUS_CROSSREF_BASE_URL` | `garrulus.crossref.base-url` | `https://api.crossref.org` | Crossref REST API. |
| `CROSSREF_MAILTO` | `garrulus.crossref.mailto` | blank | Contact address sent to Crossref (its polite pool; optional). |

### indexer: harvest layers

The layer crons run only with `GARRULUS_HARVEST_ENABLED` and the layer's own switch on; a switch off also stops the layer's tasks.

| Variable | Property | Default | What it does |
|---|---|---|---|
| `GARRULUS_LAYERS_ROLLOUT_CRON` | `garrulus.layers.rollout-cron` | `0 30 0 * * *` | Nightly start of onboarding passes of verified routes. |
| `GARRULUS_LAYERS_ROLLOUT_PER_NIGHT` | `garrulus.layers.rollout-per-night` | `20` | Routes onboarded per night. |
| `GARRULUS_LAYERS_OAI_ENABLED` | `garrulus.layers.oai.enabled` | `true` | OAI-PMH layer on (false also stops its tasks and the OAI JATS content route). |
| `GARRULUS_LAYERS_OAI_CRON` | `garrulus.layers.oai-cron` | `0 30 4 * * *` | OAI-PMH live harvest. |
| `GARRULUS_LAYERS_OAI_MAX_LONG_RESTARTS` | `garrulus.layers.oai.max-long-restarts` | `3` | Restarts of a long OAI pass that lost its resumption token before the route is BROKEN. |
| `GARRULUS_LAYERS_MAGTECH_ENABLED` | `garrulus.layers.magtech.enabled` | `true` | Magtech layer on. |
| `GARRULUS_LAYERS_MAGTECH_CRON` | `garrulus.layers.magtech-cron` | `0 45 4 * * *` | Magtech live harvest. |
| `GARRULUS_LAYERS_FEED_ENABLED` | `garrulus.layers.feed.enabled` | `true` | Feed layer on. |
| `GARRULUS_LAYERS_FEED_CRON` | `garrulus.layers.feed-cron` | `0 15 */3 * * *` | RSS/Atom feed polls (every 3 hours). |
| `GARRULUS_FEEDS_PAGE_REQUESTS_PER_RUN` | `garrulus.feeds.page-requests-per-run` | `50` | Article pages a feed job reads for items without DOI or abstract. |
| `GARRULUS_LAYERS_EUROPEPMC_ENABLED` | `garrulus.layers.europepmc.enabled` | `true` | Europe PMC layer on. |
| `GARRULUS_LAYERS_EUROPEPMC_CRON` | `garrulus.layers.europepmc-cron` | `0 0 5 * * *` | Europe PMC live harvest. |
| `GARRULUS_LAYERS_BLR_ENABLED` | `garrulus.layers.blr.enabled` | `true` | BLR layer on. |
| `GARRULUS_LAYERS_BLR_CRON` | `garrulus.layers.blr-cron` | `0 15 5 * * *` | Biodiversity Literature Repository live harvest. |
| `GARRULUS_LAYERS_ZENODO_ENABLED` | `garrulus.layers.zenodo.enabled` | `true` | Zenodo layer on. |
| `GARRULUS_LAYERS_ZENODO_CRON` | `garrulus.layers.zenodo-cron` | `0 30 5 * * *` | Zenodo live harvest. |
| `GARRULUS_LAYERS_DATACITE_ENABLED` | `garrulus.layers.datacite.enabled` | `true` | DataCite layer on. |
| `GARRULUS_LAYERS_DATACITE_CRON` | `garrulus.layers.datacite-cron` | `0 45 5 * * *` | DataCite live harvest. |
| `GARRULUS_LAYERS_JSTAGE_ENABLED` | `garrulus.layers.jstage.enabled` | `true` | J-STAGE layer on (off on garrulus.app until its storage terms are resolved). |
| `GARRULUS_LAYERS_JSTAGE_CRON` | `garrulus.layers.jstage-cron` | `0 0 6 * * *` | J-STAGE live harvest. |
| `GARRULUS_JSTAGE_PAGE_REQUESTS_PER_RUN` | `garrulus.jstage.page-requests-per-run` | `50` | J-STAGE article pages read per job. |
| `GARRULUS_LAYERS_HTML_ENABLED` | `garrulus.layers.html.enabled` | `true` | Journal website adapters on. |
| `GARRULUS_LAYERS_HTML_CRON` | `garrulus.layers.html-cron` | `0 0 7 * * *` | Visits of the journal website adapters. |
| `GARRULUS_HTML_PAGES_PER_RUN` | `garrulus.html.pages-per-run` | `50` | Issue pages an adapter job reads before it continues in a new task. |
| `GARRULUS_CRAWL_MIN_DELAY` | `garrulus.crawl.min-delay` | `5s` | Least time between two requests to a journal site without `Crawl-delay`. |
| `GARRULUS_CRAWL_HOST_DELAYS` | `garrulus.crawl.host-delays` | blank | Delays for other hosts, `host=duration,…` (e.g. `doi.org=1s`). |

### indexer: layer health

Start values, to tune after a month of data.

| Variable | Property | Default | What it does |
|---|---|---|---|
| `GARRULUS_LAYERS_COVERAGE_CRON` | `garrulus.layers.coverage-cron` | `0 30 6 * * *` | Daily coverage check of all layers (not behind the harvest switch). |
| `GARRULUS_COVERAGE_FAIL_DAYS` | `garrulus.coverage.fail-days` | `2` | Failed run days before a layer is FAILING. |
| `GARRULUS_COVERAGE_ZERO_FAIL_DAYS` | `garrulus.coverage.zero-fail-days` | `3` | Zero-yield days (with a run expected to yield) before a layer is FAILING. |
| `GARRULUS_COVERAGE_ZERO_YIELD_MIN_EXPECTED` | `garrulus.coverage.zero-yield-min-expected` | `3.0` | Expected yield from which a zero-yield day counts. |
| `GARRULUS_COVERAGE_YIELD_MIN_MEDIAN` | `garrulus.coverage.yield-min-median` | `14` | Weekly median yield from which the yield ratio rule applies. |
| `GARRULUS_COVERAGE_YIELD_RATIO` | `garrulus.coverage.yield-ratio` | `0.5` | A 7-day yield below this share of the 8-week weekly median is DEGRADED. |
| `GARRULUS_COVERAGE_MISS_SHARE` | `garrulus.coverage.miss-share` | `0.30` | A layer that missed more than this share of the works others found is DEGRADED… |
| `GARRULUS_COVERAGE_MISS_BASELINE` | `garrulus.coverage.miss-baseline` | `0.10` | …when its usual miss share is below this. |

### indexer: journal registry and discovery

Discovery runs monthly behind `GARRULUS_HARVEST_ENABLED`; a discovered journal stays a candidate until an admin promotes it.

| Variable | Property | Default | What it does |
|---|---|---|---|
| `GARRULUS_SEED_TAXONOMY_TOPICS` | `garrulus.seed.taxonomy-topics` | `T14399,T11494,T12132,T12606,T11974,T12447,T13269,T12361,T12568,T14049,T11836,T11528,T12668,T11879,T11354,T10332,T12319` | OpenAlex topic ids that count as taxonomy. |
| `GARRULUS_SEED_CORE_MIN_WORKS` | `garrulus.seed.core-min-works` | `20` | Seeding: least taxonomy works to follow a journal (the first topic rule). |
| `GARRULUS_SEED_CORE_MIN_SHARE` | `garrulus.seed.core-min-share` | `0.30` | Seeding: least taxonomy share to follow a journal (the first topic rule). |
| `GARRULUS_SEED_BROAD_MIN_WORKS` | `garrulus.seed.broad-min-works` | `30` | Seeding: least broad-topic works to follow a journal (the second topic rule). |
| `GARRULUS_SEED_BROAD_MIN_SHARE` | `garrulus.seed.broad-min-share` | `0.50` | Seeding: least share of broad-topic works to follow a journal (the second topic rule). |
| `GARRULUS_SEED_CANDIDATE_MIN_WORKS` | `garrulus.seed.candidate-min-works` | `10` | Seeding: least works of a CANDIDATE. |
| `GARRULUS_LEVELS_TAXONOMIC_ACT_SHARE` | `garrulus.levels.taxonomic-act-share` | `0.05` | Level TAXONOMIC: least share of works with an act in title or abstract. |
| `GARRULUS_LEVELS_SPECIES_NAMES` | `garrulus.levels.species-names` | `1.0` | Level SPECIES: least species-level names per work. |
| `GARRULUS_LEVELS_BROAD_NAMES` | `garrulus.levels.broad-names` | `0.1` | Level BROAD: least names of any rank but OTU (species, genera, families) per work (below it NONE). |
| `GARRULUS_LEVELS_MIN_WORKS` | `garrulus.levels.min-works` | `20` | Indexed works of the last 3 years that measure a followed journal from the index (fewer: from its sample). |
| `GARRULUS_LEVELS_MIN_ARTICLES` | `garrulus.levels.min-articles` | `5` | Articles a sample needs to set a level. |
| `GARRULUS_DOAJ_BASE_URL` | `garrulus.doaj.base-url` | `https://doaj.org/api/v4` | DOAJ API. |
| `GARRULUS_DISCOVERY_DOAJ_ENABLED` | `garrulus.discovery.doaj.enabled` | `true` | DOAJ discovery and the DOAJ step of journal identification. |
| `GARRULUS_DISCOVERY_DOAJ_LCC_CODES` | `garrulus.discovery.doaj.lcc-codes` | blank | Library of Congress classes DOAJ discovery reads (blank = zoology, botany, natural history, microbiology, palaeontology). |
| `GARRULUS_DISCOVERY_PKP_BEACON_ENABLED` | `garrulus.discovery.pkp-beacon.enabled` | `true` | Discovery of OJS journals from the PKP Beacon. |
| `GARRULUS_DISCOVERY_PKP_BEACON_URL` | `garrulus.discovery.pkp-beacon.url` | `https://dataverse.harvard.edu/api/access/datafile/14084919` | The PKP Beacon file. |
| `GARRULUS_DISCOVERY_PKP_BEACON_READ_TIMEOUT` | `garrulus.discovery.pkp-beacon.read-timeout` | `5m` | The Beacon download silent that long is broken off. |
| `GARRULUS_DISCOVERY_PKP_BEACON_INCLUDE` | `garrulus.discovery.pkp-beacon.include` | blank | Topic words a Beacon journal name must contain (blank = built-in list). |
| `GARRULUS_DISCOVERY_PKP_BEACON_EXCLUDE` | `garrulus.discovery.pkp-beacon.exclude` | blank | Words that exclude a Beacon journal (blank = built-in list). |
| `GARRULUS_DISCOVERY_FEED_ENABLED` | `garrulus.discovery.feed.enabled` | `true` | Discovery of journals from unknown publisher-feed items. |
| `GARRULUS_DISCOVERY_FEED_MIN_ITEMS` | `garrulus.discovery.feed.min-items` | `2` | Least items of an unknown journal before it is offered. |
| `GARRULUS_DISCOVERY_ISSNL_ENABLED` | `garrulus.discovery.issnl.enabled` | `false` | Monthly refresh of the ISSN-L table. |
| `GARRULUS_DISCOVERY_ISSNL_URL` | `garrulus.discovery.issnl.url` | `https://www.issn.org/wp-content/uploads/2014/03/issnltables.zip` | The ISSN-L table (zip of the ISSN International Centre). |
| `GARRULUS_DISCOVERY_ISSNL_READ_TIMEOUT` | `garrulus.discovery.issnl.read-timeout` | `5m` | The zip download silent that long is broken off. |
| `GARRULUS_DISCOVERY_FEEDS_ENABLED` | `garrulus.discovery.feeds.enabled` | `false` | Automatic feed discovery for followed journals (manual discovery works without). |
| `GARRULUS_DISCOVERY_FEEDS_CRON` | `garrulus.discovery.feeds.cron` | `0 0 2 2 * *` | Monthly feed discovery for journals whose last outcome is old. |
| `GARRULUS_DISCOVERY_FEEDS_EXCLUDE_HOSTS` | `garrulus.discovery.feeds.exclude-hosts` | `zobodat.at` | Hosts (and their subdomains) nothing is ever fetched from by lookup, feed discovery, templates or registrations. |
| `GARRULUS_ZOBODAT_ENABLED` | `garrulus.zobodat.enabled` | `false` | Lifts the exclusion of zobodat.at (and its subdomains) for the ZOBODAT route; no other excluded host is affected. Off: nothing is requested from ZOBODAT. |
| `GARRULUS_ZOBODAT_BASE_URL` | `garrulus.zobodat.base-url` | `https://www.zobodat.at/` | The address of ZOBODAT; the series index and the series pages are read below it (tests point it at a stub). |
| `GARRULUS_ZOBODAT_SERIES_CRON` | `garrulus.zobodat.series-cron` | `0 0 3 * * SUN` | Weekly `ZOBODAT_SERIES` (UTC, behind `garrulus.harvest.enabled` and `garrulus.zobodat.enabled`; `-` = off): reads the series index and every series page, maps the series to journals, adds them to the collection `zobodat` and creates their routes. |
| `GARRULUS_CANDIDATES_SAMPLING_ENABLED` | `garrulus.candidates.sampling.enabled` | `true` | Candidate sampling on. |
| `GARRULUS_CANDIDATES_SAMPLE_CRON` | `garrulus.candidates.sample-cron` | `0 30 1 * * *` | Nightly rescoring and sampling of candidate journals. |
| `GARRULUS_CANDIDATES_SAMPLE_PER_NIGHT` | `garrulus.candidates.sample-per-night` | `200` | Candidates sampled per night. |

### indexer: names and matching

| Variable | Property | Default | What it does |
|---|---|---|---|
| `GARRULUS_FINDER_URL` | `garrulus.finder.url` | blank | A finder service; else the finder is built in process from `FINDER_DICTIONARY`. With neither, name finding waits. |
| `GARRULUS_FINDER_HELPERS` | `garrulus.finder.helpers` | blank | Finder services on other machines that take long documents off the in-process finder: `URL=calls at once`, comma-separated (`http://127.0.0.1:18095=4`). What they do not answer is found in process ([docs/running.md](docs/running.md#finder-helpers-on-other-machines)). |
| `GARRULUS_FINDER_TOKEN` | `garrulus.finder.token` | blank | Token sent to the finder service and the helpers (their `FINDER_SERVICE_TOKEN`). |
| `GARRULUS_FINDER_HELPER_MIN_CHARS` | `garrulus.finder.helper-min-chars` | `20000` | Shorter documents never go to a helper. |
| `GARRULUS_FINDER_HELPER_TIMEOUT` | `garrulus.finder.helper-timeout` | `1m` | Longest a helper may take for a document; then it is found in process. |
| `GARRULUS_DICTIONARY_DIR` | `garrulus.finder.dictionary-dir` | blank | Folder of `dictionary-<xrKey>.bin`; the indexer builds a new release's dictionary there (blank = off). |
| `GARRULUS_XR_ZIP_URL` | `garrulus.finder.xr-zip-url` | `https://download.checklistbank.org/col/xr_latest_coldp.zip` | COL XR in ColDP, for the dictionary and COL reference discovery. |
| `GARRULUS_XR_ZIP_READ_TIMEOUT` | `garrulus.finder.xr-zip-read-timeout` | `5m` | The XR download silent that long is broken off. |
| `GARRULUS_CLB_BASE_URL` | `garrulus.clb.base-url` | `https://api.checklistbank.org` | ChecklistBank API: the XR release and name matching. |
| `GARRULUS_CLB_MATCH_PARALLELISM` | `garrulus.clb.match-parallelism` | `8` | Parallel match calls while preparing a new release. |
| `GARRULUS_CLB_MATCH_BASE_URL` | `garrulus.clb.match-base-url` | blank | A local CLB release bundle for matching (development only; blank = the CLB API). |
| `GARRULUS_SALIENCE_GENUS_GUARD` | `garrulus.salience.genus-guard` | `true` | Genus guard: a genus-rank uninomial nothing in the work supports (an act, italics or markup, a rank word, a qualifier such as "sp.", one of its species; outside the references) is never a main subject. Its salience is stored unchanged. A change applies with `RESCORE_SALIENCE {"all":true}`. |

### indexer: content and full text

| Variable | Property | Default | What it does |
|---|---|---|---|
| `GARRULUS_SPOOL_DIR` | `garrulus.content.spool-dir` | `./data/spool` | Folder of closed full text waiting for the name finder. |
| `GARRULUS_SPOOL_MAX_AGE` | `garrulus.content.spool-max-age` | `14d` | Spooled texts older than this are deleted. |
| `GARRULUS_CONTENT_OPEN_LICENCES` | `garrulus.content.open-licences` | `cc-by,cc-by-sa,cc0,public-domain,ogl,boai` | Licences under which full text is kept and served. |
| `GARRULUS_LICENCES_PAGE_CHECK_CRON` | `garrulus.licences.page-check-cron` | `0 0 4 1 * *` | Monthly check of the mapped licence pages (UTC; behind the harvest switch; `-` = off). |
| `GARRULUS_CONTENT_EUROPEPMC_PROBE_TTL` | `garrulus.content.europepmc-probe.ttl` | `3d` | How long a Europe PMC answer per DOI is kept. |
| `GARRULUS_NCBI_IDCONV_ENABLED` | `garrulus.ncbi.idconv.enabled` | `true` | NCBI's PMC ID Converter gives the PMCID of a DOI when Europe PMC is down or too slow, so the PMC bucket route goes on without it. |
| `NCBI_EMAIL` | `garrulus.ncbi.email` | blank | Contact address sent to NCBI as its `email` parameter (asked of programmatic users; optional). |
| `GARRULUS_CONTENT_TEI_RECHECK_PER_DAY` | `garrulus.content.tei-recheck-per-day` | `200` | Works re-resolved per day when OpenAlex newly reports a TEI. |
| `GARRULUS_TOPUP_EUROPEPMC_ENABLED` | `garrulus.content.topup.europepmc.enabled` | `true` | Abstracts from Europe PMC for works without one. |
| `SPRINGER_API_KEY` | `garrulus.content.topup.springer.api-key` | blank | Springer Nature Meta API key (free; blank = off). |
| `GARRULUS_TOPUP_SPRINGER_DAILY_CAP` | `garrulus.content.topup.springer.daily-cap` | `100` | Springer requests per day. |
| `GARRULUS_TOPUP_SCIELO_COLLECTIONS` | `garrulus.content.topup.scielo.collections` | `10.1590/=scl` | SciELO collections by DOI prefix, `<prefix>=<collection>,…`. |
| `CINII_APPID` | `garrulus.content.topup.cinii.app-id` | blank | CiNii Research app id (free; blank = off). |
| `GARRULUS_CONTENT_PDF_ENABLED` | `garrulus.content.pdf.enabled` | `true` | PDF route on (also needs a GROBID). |
| `GARRULUS_GROBID_URL` | `garrulus.content.pdf.grobid-url` | blank | GROBID for article PDFs (blank = PDF route off). |
| `GARRULUS_CONTENT_PDF_DOWNLOAD_TIMEOUT` | `garrulus.content.pdf.download-timeout` | `5m` | Longest time one PDF download may take. |
| `GARRULUS_CONTENT_PDF_GROBID_TIMEOUT` | `garrulus.content.pdf.grobid-timeout` | `5m` | Longest time GROBID may take for one PDF. |
| `GARRULUS_CONTENT_PDF_DAILY_CAP` | `garrulus.content.pdf.daily-cap` | `5000` | PDF downloads per UTC day for new works. |
| `GARRULUS_CONTENT_PDF_BACKFILL_DAILY_CAP` | `garrulus.content.pdf.backfill-daily-cap` | `5000` | PDF downloads per UTC day for the history and the catch-up (`PDF_FETCH`). |
| `GARRULUS_CONTENT_PDF_HOST_DAILY_CAPS` | `garrulus.content.pdf.host-daily-caps` | blank | PDF downloads per UTC day per host: `host=n,…` by limiter key (a host name, `zobodat.at` for that site and its subdomains); a listed host counts there and not against the two caps above, and a spent cap leaves the candidate `CAPPED` (journal sampling's PDF reads count there too and are deferred a day). |
| `GARRULUS_CONTENT_PDF_PENDING_CRON` | `garrulus.content.pdf.pending-cron` | `0 40 * * * *` | When the queue of PDF downloads is filled again: the history, and candidates that were down or over a cap a day ago (`-` = off: no PDF of the history is fetched). |
| `GARRULUS_CONTENT_PDF_PENDING_PER_RUN` | `garrulus.content.pdf.pending-per-run` | `2000` | PDF downloads kept waiting in the queue: each run fills it up to that many works. |
| `GARRULUS_CONTENT_PDF_MAX_STORE_BYTES` | `garrulus.content.pdf.max-store-bytes` | blank | Size cap of both PDF stores, bytes or e.g. `5TB` (blank = none). |
| `GARRULUS_CONTENT_PDF_LANDING_ENABLED` | `garrulus.content.pdf.landing.enabled` | `true` | Look for a PDF link on the DOI landing page of works without one. |
| `GARRULUS_CONTENT_PDF_LANDING_DAILY_CAP` | `garrulus.content.pdf.landing.daily-cap` | `2000` | Landing pages read per UTC day. |
| `GARRULUS_INSTITUTIONAL_ENABLED` | `garrulus.content.institutional.enabled` | `false` | Institutional TDM route (University of Copenhagen subscriptions). Only after the library has confirmed the licences in writing. |
| `GARRULUS_INSTITUTIONAL_PUBLISHERS` | `garrulus.content.institutional.publishers` | blank | Publishers the institutional route may ask: `ELSEVIER`, `WILEY`. |
| `GARRULUS_INSTITUTIONAL_GROBID_URL` | `garrulus.content.institutional.grobid-url` | blank | GROBID for Wiley's PDFs. |
| `ELSEVIER_API_KEY` | `garrulus.content.institutional.elsevier.api-key` | blank | Elsevier API key. |
| `ELSEVIER_INSTTOKEN` | `garrulus.content.institutional.elsevier.insttoken` | blank | Elsevier institution token (only outside the institution's IP range). |
| `GARRULUS_INSTITUTIONAL_ELSEVIER_DAILY_CAP` | `garrulus.content.institutional.elsevier.daily-cap` | `500` | Elsevier requests per day. |
| `WILEY_TDM_TOKEN` | `garrulus.content.institutional.wiley.token` | blank | Wiley TDM token. |
| `GARRULUS_INSTITUTIONAL_WILEY_DAILY_CAP` | `garrulus.content.institutional.wiley.daily-cap` | `500` | Wiley requests per day. |

### indexer: identifier lookups and translation

| Variable | Property | Default | What it does |
|---|---|---|---|
| `GARRULUS_LINKS_ENABLED` | `garrulus.links.enabled` | `true` | Identifier lookups (Wikidata, IPNI, Plazi, …) on. |
| `GARRULUS_LINKS_SOURCE_CRON` | `garrulus.links.source-cron` | `0 45 1 2 * *` | Monthly lookups for every journal. |
| `GARRULUS_LINKS_RETRY_CRON` | `garrulus.links.retry-cron` | `0 15 6 * * *` | Daily retry of due lookups. |
| `GARRULUS_LINKS_RETRY_PER_DAY` | `garrulus.links.retry-per-day` | `100000` | Subjects per entity retried per day. |
| `GARRULUS_TRANSLATION_ENABLED` | `garrulus.translation.enabled` | `false` | Machine-translated English titles. |
| `GARRULUS_TRANSLATION_URL` | `garrulus.translation.url` | blank | LibreTranslate, e.g. `http://127.0.0.1:5055` (blank = off). |
| `GARRULUS_TRANSLATION_MODEL` | `garrulus.translation.model` | `libretranslate-1.9.6/argos` | Name of the translation model, stored with every translation; change it with a new model. |
| `GARRULUS_TRANSLATION_TIMEOUT` | `garrulus.translation.timeout` | `30s` | Longest wait for one translation. |

### finder-service

Also reads `FINDER_DICTIONARY` (required without `FINDER_DICTIONARY_DIR`), `GNFINDER_URL` and `FINDER_CONFIG` (shared, above).

| Variable | Property | Default | What it does |
|---|---|---|---|
| `FINDER_SERVICE_PORT` | `server.port` | `8095` | Port of the finder service. |
| `FINDER_SERVICE_ADDRESS` | `server.address` | `127.0.0.1` | Address it listens on: loopback only by default. It refuses to start on any other without `FINDER_SERVICE_TOKEN`. |
| `FINDER_SERVICE_TOKEN` | `finder.token` | blank | Token every request has to send as `Authorization: Bearer`; blank = none. |
| `FINDER_SERVICE_MAX_CALLS` | `finder.max-calls` | `0` | Calls that may run at once, the others get a 429; `0` = no limit. |
| `FINDER_DICTIONARY_DIR` | `finder.dictionary-dir` | blank | Folder of `dictionary-<xrKey>.bin`: starts on `FINDER_DICTIONARY`, else on the newest, and loads the one a caller expects without a restart. |

### Not in application.yml

Set through relaxed binding, or read by the tools.

| Variable | Property | Default | What it does |
|---|---|---|---|
| `SERVER_PORT` | `server.port` | `8080` (`web`) | Port of `web`; for a manual run next to a CLB server, e.g. `9080` or `18080`. |
| `SPRING_MAIL_HOST` | `spring.mail.host` | blank | SMTP server of `web`; without it no mail is sent ("mail suppressed" in the log). |
| `SPRING_MAIL_PORT` | `spring.mail.port` | `25` | SMTP port (`1025` for the local Mailpit). |
| `SPRING_MAIL_USERNAME` | `spring.mail.username` | blank | SMTP user. |
| `SPRING_MAIL_PASSWORD` | `spring.mail.password` | blank | SMTP password. |
| `GARRULUS_REGISTRATION_DAILYCAP` | `garrulus.registration.daily-cap` | `200` | Journal registrations all users together may make in 24 hours (`web`). |
| `GARRULUS_HTTP_TRUSTED_HOSTS` | `garrulus.http.trusted-hosts` | blank | `host:port` entries (or URLs, or bare hosts for every port) the indexer may fetch although they are not public: local services only. |
| `GARRULUS_HTTP_MAX_RESPONSE_BYTES` | `garrulus.http.max-response-bytes` | `52428800` | Largest response body the indexer reads (PDFs have their own limit). |
| `GARRULUS_CONTENT_PDF_MAX_BYTES` | `garrulus.content.pdf.max-bytes` | `104857600` | Largest PDF downloaded. |
| `GARRULUS_SERVICES_EUROPEPMC_HOLD` | `garrulus.services.europepmc.hold` | `garrulus.services.hold` | The hold of one service, here Europe PMC (e.g. `30m`): `garrulus.services.<id>.hold` with the id in lower case and dashes (`clb-match`, `grobid`, ...). An unknown id is a WARN at start. |
| `GARRULUS_CONTENT_PDF_SYNC_CRON` | `garrulus.content.pdf.sync-cron` | `0 10 6 * * *` | Daily move of stored PDFs to the store their licence says (`-` = off). |
| `GROBID_URL` | — | `http://localhost:8070` | GROBID for the `eval` CLI (mode B). |
| `GARRULUS_URL` | — | blank | Address of a Garrulus `web` for `scripts/`, with `ADMIN_TOKEN`. |

## Licence

Apache License 2.0, see [LICENSE](LICENSE). Third-party data files keep their own licences, listed in [NOTICE](NOTICE).
