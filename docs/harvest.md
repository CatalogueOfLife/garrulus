# Harvest

Scheduled harvests, layers, routes, the crawling policy, redirects and the coverage monitor (ADR-0004, ADR-0008, ADR-0013). Layer details: feeds.md, repository-layers.md, html-layer.md.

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
    route's last good run began (`last_ok`, set by LIVE and ONBOARDING jobs, not by a backfill; 120 days back if it never ran; Europe PMC at least 14 days back); BLR one job from the end of
    its last DONE run (2 days back without one; a window past 9,000 records is cut by day, Zenodo pages no further than
    10,000). The monthly `PROBE_EUROPEPMC` (`0 0 1 1 * *`) needs the harvest and the Europe PMC switch (the handler
    itself is off with the Europe PMC switch); its new route is ACTIVE for a followed journal with an
    OpenAlex id, else VERIFIED (a journal without an OpenAlex id: the rollout onboards it; a candidate: nothing is
    harvested before an admin promotes it, the rollout then gives it its onboarding pass). A route job that fails writes the route's `last_error`; the attempt that makes
    its task DEAD marks the route BROKEN (no more nightly jobs until `VERIFY_ROUTE` or an admin revives it, see "Broken routes" below). Page
    continuations keep their task's `run_after` (depth first); a page that names itself as the next one ends the job, with
    a note on its run. A second lost OAI resumption token marks a route BROKEN
    in a LIVE job only; an ONBOARDING or BACKFILL pass starts again a day later. A set-less OAI route with `issns` keeps
    only records that carry one of them; a route with `sourceFilter` (a Java regex, case-insensitive, `find()` against each
    `dc:source`, at most 200 characters, e.g. `^Cainozoic Research\b` for natuurtijdschriften.nl, which has no sets) keeps only
    records with a matching `dc:source` (one without is dropped) and then uses `issns` as no filter; an invalid pattern is a 400 on the
    admin routes endpoint and fails `VERIFY_ROUTE`. OAI requests have their own per-host spacing (2 s), apart from the host's
    other traffic. A response that does not parse is read again cut to the document (from `<?xml`, else `<OAI-PMH`, to
    the last `</OAI-PMH>`: an OJS printing PHP notices around it) and without characters XML 1.0 does not allow.

## Crawling policy, coverage and other harvest rules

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
  also reads each origin's TDMRep file (see pdf-route.md). One worker reads a site's
  robots.txt (or its TDMRep file), the others wait for it 2 minutes at most (`RuleFileLock`, ADR-0012, 2026-12-29), then come back later like after an
  outage. `PoliteHttp.checkCrawl`, `observeMeta` and `tdmReserved` are the entry points; a failing
  `crawl_host` read or write is logged and the policy goes on from memory.
- Every answer has a time limit (`garrulus.http.response-timeout`, `GARRULUS_HTTP_RESPONSE_TIMEOUT`, 5m; robots.txt 60 s):
  the exchange, body included, must be complete that long after it was sent (the waits for the host's slot and spacing do
  not count; the client's own 60 s end with the headers). Past it the exchange is cancelled and the call ends as a
  retryable problem without another try. A call with its own deadline (the PDF route, the TDMRep file) has that instead.
- A site that keeps failing is left alone (`SitePauses`, `garrulus.http.site-pause`, `GARRULUS_HTTP_SITE_PAUSE`, 30m; 0
  switches it off): after 3 failed calls in a row, the first at least 5 minutes ago, nothing is sent to it for that long,
  not even for its robots.txt; then one request tests it, without retries, while the others are still refused. An answer
  ends the pause, a failure starts a new one. For every site outside the service register (which has its own hold,
  `docs/services.md`) that is no trusted authority; per limiter key, so all of `zobodat.at` pauses together and a host's
  OAI-PMH channel apart from its pages.
  - A call fails when its last request, after PoliteHttp's retries, got a 502, 503 or 504, or no status line (no
    connection, a timeout, past the call's deadline). Every other status is an answer: a 403, 404, 429 and a plain 500
    too, and one whose body then fails. A host name that does not resolve and an Anubis page say nothing: the bot
    protection of a site answers also while the site behind it is down (ZOBODAT, 2026-12-25). The robots.txt fetch is not
    counted; an unreadable one keeps its own hour.
  - A refused request is a `SitePaused`, a retryable problem like the outage before it: a harvest page comes back after
    `garrulus.harvest.outage-delay` and no route is BROKEN for it, a PDF candidate is `DOWN` (no download counted). A
    redirect into a paused site ends there. The admin Status page counts the refusals as "Stopped"; one INFO line
    says when a pause starts, goes on and ends.
  - In memory only: a restart starts without pauses. Not covered: `JournalPage` (a page someone registers, read once) and
    `StreamingGet` (the services' large files).
- Requests in flight per host key (`HostLimiter.enter` / `tryEnter`, `PoliteHttp`): a host listed in
  `garrulus.http.max-in-flight` (`GARRULUS_HTTP_MAX_IN_FLIGHT`, `host=n,...`, empty by default; each host is read as its
  limiter key, so `www.zobodat.at=1` limits `zobodat.at`; while `garrulus.zobodat.enabled` is on, `zobodat.at` is 1 and its
  interval at least 1 s whatever the configuration says: ZOBODAT allows 1 s between requests and never parallel ones;
  `api.crossref.org`, when not listed, gets Crossref's published limits: 3 at once with `CROSSREF_MAILTO`, else 1 at once
  and 1 s between starts) has a fair semaphore on its limiter, so
  workers queue instead of overlapping. A request enters the slot before the spacing wait and leaves it when its body is
  read or the exchange failed, on every path; a redirect chain enters once per hop, on the hop's own key. Hosts not
  listed take no lock. The key is the host, `*.pensoft.net`, or `zobodat.at` (the site, every subdomain and every channel
  share one limiter and one slot); a channel limiter of another host is not limited. `PoliteHttp.get(uri, headers,
  channel, Duration slotWait)` throws `HostBusy` (nothing sent) when no slot comes free in `slotWait`, or, on any host
  (limited or not), when its turn is further away than `slotWait` and than one interval, so that one request at most
  waits for a slow host (since 2026-12-27; once the call has sent a request, for a redirect hop, a retry or a challenge's
  answer, 30 s, `MAX_SPACING_WAIT`, or one interval); every other call waits as long as it takes; the deadline
  overload (`get(uri, headers, refused, maxBytes, deadline, slotWait)`, PDF route) likewise, and the time spent waiting
  for a slot or the spacing never counts against its `deadline`. A 429 or 5xx backoff, a
  Retry-After (seconds or an HTTP-date, at most 120 s; without one 10 s, and after a 429 of api.crossref.org, whose
  limits count per second, 2, 4 and 8 s: `PoliteHttp.SHORT_PAUSE`) or an I/O backoff of a request
  also pushes the key's limiter, so
  no request to that key (any thread) starts before the pause is over: those that already wait for their turn all move
  back by the same time, in their order and spacing. The spacing of api.crossref.org also finds its own pace
  (`PoliteHttp.SLOWEST`, `HostLimiter.refused`): every 429 makes it 1.5 times as long, up to 10 s (the refusals of requests
  sent before it last grew count once), every answer 2% shorter, down to the configured interval; it settles where about
  one request in 20 is refused, is logged at INFO when it grows, and a restart begins at the configured interval again.
  The pause also holds when the request itself gives up (its last 429 or 503, `getOnce`). The slot wait is part of the "waited" time in the HTTP statistics. `JournalPage`'s pinned
  fetch (`space`) and `StreamingGet` do not take slots.
- Answered bot challenges (ADR-0014, amendment 2026-12-18): `garrulus.http.challenge-hosts` (`GARRULUS_HTTP_CHALLENGE_HOSTS`,
  empty; `host,...`, subdomains included; the VM sets `zobodat.at`) lists the hosts whose owner agreed in writing that
  Garrulus answers their Anubis challenge. `PoliteHttp.get` then sends the challenge cookies (in memory, `ChallengeCookies`)
  to those hosts only; on an Anubis page it computes the SHA-256 proof of work (`AnubisSolver`, at most
  `garrulus.http.challenge-time-limit` 30 s and `challenge-max-difficulty` 6), sends the answer through `challengeStep`
  (the host's limiter and slot, no robots check) and repeats the request once; one solve at a time per host (a request
  challenged while another answered the challenge asks again with its cookies). An Anubis page is never content: when the
  host is not listed, its solving is paused, or the challenge is unsolved or unsupported, `get` throws `ChallengeRefused`
  (non-retryable, status 403, so an HTML issue fails and stores nothing and the PDF route counts a refusal); an unsolved
  one also gives the admin notice `CHALLENGE_UNSOLVED` (one a day per host; the page-derived detail cut to 300 characters,
  a failing notice insert only logged) and pauses solving the host for an hour.
- zobodat.at refused while `garrulus.zobodat.enabled` is off: `PoliteHttp` refuses that site and its subdomains for every
  caller (`HostRefused`, non-retryable, nothing sent, not even robots.txt), whatever route, adapter, discovery or admin
  names them (`HarvestConfig.refusedHosts`); with the switch on it is spaced and limited as above.
- ZOBODAT series (V36, `ZOBODAT_SERIES`, `docs/journal-registry.md` "ZOBODAT series"): `GARRULUS_ZOBODAT_SERIES_CRON`
  (`garrulus.zobodat.series-cron`, `0 0 3 * * SUN` UTC, behind `garrulus.harvest.enabled` and `garrulus.zobodat.enabled`)
  queues the first task of the weekly read of ZOBODAT's series index and series pages (one task per series, so the host's one
  request a second spreads over the run; no run is started while one is queued or running). It creates the series' journals,
  adds them to the collection `zobodat` and creates their HTML routes `{"adapter":"zobodat","series":N}` (PENDING); the HTML cron
  does not visit those routes (`LayerScheduler`), the series job queues a LIVE `HARVEST_HTML` for a followed journal's ACTIVE
  route when its series gained a volume, and a followed or candidate journal's new route gets `VERIFY_ROUTE` at once (a candidate's
  VERIFIED route is only sampled until the journal is followed; the adapter and the
  route's onboarding and backfill: `docs/html-layer.md`). `GARRULUS_ZOBODAT_BASE_URL` (`garrulus.zobodat.base-url`) is the site's address (tests point it at a stub).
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
  this delay instead of failing. The deferred page carries `outageSince`, when its outage started, from deferral to
  deferral (a page that succeeds starts afresh).
- `GARRULUS_HARVEST_OUTAGE_ROUTE_LIMIT` (3d): a route's page that has met an outage this long is given up, because the
  site is down for good or answers that page with a 5xx every time (Arnaldoa's OAI set answered HTTP 500 for 11 days,
  534 deferrals, and the route never became BROKEN). The run is FAILED, a LIVE or ONBOARDING route becomes BROKEN with
  the error and "failing since" (`VERIFY_ROUTE` revives it), a BACKFILL only records the error on the route; the task
  ends DONE. Jobs without a route (Crossref and the other fixed APIs) wait out any outage; the OpenAlex harvest gives up
  the batch of journals that has met one this long, notes it on the run and goes on with the next batch, for no other
  harvest of that window starts while the run is alive.
  A 401, 403, 404 or 410 on a route that harvested before (`last_ok` is set) counts as such an outage too, asked again
  every 3 hours instead of every 30 minutes: one hour of 403 from onlinelibrary.wiley.com used up all attempts of 115
  feeds on 2026-12-14 and stopped them until somebody noticed. On a route that never harvested it fails the job as before.
- Placeholder deposits: a record whose title is a publisher's stand-in (`TitleText.isPlaceholder`: "Title Pending",
  optionally with a number; Meat and Muscle Biology mints DOIs as "Title Pending 26137" dated 10 years ahead) is not
  yet a record of the article. Every harvest skips it (OpenAlex pages, Crossref before its OpenAlex lookup, the
  layers, the snapshot backfill) and none merges it: when only OpenAlex still has the placeholder, Crossref's
  metadata goes in and the re-check treats OpenAlex as not found. The real deposit is indexed again by Crossref (and
  updated in OpenAlex) and comes in as a new work.

## Redirects and trusted hosts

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

## Routes

- Routes (M6, `source_route`): `GET /api/admin/sources/{id}/routes`; `POST /api/admin/sources/{id}/routes` with
  `{"layer":"OAI"|"MAGTECH"|"EUROPEPMC"|"FEED"|"ZENODO"|"DATACITE"|"JSTAGE"|"HTML","config":{…}}` stores the route PENDING (origin ADMIN) and enqueues
  `VERIFY_ROUTE` (202; 409 if the source has that route; 400 unless the config's `base`/`site`/`url` (FEED: `{"url":…}`, `scope` `journal`, or blank; `multi` is a 400 here ("a publisher feed belongs to no journal: add it on the Routes tab"; the bare phrase is the BROKEN reason of a journal's route), add it with `POST /api/admin/routes`; any other scope "unknown feed scope: <v>") is an http(s) URL of a
  public host: the name is resolved there, the only outbound request of `web`, and every address must be public, not
  loopback, link-local or private; single-label and unresolvable names are refused too); `PATCH /api/admin/sources/{id}/routes/{routeId}`
  with `{"status":"PAUSED"|"ACTIVE"}`. ACTIVE is an admin override: it skips `VERIFY_ROUTE`, also for a PENDING or
  BROKEN route (the journal page asks before it activates such a route). `POST
  /api/admin/sources/{id}/routes/{routeId}/verify` queues `VERIFY_ROUTE` again (202, LIVE, key `verify-route:<id>`, so a
  queued check is not doubled, and one queued at a lower priority (the ZOBODAT job's, seeding's) is raised to LIVE; 404 for a
  route of another journal). `DELETE /api/admin/sources/{id}/routes/{routeId}`
  removes the route for good with its HTML layer state (204; 404 as for verify); queued tasks of the route end on their
  own (a harvest running at that moment may fail one attempt first). When a followed, active, not ceased journal
  without an OpenAlex id that is not onboarded has no PENDING, VERIFIED or ACTIVE route left afterwards (whatever the
  deleted route's status), `ONBOARD_SOURCE` is queued (BACKGROUND, key `onboard:<id>`), as `VERIFY_ROUTE` does when it
  marks such a journal's last usable route BROKEN. A deleted SEED, DISCOVERED or REGISTERED route may be added again by the path that
  found it (seeding, feed discovery, the Europe PMC probe, OAI beacons, candidate hints, the ZOBODAT job); a PAUSED row
  keeps it out, so pause such a route rather than delete it. `GET /api/admin/routes?layer=&status=&q=&limit=&offset=`
  lists the routes of all journals, newest first, as `{"total","items"}` with the journal's id, title, tier, active flag
  and publication status (`q`: the journal title or the config text, e.g. a base URL or set; limit at most 500): the
  admin Routes tab, with Pause, Activate, Verify again and Delete (the journal page has the same buttons). Routes are added on the journal's page. Publisher feeds (phase 6)
  have no journal: `POST /api/admin/routes` with `{"layer":"FEED","config":{"url":…,"scope":"multi"}}` (the URL passes the
  same public-host check) stores one PENDING (origin ADMIN, `source_id` null) and queues `VERIFY_ROUTE` (202 `{"id": routeId}`;
  400 for another layer or scope or a bad URL; 409 `{"routeId","sourceId","sourceTitle"}` when any `FEED` route, a journal's or
  a publisher's, reads that URL, and the same 409 from `POST /api/admin/sources/{id}/routes` when a publisher feed holds the
  URL); `PATCH /api/admin/routes/{routeId}` (`PAUSED`|`ACTIVE`), `POST /api/admin/routes/{routeId}/verify` and
  `DELETE /api/admin/routes/{routeId}` work for any
  route, while the per-source endpoints answer 404 for a publisher feed. The 409 compares the URL string exactly. `GET
  /api/admin/routes` lists them with null journal fields; the Routes tab shows "publisher feed" for them and has "Add a
  publisher feed".
  - OAI Dublin Core: a `dc:title` that starts with the journal's own title and a slash or colon ("Linzer biologische
    Beiträge / Synopsis of …", as epub.jku.at writes every title) loses that start (`JournalTitleKey` comparison), and
    a CC licence named in words in `dc:rights` ("CC BY 4.0", "CC0 1.0") maps like its URL.

- Task types: `SEED_ROUTES` (`{}`, the routes of `indexer/src/main/resources/routes-seed.tsv` for the journals with
  those ISSNs), `VERIFY_ROUTE` (`{"routeId":n}`: pass → VERIFIED, or ACTIVE when the route was onboarded before or
  its journal has an OpenAlex id and is not onboarded yet; a FEED route: ACTIVE when its journal is onboarded, else
  VERIFIED; fail → BROKEN with the reason; a crawl `ROBOTS_UNAVAILABLE` defers it; a route of a layer whose `garrulus.layers.<layer>.enabled` is false is not verified: the task ends DONE with an INFO, the route stays as it is and nothing is requested, "Verify again" after switching on), `LOOKUP_SITE`, `DISCOVER_FEEDS`,
  `DISCOVER_FEEDS_ALL` (phase 4, see feeds.md), `HARVEST_<OAI|MAGTECH|FEED|EUROPEPMC|ZENODO|DATACITE|JSTAGE|HTML>`
  (a layer job, enqueued by the crons and rollout; by hand `{"scope":"r<routeId>","routeId":n,"sourceIds":[sourceId],
  "from":"yyyy-mm-dd","until":null,"mode":"LIVE"|"ONBOARDING"|"BACKFILL"}`), `ROUTE_BACKFILL`
  (`{"sourceId":n,"force":false}`: the journal's ACTIVE routes not yet backfilled in `BACKFILL` mode from 2000 to
  120 days ago, plus `HARVEST_CROSSREF_HISTORY` by its ISSNs unless it ran before (`source.crossref_history_at`);
  `force` reads both again; a job with a live page is never started twice). The history reads one publication year
  per offset listing (sorted by DOI creation), a year past Crossref's 10,000 offsets month by month; a month past
  them is cut and noted on the run's error.
- Broken routes (`BrokenRouteScheduler`, daily 08:30 UTC): `source_route.broken_at` is the time a route became BROKEN (V41).
  - Behind the harvest switch, `VERIFY_ROUTE` (BACKGROUND) is queued for a BROKEN route 1, 3 and 7 days after it broke, then
    every 30 days. `broken_checks` counts these checks and starts again only when the route has harvested, so a route that
    passes and breaks again waits longer each time. Not for a journal that is not harvested, a switched-off layer, or a
    route that waits for an admin: its site opted out (`opt_out`), its HTML adapter failed twice (`HTML_ADAPTER_BROKEN`) or
    its long passes lost their tokens too often (`ROUTE_RESTART_CAP`).
  - One admin notice `ROUTES_BROKEN` per host and day (key `routes-broken:<host>:<day>`; the layer's name for a fixed
    API) names the routes that broke that day and still are, the first 20 with their errors. The last 7 full days are
    looked at. The two kinds above have notices of their own.
  - DEAD harvest tasks of a route that has harvested since are deleted.
  - Monthly (2nd, 01:45 UTC, harvest switch) the backfill of onboarded ACTIVE routes without `backfilled_at` is queued
    again, for journals without an OpenAlex id and ZOBODAT routes: a backfill given up after an outage left no other trace.
- The nightly rollout (`garrulus.layers.rollout-cron`, `0 30 0 * * *` UTC, behind the harvest switch) starts the
  `ONBOARDING` pass (120 days, `REPROCESS`) of up to `garrulus.layers.rollout-per-night` (20) VERIFIED routes of
  active followed journals (not one whose onboarding pass went DEAD since its last verification). The pass's last
  page makes the route ACTIVE; for a journal without an OpenAlex id it
  also onboards the journal (then `PROBE_EUROPEPMC`) and starts its route backfill. An OAI backfill reads the whole
  repository (no `from`), a Europe PMC backfill asks by `FIRST_PDATE`.
