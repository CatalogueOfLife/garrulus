# M6d dev check (crawling policy, URL identifier, journals without ISSN, feeds)

The dev check of M6d phases 1 and 2 (ADR-0013). Two parts: a local run on the dev-run database of `docs/m2-dev-run.md`
(pending), and the checklist for garrulus.app, where everything that needs real nights, real sites or a week of logs runs.
**Every production step below needs Markus's go-ahead before it is done.** Phases 3 to 6 of the spec (PDF route, feed
discovery, Zenodo, DataCite and J-STAGE layers, publisher-wide feeds) are not built and not checked here. Paths are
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
   adm -X POST localhost:18080/api/admin/sources -d '{"title":"Giornale italiano di entomologia (feed check)","homepage":"https://giornaleitalianodientomologia.blogspot.com/","tier":"CORE","route":{"layer":"FEED","config":{"url":"https://giornaleitalianodientomologia.blogspot.com/feeds/posts/default"}}}'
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
