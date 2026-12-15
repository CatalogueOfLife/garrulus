# M6d dev check (crawling policy, URL identifier, journals without ISSN, feeds, site lookup and feed discovery, repository layers)

The dev check of M6d phases 1, 2, 4, 5 and 6 (ADR-0013 and its 2026-12-09 amendments). Two parts: a local run on the dev-run database of `docs/archive/dev-checks/m2-dev-run.md`
(pending), and the checklist for garrulus.app, where everything that needs real nights, real sites or a week of logs runs.
**Every production step below needs Markus's go-ahead before it is done.** Phases 4 (site lookup, feed discovery) and 5 (Zenodo, DataCite and J-STAGE layers, OAI `sourceFilter`) have their own
sections below; phase 6 (publisher feeds) has its own section too; phase 3 of the spec (PDF route) is not built and not checked here. Paths are
relative to the run directory; `data/run/psql.sh -c "..."` is the psql helper of the dev run.

The admin calls use this helper (manual run on 18080, `ADMIN_TOKEN` set as in CLAUDE.md):

```
task() { curl -s -X POST localhost:18080/api/admin/tasks -H "X-Admin-Token: $ADMIN_TOKEN" \
  -H 'Content-Type: application/json' -d "$1"; echo; }
adm() { curl -s -H "X-Admin-Token: $ADMIN_TOKEN" -H 'Content-Type: application/json' "$@"; echo; }
```

## Local run (pending)

Runs once, after the final review's fix wave. Use the local ports (`SERVER_PORT=18080`, `GARRULUS_INDEXER_PORT=18081`),
never 8080/8081. The harvest switch stays off (`GARRULUS_HARVEST_ENABLED` unset): the feed jobs below are enqueued by
hand. The laptop's nights do not count.

1. **Build and test:** `mvn -B verify`, then `cd frontend && npm test && npm run build`, all green.
2. **Deploy:** jars from `main` into `data/run/` (the previous ones kept as `*-2026-12-0x-pre-m6d.jar`), then restart
   **the indexer first (it migrates), then web** (a web started first refuses to start against the older schema). V14
   adds `source.homepage`, `homepage_set_by`, `source_route.http_etag`, `http_last_modified`, `opt_out` and the table
   `crawl_host`; V15 adds the two admin ISSN lists.

   ```
   data/run/psql.sh -c "select version, success, execution_time from flyway_schema_history order by installed_rank desc limit 2"
   ```

3. **A journal without ISSN, with a feed route** (journal page, "Add a journal", form without ISSN; or the call):

   ```
   adm -X POST localhost:18080/api/admin/sources -d '{"title":"Giornale italiano di entomologia (feed check)","homepage":"https://giornaleitalianodientomologia.blogspot.com/","tier":"FOLLOWED","route":{"layer":"FEED","config":{"url":"https://giornaleitalianodientomologia.blogspot.com/feeds/posts/default"}}}'
   data/run/psql.sh -c "select s.id, s.title, s.origin, s.homepage, s.homepage_set_by, r.id route, r.status, r.last_error from source s join source_route r on r.source_id = s.id where s.title like '%(feed check)'"
   ```

   Expected: the route is VERIFIED within seconds (`VERIFY_ROUTE`: a feed with items; the journal has no works yet, so
   the membership check is skipped) and the journal is not onboarded. Posting the same title and homepage again is a 409.
   With the harvest switch off the rollout does not run, so give the route its onboarding pass by hand (it reads the feed
   once, onboards the journal and makes the route ACTIVE). `<sid>` and `<rid>` are the ids from the query:

   ```
   task '{"type":"HARVEST_FEED","payload":{"scope":"r<rid>","routeId":<rid>,"sourceIds":[<sid>],"from":"2026-10-01","until":null,"mode":"ONBOARDING"},"priority":"REPROCESS","dedupKey":"harvest:feed:manual:onboarding"}'
   ```

4. **Works with `FEED` sightings and abstracts:**

   ```
   data/run/psql.sh -c "select state, text_level, count(*) from work where source_id = <sid> group by 1,2"
   data/run/psql.sh -c "select s.layer, count(*) from work_sighting s join work w on w.id = s.work_id where w.source_id = <sid> group by 1"
   data/run/psql.sh -c "select abstract_jats_source, count(*), count(*) filter (where abstract_jats is not null) with_abstract from work where source_id = <sid> group by 1"
   data/run/psql.sh -c "select scheme, count(*) from work_identifier i join work w on w.id = i.work_id where w.source_id = <sid> group by 1"
   data/run/psql.sh -c "select http_etag, http_last_modified, last_ok, last_error, onboarded_at from source_route where id = <rid>"
   ```

   Expected: works with `FEED` sightings; items with a body have a FEED abstract (no teasers, no citation lines; italics
   of names kept); a `URL` identifier on every work. Blogger items carry no DOI, so each new item is read from its page,
   at most `garrulus.feeds.page-requests-per-run` (50) per job; 50 pages at 5 s is over four minutes, and the rest are
   stored from the feed alone and read by the next job. `last_error` is empty or one of the two route messages of ADR-0013
   (announcement posts that share one link are counted there). Look at 10 titles by hand and list the non-articles that
   got in (announcements, calls).
5. **A second run is a 304:** the same payload with `"mode":"LIVE"` and `"dedupKey":"harvest:feed:manual:live-1"`.

   ```
   data/run/psql.sh -c "select key, calls, ok, time_ms from http_stats where kind = 'HOST' and key like '%blogspot%' order by period_end desc limit 4"
   data/run/psql.sh -c "select count(*) from work where source_id = <sid>"
   data/run/psql.sh -c "select state, error, works_new from harvest_run where adapter like 'FEED%' order by id desc limit 3"
   ```

   Expected: the work count is unchanged (no duplicates), the run has `works_new` 0. If the site answers 200 instead of
   304 (no validators), the count is still unchanged; note which. `http_stats` rows appear 10 minutes after the calls
   (`GARRULUS_HTTP_STATS_INTERVAL`).
6. **Feed routes on journals that have works** (Pensoft and Wiley): in the dev database pick a Pensoft journal (ZooKeys,
   issns `1313-2989`/`1313-2970`) and a Wiley one, and add the routes on their journal pages (or `POST
   /api/admin/sources/{id}/routes`):

   ```
   adm -X POST localhost:18080/api/admin/sources/<zookeys id>/routes -d '{"layer":"FEED","config":{"url":"https://zookeys.pensoft.net/rss.php"}}'
   adm -X POST localhost:18080/api/admin/sources/<wiley id>/routes -d '{"layer":"FEED","config":{"url":"https://onlinelibrary.wiley.com/feed/<eissn without hyphen>/most-recent"}}'
   ```

   Expected: both verify and are ACTIVE at once (the journals are onboarded): the first 20 items matched stored works by
   DOI. If a site's robots.txt disallows the feed the route is BROKEN with "robots.txt disallows …" (that is the policy, not
   a bug); set `GARRULUS_CRAWL_HOST_DELAYS=onlinelibrary.wiley.com=1s` to read Wiley at a larger rate once Markus agrees.
   Enqueue one `LIVE` `HARVEST_FEED` per route (payload as in step 3, `"from":"<today minus 3 days>"`) and compare before
   and after:

   ```
   data/run/psql.sh -c "select count(*) filter (where abstract_jats is null and abstract is null) no_abstract, count(*) from work where source_id = <id>"
   data/run/psql.sh -c "select w.doi, count(*) from work w where w.source_id = <id> and w.doi is not null group by 1 having count(*) > 1"
   ```

   Expected: works that had no abstract have the feed's (`abstract_jats_source` FEED), works with a plain or Crossref
   abstract keep it, no duplicate DOI, and the feed's date does not move a work that has one.
7. **robots.txt:** no local test site is needed. `CrawlPolicyTest`, `VerifyRouteHandlerIT` and `FeedLayerIT` stub a
   disallowing robots.txt (the route goes BROKEN, "robots.txt disallows …"), a `Content-Signal: search=no` (BROKEN,
   `opt_out` "search=no") and a robots.txt that answers 503 (the task is deferred, the route unchanged). Look at what the
   dev run stored for the hosts above: `data/run/psql.sh -c "select host_key, robots_status, content_signal, tdm_reserved_at, search_refused from crawl_host"`.
8. **Admin ISSNs and homepage:** on a journal's page add a wrong ISSN and remove it again, set a homepage; run the
   monthly seeding by hand (`SEED_SOURCES`) and `IDENTIFY_SOURCE` for that journal: the homepage and both edits survive.
9. **Browser** (Markus): the Journals page's "no ISSN" form, a journal page with homepage, ISSN add/remove, FEED in the
   route form (config example), the opt-out flag in the route tables, the warning on a followed journal with no route.

## garrulus.app checklist

Done after deploy, in this order. **No step is taken without Markus's go-ahead**, and none touches ZOBODAT (nothing is
fetched from zobodat.at before the video call of 2026-12-18; the research lists two ZOBODAT journals and PDFs hosted
there, none of them is touched here).

### 1. Deploy

- **web and indexer with V14 and V15**, the indexer first; `web` validates the schema. No new environment variable is
  needed: the crawl policy and the feed layer have working defaults. Optional: `GARRULUS_CRAWL_MIN_DELAY` (5s),
  `GARRULUS_CRAWL_HOST_DELAYS`, `GARRULUS_LAYERS_FEED_ENABLED`, `GARRULUS_LAYERS_FEED_CRON`,
  `GARRULUS_FEEDS_PAGE_REQUESTS_PER_RUN`; `GARRULUS_INDEXER_TYPE_LIMITS` gains `HARVEST_FEED=3` by default, so a deploy
  that set the variable itself must add it.
- With no FEED route nothing polls: the layer is inert until step 2. The robots.txt policy applies at once to every
  journal-site fetch (Magtech sites, registration by URL, article pages): read `crawl_host` and the WARN lines after a
  day.

  ```
  select robots_status, count(*) from crawl_host group by 1 order by 2 desc;
  select host_key, robots_status from crawl_host where robots_status is null or robots_status >= 429;
  ```

  A Magtech site whose robots.txt disallows its feed, or that sends `search=no`, is now refused: the route goes BROKEN
  at once with the reason (and `opt_out` "search=no"), as a feed route does; the task ends DONE without using up its
  attempts. A disallowed article page only leaves that item stored from the feed alone. List them with
  `select s.title, r.last_error from source_route r join source s on s.id = r.source_id where r.layer = 'MAGTECH' and r.status = 'BROKEN'`
  and tell Markus before reviving any.

### 2. The feed routes of the research

Six journals, one `POST /api/admin/sources/{id}/routes` each, or "Add a journal" for the ones Garrulus does not know.
URLs as found by the research (`docs/research/2026-12-09-journals-without-openalex.md`, "Structured routes found"); each
is verified by `VERIFY_ROUTE` when it is added, so a wrong one shows as BROKEN with a reason.

| Journal | Garrulus | Feed |
|---|---|---|
| Giornale italiano di entomologia | known by ISSN 0392-7296 | `https://giornaleitalianodientomologia.blogspot.com/feeds/posts/default` (Atom; Blogger, 212 posts, no DOI) |
| Ephemera | ISSN 3077-8549 first (step 3), the research input 1473-2866 is unconfirmed | `https://ephemera.insectes.org/publication/feed/` (RSS 2.0, 10 items, abstracts, no DOI; `dc:creator` is the site editor, not the authors) |
| Richardiana | known by ISSN 1626-3596 | `https://richardiana.jardinbotaniquedeguyane.com/feed/` (WordPress) |
| Suara Serangga Papua | known by ISSN 1978-9807 | `https://www.sugapa.org/feed/` (WordPress) |
| Botanicheskii Zhurnal | print 0006-8136, online 2658-6339 | `https://journals.eco-vector.com/0006-8136/gateway/plugin/WebFeedGatewayPlugin/atom` (OJS; current issue) |
| Taxonomy and Biosystematics | not in Garrulus (add with its homepage, ISSN 3115-9001 optional) | `https://tbj.ui.ac.ir/ju.rss` |

For each: the route's status (ACTIVE for an onboarded journal, else VERIFIED and the rollout onboards it), `last_error`,
the first run's works (`work_sighting` layer FEED), and a hand look at ten titles for non-articles. Expected hazards:
WordPress feeds of societies carry news (the verification rejects a feed none of whose first 20 items matches the
journal, but a journal without works passes on format alone), Blogger announcements share a link or a DOI (the route's
`last_error` counts them), Ephemera's author field is wrong (authors are not used from a feed for matching).

### 3. The 14 ISSN corrections (via `addIssns`)

`PATCH /api/admin/sources/{id}` with `{"addIssns":[…]}` (a journal page: "Add ISSN"); an ISSN another journal holds is a
409 naming it (merge by hand, ask first). Each add queues `IDENTIFY_SOURCE`, which completes the journal and folds a
duplicate. The edits are sticky (V15), the seeding keeps them. List as in the spec:

| Journal | ISSN(s) to add |
|---|---|
| Biologija | 2029-0578 |
| Journal of the International Heteropterists' Society | 3021-1182 |
| Zoologicheskii Zhurnal / Russian Journal of Zoology | 3034-5456 |
| International Journal of Nature and Life Sciences | 2602-2397 |
| Sistematicheskie zametki (Tomsk) | 2076-4103 |
| Papéis Avulsos de Zoologia | 1807-0205 |
| Microbiology (Mikrobiologiya) | 0026-2617 |
| Historia naturalis bulgarica | 2603-3186 |
| Papahou: Records of the Auckland Museum | 3021-3576 |
| Studies and Reports, Taxonomical Series | 1805-5648 |
| Venus | 1348-2955, 2189-7697 |
| Acta Phytotaxonomica et Geobotanica | 1346-7565, 2189-7042 |
| Koleopterologische Rundschau | 2960-4591 |
| Ephemera | 3077-8549 |

Afterwards, per journal: `select issns, issn_l, issns_added_by_admin from source where id = <id>`; after the next monthly
seeding the added ISSNs are still there.

### 4. After a week

- **HTTP:** the FEED job and page-read traffic and the policy's spacing, per host:

  ```
  select key, sum(calls) calls, sum(wait_ms)/1000 wait_s, max(max_wait_ms)/1000 max_wait_s, sum(ok) ok, sum(client_errors) c4xx, sum(server_errors) c5xx, sum(io_errors) io
    from http_stats where kind = 'HOST' group by 1 order by 2 desc limit 30;
  ```

  Or the Status page "Outbound HTTP". Each journal host shows at least 5 s between requests (a `Crawl-delay` more), no host
  has more than a few `robots.txt` calls a day, and the `HARVEST_FEED` page reads do not hold workers for long (`taskFlow`:
  `medianSeconds`, `p90Seconds`, and whether `RESOLVE_CONTENT` waits behind them).
- **Coverage contribution of FEED** (the measure of the timeliness goal): `GET /api/admin/layers?days=28`, or

  ```
  select layer, sum(first_found) first_found, sum(only_found) only_found from layer_contribution where day > current_date - 8 group by 1 order by 2 desc;
  select layer, state, count(*) from layer_health where day > current_date - 8 group by 1,2 order by 1,2;
  ```

  FEED first-found is the number of works the feeds delivered before Crossref and OpenAlex; only-found those no other
  layer has (the DOI-less journals). A FEED health of FAILING or DEGRADED with no failing route is the unconditional
  poll (a feed that sends no validators) or a feed that stopped: look at `source_route.last_error`.
- **Feed routes:** `select status, count(*) from source_route where layer = 'FEED' group by 1`, and every BROKEN one with its
  `last_error` and `opt_out`; a TDM reservation is recorded only in `crawl_host`: `select host_key, content_signal, tdm_reserved_at from crawl_host where tdm_reserved_at is not null or content_signal is not null`.
- **Quality:** 30 FEED works by hand (title, date, abstract, type): items that are not articles, wrong dates (the work's
  date against the page), teaser abstracts kept, duplicates of a later Crossref work (same title, two rows; the merge
  should have joined them by DOI or URL):

  ```
  select w.id, w.title, w.publication_date, w.abstract_jats_source from work w join work_sighting s on s.work_id = w.id and s.layer = 'FEED' order by random() limit 30;
  select lower(title), count(*) from work where source_id in (select source_id from source_route where layer = 'FEED') group by 1 having count(*) > 1 order by 2 desc limit 20;
  ```

- **Alert timeliness:** the hours between a work's first `FEED` sighting and its first Crossref or OpenAlex sighting
  (`work_sighting.first_seen` of the two layers, per work): a median of a few hours to a day is the expected gain; the spec's
  per-day measure on the Status page is later work.

  ```
  select percentile_cont(0.5) within group (order by extract(epoch from (o.first_seen - f.first_seen)) / 3600) median_hours, count(*)
    from work_sighting f join work_sighting o on o.work_id = f.work_id and o.layer in ('CROSSREF','OPENALEX') where f.layer = 'FEED' and o.first_seen > f.first_seen;
  ```

## Phase 4: site lookup and feed discovery

Built 2026-12-09 (V16; ADR-0013, amendment). The deploy changes nothing by itself: `GARRULUS_DISCOVERY_FEEDS_ENABLED` is
false, no migration or start enqueues discovery, the template rows are unchecked and zobodat.at is excluded. The lookup
needs a public address, so it cannot be tried on a local test page through `web` (`RouteConfigCheck` refuses loopback
and private addresses, and the indexer's `JournalPage` trusts no local host): the WireMock tests cover the site
side, and the local run below covers what needs no site.

### Local run (pending)

Same ports and rules as the local run above (18080/18081, harvest switch off, `GARRULUS_DISCOVERY_FEEDS_ENABLED` unset).
Nothing here fetches a real site: an excluded host is refused before any request, and a journal without a homepage
makes no request.

1. **Tests that carry the site side:** `mvn -B -pl indexer -am verify -Dit.test='SiteLookupIT,DiscoverFeedsIT,VerifyRouteHandlerIT,RegistrationResolverIT,CoverageCheckHandlerIT' -Dtest='FeedCheckTest,FeedTemplatesTest,FeedCandidatesTest,JournalMatcherTest,PageFactsTest,FeedDiscoverySchedulerTest' -Dsurefire.failIfNoSpecifiedTests=false`
   (WireMock sites: an OJS journal with its gateway feed and OAI endpoint, a WordPress society with a news feed, Blogger,
   a publisher feed of several journals, robots.txt and `search=no` refusals, a redirect into an excluded host), and in
   `web` `AdminLookupControllerIT`, `AdminSourceControllerIT`. All green.
2. **Migration:** `data/run/psql.sh -c "\d site_lookup"`, `\d source_feed_discovery`, `\d feed_lead` exist; the indexer was
   deployed before web.
3. **A lookup the web refuses, and one the indexer refuses:**

   ```
   adm -X POST localhost:18080/api/admin/lookups -d '{"url":"http://localhost:8080/"}'
   id=$(adm -X POST localhost:18080/api/admin/lookups -d '{"url":"https://www.zobodat.at/"}' | sed 's/.*"id":\([0-9]*\).*/\1/')
   sleep 5; adm localhost:18080/api/admin/lookups/$id
   data/run/psql.sh -c "select http_stats.key from http_stats where key like '%zobodat%'"
   ```

   Expected: the first answers 400 `{"error":"url …"}` (not a public address); the second becomes `FAILED` with reason
   "excluded host", `result.feeds` empty, and no request to zobodat.at (no `http_stats` or `crawl_host` row for it). The
   same address again within an hour returns the same id unless `"force":true`, except after a FAILED lookup: a failed one
   is never reused (here: a new id). While a lookup is QUEUED its page says "Waiting in the queue".
4. **Discovery refuses without fetching:** on a followed journal of the dev database that has no homepage
   (`select id, title from source where active and tier = 'FOLLOWED' and homepage is null and not exists (select 1 from source_route r where r.source_id = source.id and r.layer = 'FEED') limit 3`)
   and on one whose homepage an admin sets to a zobodat.at address (`PATCH homepage`):

   ```
   adm -X POST localhost:18080/api/admin/sources/<no homepage id>/discover-feeds
   adm -X POST localhost:18080/api/admin/sources/<zobodat id>/discover-feeds
   data/run/psql.sh -c "select source_id, outcome, run_at, jsonb_array_length(candidates) from source_feed_discovery"
   ```

   Expected (the indexer log has one INFO line each): `NO_HOMEPAGE` (discovery uses no template for a journal without a
   homepage, checked or not, R15) and `REFUSED`. Reset the homepage of the second journal afterwards. Then the switch: an automatic task does nothing while
   it is off:

   ```
   task '{"type":"DISCOVER_FEEDS","payload":{"sourceId":<no homepage id>,"auto":true},"priority":"BACKFILL","dedupKey":"discover-feeds:<no homepage id>"}'
   ```

   Expected: DONE, INFO "feed discovery is switched off", the `source_feed_discovery` row unchanged. A second "Discover now"
   click while the first is queued is one task (`discover-feeds:<id>:now`; the sweep's tasks are `:manual`, the automatic
   ones have no suffix, so a click never waits behind either). **Do not start `DISCOVER_FEEDS_ALL` on the dev
   database:** it would read the homepages of every followed journal there.
5. **Search by site:** the Journals page search with a followed journal's homepage URL, with its host alone (every journal
   on it), with a feed route's URL (the journal that has it), and with a platform host plus a path.
6. **The measure:** `task '{"type":"COVERAGE_CHECK","payload":{"day":"<yesterday>"},"priority":"LIVE","dedupKey":"coverage-check:manual-p4"}'`,
   then `data/run/psql.sh -c "select * from feed_lead order by day desc limit 2"` and `GET /api/admin/status`: `feedLead` is
   the newest row (works 0 and `medianHours` null until feeds ran).
7. **Browser** (Markus): the "Look up a website" box and the result page `/admin/lookups/<id>` (polling, the failed state with
   its reason, "Waiting in the queue" while QUEUED, the disabled "Add as feed route" for a feed the journal already has,
   "publisher feed" and no "Add as feed route" for a feed of several journals; phase 6 adds "Add as publisher feed"), "Discover now" and the outcome with its candidates
   on a journal's page, the Status page's "Feed lead" line.

### garrulus.app checklist (phase 4)

After the deploy of V16 (indexer first, then web). **Each step needs Markus's go-ahead.** Nothing touches zobodat.at, which
stays in `garrulus.discovery.feeds.exclude-hosts` until the call of 2026-12-18 and what is agreed there (then the list is
changed in the server env, not in code).

1. **The type limit.** The server sets `GARRULUS_INDEXER_TYPE_LIMITS` itself, so the new default does not reach it: add
   `DISCOVER_FEEDS=2` (the default line reads `RESOLVE_CONTENT=10,LINK_WORK=4,BACKFILL_FILE=4,HARVEST_FEED=3,HARVEST_JSTAGE=2,DISCOVER_FEEDS=2`,
   plus whatever else the server has) and restart the indexer. Without it discovery runs at the full worker count.
   Check: `GET /api/admin/status`, `taskFlow` shows `DISCOVER_FEEDS` once it runs; never more than 2 RUNNING.
2. **Check every template row live and fill `checked`.** Rows in `indexer/src/main/resources/feed-templates.tsv`: Wiley,
   Taylor & Francis, MDPI (expected to fail: 403 seen in the 2026-11 research), Pensoft, Eco-Vector, Sinaweb (`*.ac.ir`),
   Blogger, Nature Portfolio (`*.nature.com`), DergiPark (both hosts), and the two OJS gateway rows. For each, find followed journals on that host:

   ```
   select s.id, s.title, s.homepage, s.issns from source s
    where s.active and s.tier = 'FOLLOWED' and s.publication_status = 'ACTIVE' and s.homepage ilike '%<host>%' limit 5;
   ```

   Look up the journal's homepage on the Journals page ("Look up a website", one at a time, a lookup takes up to 90 s and
   the crawl delays hold). A row **passes** when the lookup lists the template's feed with origin `template`, format
   known, items, and belongs `YES` for the matched journal (check two journals per row where the host has two), and is
   not marked "publisher feed" (a feed of several journals is never ★ nor a route). **A lookup of a Pensoft or MDPI site
   must not ★ a publisher feed**: `www.pensoft.net/rss.php` (the `*.pensoft.net` row with `{sub}` = `www`) is likely
   publisher-wide, so narrow the `*.pensoft.net` row to the journal subdomains (or list them) and the `*.ac.ir` row to the
   Sinaweb journal hosts that pass before checking them. Discovery uses a row only for a journal whose homepage is on the row's host (R15), so the Wiley row (`*.wiley.com`) is checked
   with Wiley journals that have a homepage on `onlinelibrary.wiley.com`. The Journals page's filters "Without a working
   route" FEED and "Has a homepage" list the journals discovery can still reach. A row that fails stays unchecked, with the
   reason in its note; MDPI most likely. Fill `checked` (the date, `YYYY-MM-DD`) of the passing rows, rebuild and deploy the indexer, and commit
   `feed-templates.tsv` (`docs: feed template rows checked live`). Discovery uses a row only from then on.
3. **Lookups of the research journals** (`docs/research/2026-12-09-journals-without-openalex.md`, the `homepage` column of
   its `.tsv`): the six journals of section 2 of the checklist above (Giornale italiano di entomologia, Ephemera,
   Richardiana, Suara Serangga Papua, Botanicheskii Zhurnal, Taxonomy and Biosystematics), then ten more with a
   platform of OJS, WordPress or Blogger. Per lookup: the matched journal (or none: "New journal from this site"), the
   feeds with their format, items, DOI and abstract shares and belongs, the recommended one against the research's feed,
   the OAI hint. Note every wrong match, every news feed marked `YES` or recommended, every feed missed that the research
   found. Add routes through "Add as feed route" only after looking (it is the same as the checklist's step 2). A
   registration by URL now suggests a feed only on the page's own host (R12), and a registered or discovered feed route
   passes `VERIFY_ROUTE` only with positive evidence (`YES`, R13): a registered journal's feed whose items carry no ISSN
   waits for works or for an admin's ACTIVE.
4. **`DISCOVER_FEEDS` on five journals by hand:** five followed journals with a homepage and no feed route, from different
   platforms (one OJS, one WordPress, one Wiley or Pensoft by a checked row, one Blogger, one without an expected feed),
   "Discover now" on each journal's page. Then:

   ```
   select s.id, s.title, d.outcome, d.run_at, jsonb_array_length(d.candidates) candidates from source_feed_discovery d join source s on s.id = d.source_id order by d.run_at desc limit 10;
   select r.id, r.source_id, r.status, r.origin, r.config from source_route r where r.layer = 'FEED' and r.origin = 'DISCOVERED';
   ```

   Expected: `ROUTE_ADDED` only where the feed belongs by items or evidence (open each added feed, read ten titles);
   `UNCONFIRMED` where the only feed is a society's news feed, with the candidates on the journal's page. Each discovered
   route is ACTIVE (onboarded journal) or VERIFIED. The `http_stats` hosts show the crawl delays kept (at least 5 s).
5. **Switch discovery on:** `GARRULUS_DISCOVERY_FEEDS_ENABLED=true` in the server env and restart the indexer. This
   starts nothing: it arms the triggers (a promotion, an identification, the monthly cron on the 2nd at 02:00 UTC, which
   takes no journal that has no outcome). Check the indexer log for the first promotion or identification, if any.
6. **The sweep:** `DISCOVER_FEEDS_ALL {"afterId":0,"batch":200}` at `REPROCESS` (its tasks take the sweep's priority;
   at `BACKFILL` they would wait behind a snapshot backfill's content tasks; dedup key `discover-feeds-all:manual`;
   `batch` at most 5000, each continuation is keyed `discover-feeds-all:<last id>`; the monthly cron takes at most 5000
   journals per run).
   About 2,200 followed journals at two tasks and 5 s between requests per host take some days. Watch `taskFlow` and the
   outcomes after a day:

   ```
   select outcome, count(*) from source_feed_discovery group by 1 order by 2 desc;
   select count(*) from source_route where layer = 'FEED' and origin = 'DISCOVERED' group by status;
   select s.title, r.config from source_route r join source s on s.id = r.source_id where r.origin = 'DISCOVERED' order by random() limit 30;
   ```

   Read the 30 by hand for feeds that are not the journal's. `NO_FEED` and `REFUSED` counts show the sites that walled the
   crawler: `select s.homepage from source_feed_discovery d join source s on s.id = d.source_id where d.outcome = 'REFUSED'`.
   Stop the sweep (`UPDATE task SET state = 'DEAD' WHERE type IN ('DISCOVER_FEEDS', 'DISCOVER_FEEDS_ALL') AND state = 'QUEUED'`, with Markus) if the
   wrong-feed rate is more than a few in 30.
7. **More templates from the data:** the most frequent homepage hosts of the followed journals, to see which publishers
   deserve a row (each new row ships unchecked and goes through step 2):

   ```
   select regexp_replace(lower(substring(homepage from '^https?://([^/]+)')), '^www\.', '') host, count(*) journals
     from source where active and tier = 'FOLLOWED' and publication_status = 'ACTIVE' and homepage is not null
    group by 1 order by 2 desc limit 40;
   ```

8. **After a week with discovery on:** the Status page's "Feed lead" (first for n works in 28 days, the median hours ahead,
   works only in feeds), `layer_health` of FEED, the discovered routes that went BROKEN (`last_error`), and
   `select outcome, count(*) from source_feed_discovery where run_at > now() - interval '7 days' group by 1`.

zobodat.at stays excluded until agreed: two ZOBODAT journals of the research and PDFs hosted there are not touched.

## Phase 5: Zenodo, DataCite and J-STAGE layers, OAI `sourceFilter`

Built 2026-12-09 (no migration; ADR-0013, second amendment; ranks in `docs/merge-ranks.md`). The deploy changes nothing by
itself: with no route of the new layers nothing polls, and the seed rows only become routes when `SEED_ROUTES` runs. The
live APIs (zenodo.org, api.datacite.org, api.jstage.jst.go.jp) are never contacted by the local run: the WireMock tests
carry them.

### Local run (pending)

Same ports and rules as above (18080/18081, harvest switch off). Nothing here reaches a real service.

1. **Tests:** `mvn -B -pl indexer -am verify -Dit.test='ZenodoLayerIT,DataCiteLayerIT,JStageLayerIT,OaiLayerIT,VerifyRouteHandlerIT,SeedRoutesHandlerIT,LayerSchedulerTest'
   -Dtest='ZenodoRecordsTest,DataCiteRecordsTest,JStageRecordsTest,JStageClientTest,SeedRoutesFileTest,ArticlePagesTest,MergeRanksDocTest,WorkMergerTest,LayerTest,IdSchemeTest,LanguageDeciderTest,HarvestConfigTest,PoliteHttpTest'`,
   in `web` `RouteConfigCheckTest`, `AdminRouteControllerIT`; the frontend `npm test`. All green. They hold the review
   points: an unknown Zenodo community fails verification and never harvests all of Zenodo; J-STAGE's ERR_001 is no
   empty page; Plazi's citation line is no abstract; `urlHost` keeps one journal of a shared DataCite prefix; an OAI
   `sourceFilter` keeps only matching `dc:source`.
2. **The seed file and the script, offline:** `scripts/m6d-research-journals.sh --dry-run` (no URL, no token) prints about
   90 calls: a search per ISSN, a `POST /api/admin/sources` per journal, the five ISSN-less journals with their route,
   and `SEED_ROUTES`. Read the ISSN-less ones: titles, homepages (Geomare Zoologica and Zoolentia have a Zenodo search
   as homepage), configs. `SeedRoutesFileTest` is green: every row passes the indexer's own route rules.
3. **Routes through the admin page** (a local journal, no network needed to store them): add a ZENODO
   `{"community":"zoonova"}`, a DATACITE `{"prefix":"10.48716"}` and a JSTAGE `{"cdjournal":"venus"}` route on the
   journal's page; each is stored PENDING, a bad config (`{"community":"No Such!"}`, `{"cdjournal":""}`, an OAI
   `sourceFilter` of `([`) is refused with a 400, and the Routes tab lists the layers. `VERIFY_ROUTE` needs the live
   services: it is step 5 of the checklist.

### garrulus.app checklist (phase 5)

After the deploy of the indexer and `web` (no migration). **Each step needs Markus's go-ahead.** Nothing touches zobodat.at.

1. **The type limit.** The server sets `GARRULUS_INDEXER_TYPE_LIMITS` itself: add `HARVEST_JSTAGE=2` (the default line is now
   `RESOLVE_CONTENT=10,LINK_WORK=4,BACKFILL_FILE=4,HARVEST_FEED=3,HARVEST_JSTAGE=2,DISCOVER_FEEDS=2`, plus whatever else
   the server has) and restart the indexer. Without it J-STAGE jobs, each of which may wait minutes on the article
   pages' crawl delay, can hold every worker. Check: `GET /api/admin/status`, `taskFlow` shows `HARVEST_JSTAGE`, never
   more than 2 RUNNING.
2. **J-STAGE's WebAPI terms** (read 2026-12-10; the English terms page answers 404, the Japanese terms are at
   https://www.jstage.jst.go.jp/static/pages/WebAPI/-char/ja, revised 2024-06-11, the English summary at
   https://www.jstage.jst.go.jp/static/pages/JstageServices/TAB3/-char/en). Non-commercial use needs no application
   (Art. 2.1; Garrulus is non-commercial, Markus). Required: "Powered by J-STAGE" linked to J-STAGE where its information
   is shown (Art. 9), the rights holders' credits kept (Art. 3.4), users told the terms exist (Art. 3.1). No rate is
   given; excessive load and mass downloading are barred (Art. 4.9, 4.10). **Art. 3.5 bars storing information obtained
   through the API in machine-readable form on a server for 24 hours or more, and Art. 3.6 asks for the latest
   information always**: the layer stores works, so it conflicts. Until Markus decides how (ask JST, store only
   identifiers, or drop the layer), keep the layer off in the server env
   (`GARRULUS_LAYERS_JSTAGE_ENABLED=false`); with it on, a JSTAGE route that is ACTIVE is read. With the switch off `VERIFY_ROUTE` sends nothing either: the J-STAGE routes stay PENDING; after switching
   the layer on, press "Verify again" on the Routes tab.
3. **The script, dry first.** `GARRULUS_URL=https://garrulus.app scripts/m6d-research-journals.sh --dry-run`, read it; then
   for real with `ADMIN_TOKEN` in the environment (the token is never printed or kept). Each answer is printed; a 409 says
   the journal is known. It adds up to 34 journals with an ISSN (`ADD_SOURCE`, then identification) and the five without
   one with their route, and queues `SEED_ROUTES`. Wait until the Tasks page shows no queued `ADD_SOURCE` or
   `IDENTIFY_SOURCE`, then queue `SEED_ROUTES` once more (idempotent):
   `POST /api/admin/tasks {"type":"SEED_ROUTES","payload":{},"priority":"LIVE","dedupKey":"seed-routes:m6d-research:2"}`.
   Check `select count(*), layer from source_route where origin = 'SEED' group by 2`: OAI +8, ZENODO +11, DATACITE +4,
   JSTAGE +6, FEED +6 for the journals found.
4. **`VERIFY_ROUTE` outcomes** on the admin Routes tab (filter by layer): every new route is VERIFIED or ACTIVE, or BROKEN
   with a reason to read. Expected failures to judge by hand: a ZENODO title route whose journal has 25 newer records of
   other journals on the first page (set it ACTIVE if the journal is right), a community Zenodo does not know, a J-STAGE
   code that gives ERR_001, a DataCite prefix with no records. The OAI `sourceFilter` routes (Cainozoic Research,
   Gorteria) must verify (an `Identify` of natuurtijdschriften.nl; no set).
5. **The first ONBOARDING passes.** The nightly rollout takes 20 routes a night (`garrulus.layers.rollout-per-night`); watch
   the first of each layer: `select layer, status, count(*) from source_route where layer in ('ZENODO','DATACITE','JSTAGE') group by 1, 2`,
   the harvest runs on the Status page (records read, kept, works created), and the WARN lines (a DataCite cursor that
   does not move, a Zenodo window cut by day, a J-STAGE page that could not be read). Spot-check three works of each
   layer in the web UI: the abstract (Zenodo: not a Plazi citation line; J-STAGE: the abstract of the article page),
   the DOI, the id (`ZENODO` record, `JSTAGE` article code), the language of a Japanese article (title ORIGINAL `ja`
   only for articles the page declares Japanese).
6. **After a week:** `layer_health` and `source_layer_coverage` rows of ZENODO, DATACITE and JSTAGE on the Status page and
   in `GET /api/admin/layers`: yield, misses (works another layer saw first), whether FAILING anywhere. A Zenodo article
   a journal also publishes in BLR joins by DOI: `select count(*) from work_identifier where scheme = 'ZENODO'` against
   duplicates by title (new Zenodo versions of Zenodo-DOI-only records may create a second work; count them before deciding
   whether it matters).

zobodat.at stays excluded until agreed.

## Phase 6: publisher feeds

Built 2026-12-10 (V17; ADR-0013, third amendment). The deploy changes nothing by itself: no publisher feed exists until an
admin adds one, `garrulus.discovery.feed.enabled` is true but its monthly run needs the harvest switch and finds no rows
before a feed was read, and nothing contacts zobodat.at. **Deploy the indexer first (it migrates V17), then `web`.** V17 makes
`source_route.source_id` nullable, adds the CHECK and the unique index on a publisher feed's URL, `source.origin` `FEED` and the
table `layer_unmatched_title`. A `web` started first refuses to start against V16.

### Local run (pending)

Same ports and rules as above (18080/18081, harvest switch off). Nothing here reaches a real site unless step 5 is done
with Markus's go-ahead.

1. **Build and test:** `mvn -B verify -Dfailsafe.runOrder=alphabetical`, then `cd frontend && npm test && npm run build`, all
   green. The review points are tests: a known journal that is not followed is never stored and never a signal; a name in
   citation form ("Zootaxa 5612 (1): 1–20") places on its journal and two journals with one title key are ambiguous; the
   same unknown item on every poll counts once; a source-less route breaks no loop (rollout, backfill, coverage, folds, the
   admin list); a URL held as a journal's feed cannot be added as a publisher feed and the reverse (409).
2. **Migration:** `data/run/psql.sh -c "select version, success from flyway_schema_history order by installed_rank desc limit 2"`
   shows V17 `t`; `\d source_route` shows `source_id` without NOT NULL and the CHECK `source_route_publisher_feed`;
   `insert into source_route (layer, config) values ('OAI', '{}')` fails the CHECK (roll it back).
3. **Admin pages, offline (indexer stopped):** storing a publisher route queues `VERIFY_ROUTE` at once, behind no switch, and
   a running indexer would fetch the publisher's site. So stop the local indexer first (only `web` runs). On the Routes tab
   "Add a publisher feed" with a URL of a local page is refused (a public host is needed), with a public URL it is stored
   PENDING and listed as "publisher feed" with no journal link; the same URL again is refused naming route n; adding the
   URL of an existing journal feed route as a publisher feed is refused naming the journal, and the reverse from a
   journal's page too. Pause and Activate work on the publisher row (do not press "Verify again" here: it queues another
   `VERIFY_ROUTE`). Before the indexer is started again, delete what the page queued: on the admin Tasks page
   (type `VERIFY_ROUTE`, state QUEUED) or with `data/run/psql.sh -c "DELETE FROM task WHERE type='VERIFY_ROUTE' AND
   state='QUEUED'"`; then remove the test routes (Pause them, or delete the rows of `source_route` with `source_id IS NULL`).
4. **Harvest and placement:** no local site can serve a feed (the indexer refuses loopback hosts, as for lookups), so the
   WireMock tests carry it: `FeedLayerIT` (fixture `feed/publisher-rss2.xml`: two followed journals, one candidate, one
   unknown, one item naming no journal), `FeedPlacementIT`, `VerifyRouteHandlerIT`, `LayerSchedulerTest`, `RouteLifecycleIT`,
   `CoverageCheckHandlerIT`, `FeedDiscoveryIT`. Read `FeedLayerIT` for what is stored (the followed journals' items only) and
   what `layer_unmatched_title` holds (the unknown journal's items, once each after a second run).
5. **A live feed (Markus's go-ahead only):** a site lookup of a publisher's all-journals feed shows "publisher feed" and
   "Add as publisher feed"; adding it stores the route, `VERIFY_ROUTE` makes it ACTIVE when one of the first 20 items
   belongs to a followed journal (else BROKEN "no item belongs to a followed journal", read the reason). "Verify again"
   on the publisher row (needs the indexer running) is part of this step, not of step 3.
6. **Discovery:** `DISCOVER_SOURCES {"origin":"FEED"}` at `BACKFILL` (dedup key `discover:FEED:manual`) offers the unknown
   journals with at least two items; `select origin, count(*) from source_signal where origin = 'FEED' group by 1` and the
   Journals page (candidates, origin `FEED`) show them. A journal that is already a candidate or followed gets the signal
   only.

### garrulus.app checklist (phase 6)

After the deploy. **Each step needs Markus's go-ahead.** Nothing touches zobodat.at.

1. **Check the deploy:** V17 applied (step 2 above); `GET /api/admin/routes` still lists every route (a publisher feed would
   have null journal fields); the Routes tab loads.
2. **Add one publisher feed:** pick a publisher's all-journals feed (Pensoft or MDPI are CC BY), look it up on the Journals
   page ("Look up a website"), read the report (items, ISSN and DOI shares, "publisher feed"), then "Add as publisher feed".
   The route must reach ACTIVE through `VERIFY_ROUTE` (the Tasks page shows it; a BROKEN route says why). Note how many of
   its first 20 items are placed.
3. **Read the first harvest:** with the harvest switch on the scheduler polls the route within three hours, or queue
   `HARVEST_FEED {"scope":"r<routeId>","routeId":<id>,"sourceIds":[],"from":"yyyy-mm-dd","until":null,"mode":"LIVE"}` (`from` is required, a day or two back). The indexer log has one line "Publisher
   feed route n: x items placed, …" per run: placed, journals not followed, ambiguous, unknown, naming no journal. Open ten
   stored works under their journals. A publisher feed's items whose journal is not followed are not stored: that is
   intended, not a loss. Items of a journal promoted after the run only arrive with a later 200 answer of the feed.
4. **A week later:**

   ```
   select journal, issn, count(*) items, max(first_seen) last_seen from layer_unmatched_title where layer = 'FEED'
    group by 1, 2 order by 3 desc limit 40;
   select s.title, s.tier, g.detail from source s join source_signal g on g.source_id = s.id where g.origin = 'FEED' order by g.last_seen desc limit 30;
   ```

   Then `DISCOVER_SOURCES {"origin":"FEED"}` by hand (or wait for the monthly one on the 1st at 01:15 UTC, which needs the
   harvest switch): the `FEED` candidates appear on the Journals page with `origin` `FEED`, scored by their signal. Read them:
   journals that belong are promoted as any candidate; a wrong name group (an abbreviation, a book series) is excluded.
   Check `layer_health` of FEED and the coverage rows of the journals the feed fed.
5. **Name groups:** the name-only groups (no ISSN) are resolved through Crossref in a second phase; those Crossref cannot
   resolve to exactly one journal stay in `discovery_title` and are tried again after 180 days. Count them:
   `select count(*) from discovery_title where origin = 'FEED'`.

zobodat.at stays excluded until agreed; its feeds are not a publisher feed of this phase.

## Phase 3: the PDF content route

Built 2026-12-10 (V20, review fixes V21; ADR-0013, last amendment and its "Review fixes"; CLAUDE.md "PDF route"). The
deploy changes nothing visible by itself: the route is off without `GARRULUS_GROBID_URL`, and V20 only seeds candidates
from the old `best_oa_url` PDFs. **Deploy the indexer first (it migrates V20 and V21), then `web`.** A `web` started first
refuses to start against V19. Nothing contacts
zobodat.at (excluded host).

### Local run (pending)

Ports 18080/18081, harvest switch off, as above. Fetching a real PDF needs a public host, so steps 3 and 5 are done with
Markus's go-ahead; the WireMock tests carry the rest.

1. **Build and test:** `mvn -B clean verify` (the ITs share one Postgres and run in any order: every PDF IT deletes
   `work_pdf_link` and `work_pdf` before `work`, so no run order is needed), then `cd frontend && npm test && npm run
   build`, all green. The review points are tests: a TDM-reserved host and a redirect onto one are never asked, whatever
   the scheme or port, and a TDMRep file reserves its matching paths (the whole site for `/*`); a closed PDF removed by
   hand is never fetched again (and a merge does not carry its row over); a stored PDF and its TEI are used before any
   download or GROBID call; GROBID down downloads nothing; a dripping body is cut at `download-timeout` and a PDF GROBID
   does not finish is `UNREADABLE`; a spent cap is `CAPPED` (backfill works have their own cap); a new GROBID version
   re-runs nothing; one PDF shared by two works is one GROBID call; the open tree needs both licences open; the landing
   fallback only for a live work with no candidate.
2. **Migration:** `data/run/psql.sh -c "select version, success from flyway_schema_history order by installed_rank desc limit 2"`
   shows V20 and V21 `t`; `\d work_pdf_link`, `\d work_pdf` (with `final_url`), `\d crawl_host` (with `tdmrep_*`), and
   `select count(*), origin from work_pdf_link group by 2` shows the `OPENALEX` seed (works whose `best_oa_url` is a PDF).
3. **GROBID and one work:** `docker compose --profile grobid up -d grobid`, `GARRULUS_GROBID_URL=http://localhost:8070` in
   `.env` (the indexer logs one WARN at start without it). Pick a work with a candidate and no full text:
   `select w.id, l.url, l.origin from work w join work_pdf_link l on l.work_id = w.id where w.text_level <> 'FULLTEXT' limit 20`,
   then `RESOLVE_CONTENT {"workId":n,"reprocess":true}` at `REPROCESS` (key `resolve:pdf:manual`). Check
   `select url, outcome, last_try from work_pdf_link where work_id = n`, `select sha256, bytes, store from work_pdf where work_id = n`
   and the trees: `find $GARRULUS_BLOBS_DIR/pdf-open $GARRULUS_BLOBS_DIR/pdf-closed -type f` shows `<sha>.pdf` and
   `<sha>.<grobid version>.tei.xml.gz` in the tree the licences say (open only when the candidate's and the work's are both
   open). Run the task again: no download (WireMock or the log shows none), no second GROBID call. The PDF's host was asked
   for its TDMRep file once: `select host_key, tdmrep_status, tdmrep_fetched_at from crawl_host where tdmrep_fetched_at is not
   null`. Stop GROBID and resolve another such work: nothing is downloaded, the task waits 30 minutes.
4. **The sync:** change the work's licence (`update work set license = 'cc-by' where id = n` or back), then `PDF_STORE_SYNC {}` at
   `REPROCESS` (key `pdf-store-sync:manual`): the PDF and its TEI are in the other tree and `work_pdf.store` follows; one INFO
   line counts moved, copied, deleted, missing. Delete the `pdf-closed` folder by hand and run it again: no error, the rows stay.
5. **Zenodo (live, Markus's go-ahead):** harvest a Zenodo route (phase 5) and read `work_pdf_link` for origin `ZENODO`: the
   `?download=1` URLs and their licences. Then resolve one such work and check that the file downloads (the fixtures carry no
   `files` object; the live community search answer does, and the built URL answered 206 `application/octet-stream`).
6. **Landing fallback (live, Markus's go-ahead):** a LIVE work with a DOI and no candidate: `RESOLVE_CONTENT` for it reads the
   DOI's landing page once (`select * from text_lookup where service = 'PDF_LANDING'`), and a `citation_pdf_url` appears as origin
   `LANDING`. The same work again within 180 days asks nothing.
7. **Status:** the Status page shows "PDF store" (OPEN/CLOSED files and sizes), the downloads of the day and the hosts table;
   `curl -H "X-Admin-Token: $ADMIN_TOKEN" localhost:18080/api/admin/status | jq .pdf` the same.
8. **`PDF_REGROBID` and `PDF_PENDING`** only on a handful of works: `PDF_PENDING {"limit":5}` enqueues `RESOLVE_CONTENT
   {"workId","freeOnly":true}` for five works with untried candidates, `DOWN`/`CAPPED` ones a day old or stored PDFs never
   converted, live works first (`dedupKey` `pdf-pending:manual`; no continuation); `PDF_REGROBID {"afterId":0,"batch":5}`
   after a GROBID version change writes a TEI of the new version next to the old one and re-resolves the works.
9. **Candidates of the layers (M-6):** sample what the layers recorded, per origin, before trusting them:
   `select origin, url, licence, repository, outcome from work_pdf_link where origin in ('OAI','FEED','ZENODO') order by random()
   limit 30` (and per origin `select origin, outcome, count(*) from work_pdf_link group by 1, 2`). OAI should be PDFs or OJS
   galleys (never landing pages), FEED enclosures and links that end in a PDF, ZENODO `files/<key>?download=1`; a pattern of
   `NOT_PDF` for one origin is a parser to fix, not a host to blame.

### garrulus.app checklist (phase 3)

On the GBIF VM. **Each step needs Markus's go-ahead; nothing here has been done.**

1. **GROBID service:** the lightweight CRF image (about 4 GB of memory, `grobid/grobid:<version>-crf`), as a systemd unit or a
   docker service bound to **127.0.0.1:8070** (never a public interface; firewall the port as for gnfinder). `curl
   localhost:8070/api/version` answers.
2. **Indexer configuration:** `GARRULUS_GROBID_URL=http://127.0.0.1:8070`; `GARRULUS_BLOBS_DIR` on the NFS (up to about 5 TB
   fine, 2 TB confirmed); check the indexer's `-Xmx` against 100 MB downloads at `RESOLVE_CONTENT=10` (a PDF body is held in
   memory; a download is cut after `GARRULUS_CONTENT_PDF_DOWNLOAD_TIMEOUT`, 5m); recommended
   `GARRULUS_CRAWL_HOST_DELAYS=doi.org=1s` (the landing fallback resolves DOIs at doi.org and the default 5 s floor would make
   that 3 hours for the 2000 a day); the caps `GARRULUS_CONTENT_PDF_DAILY_CAP` (5000, live works),
   `GARRULUS_CONTENT_PDF_BACKFILL_DAILY_CAP` (5000, backfill works) and `GARRULUS_CONTENT_PDF_LANDING_DAILY_CAP` (2000) stay
   at their defaults for the first week; `max-store-bytes` stays blank. The daily `PDF_PENDING` (06:40 UTC, 2000 works) runs
   only with the harvest switch on: set `GARRULUS_CONTENT_PDF_PENDING_CRON=-` until step 5 if the switch is on.
3. **Check the deploy:** V20 and V21 applied; the indexer log has no GROBID WARN; the Status page has the empty "PDF store" section.
4. **First works:** the live works resolve through the route by themselves as their abstracts arrive. After a day the Status
   page's PDF section shows files, bytes and hosts; read the hosts table (tried, OK, refused, skipped): a host with many
   refusals is skipped for 30 days by the route itself, a host with `TDM_RESERVED` (its own reservation or its TDMRep file)
   is never asked again. `select host_key, tdmrep_status from crawl_host where tdmrep_body is not null` lists the hosts that
   publish a TDMRep file.
5. **The catch-up:** `PDF_PENDING {"limit":2000}` at `REPROCESS`, key `pdf-pending:manual`, enqueues up to 2000 works
   whose candidates were never tried (or are due again); no continuation, so repeat it, or remove the
   `GARRULUS_CONTENT_PDF_PENDING_CRON=-` of step 2 and let the daily run take over. Start it only when step 4 looks sane,
   and watch the Status page, GROBID's CPU and the NFS growth.
6. **A week:** watch the per-host outcomes, `select outcome, count(*) from work_pdf_link group by 1`, the share of OPEN versus
   CLOSED, the growth per 30 days against the 5 TB, and `select count(*) from work where text_level = 'FULLTEXT'` for the
   gain. Raise the daily caps only afterwards. Never delete from `work_pdf` by hand: to remove the closed PDFs delete the
   `pdf-closed` folder.
7. **A month later, the landing fallback:** `select found, count(*) from text_lookup where service = 'PDF_LANDING' group by 1` gives
   the share of landing pages that named a PDF, and per host of the found links
   `select substring(url from '://([^/]*)') host, count(*) links, count(*) filter (where outcome = 'OK') ok from work_pdf_link
   where origin = 'LANDING' group by 1 order by 2 desc limit 30` shows which hosts' PDFs then came through. A good rate
   decides that the fallback should also work through the backfill (today it is for live works only).

Open checks: a live Zenodo PDF download (step 5 above); the landing fallback's found rate per host after a month; whether
doi.org's own robots/crawl delay need a different `host-delays`.

## Open items

- **For Markus:** whether Magtech routes on robots-disallowing hosts stay BROKEN or get an exception. (A passing
  `VERIFY_ROUTE` now clears a route's `opt_out`.)
- **Deferred minors of the build** (for the final review): `JournalPage` maps `ROBOTS_UNAVAILABLE` to `PAGE_UNREACHABLE`
  (the registration is `NOT_IDENTIFIED`) instead of deferring; `HarvestOutage.API_HOSTS` is a second hard-coded host list
  beside `SERVICE_URLS`; the `crawl_host` slots are never evicted; a robots.txt `Content-Signal` group is not chosen
  RFC-exactly (a specific group should replace `*`); the admin source view has no "onboarded" field, so the page's warning
  ignores that condition; an indexer fold takes a second identity-lock round (its partners' keys) after a row lock, so a `PATCH` with ISSN edits
  that loses a deadlock (40P01) to it answers 500 and is sent again; a feed run writes a
  `harvest_run` row and two INFO lines per poll (8 per route a day, no purge); the page-read DOI check compares null
  title keys on the safe side (a short-titled same article stored by another layer no longer joins by page DOI); the
  legacy `WorkMapper.update`/`merge` SQL is unused and could recreate a FEED JATS beside plain text; http against https,
  `www.` and `%`-case are not unified in `URL`; the feed parser keeps an Atom xhtml title's `<div>` wrapper (cleaned by
  `TitleText.clean`), declares UTF-16 but reads UTF-8.
