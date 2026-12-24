# ADR-0005: Index pipeline — spool, XR pin, placement, salience, categorisation, API

Date: 2026-11-15. Status: accepted.

## Context

M3 turns resolved works into an index: `FIND_NAMES` runs the finder and stores mentions, `MATCH_NAMES` matches every
name on the COL XR through the CLB API, places it, adds its code and `TaxGroup`, and writes one `work_name` row per name
with a salience score; the work ends `INDEXED`. A nightly `REBUILD_STATS` writes `name_ubiquity` and `taxon_stats`, and
`CATEGORISE_SOURCES` recomputes the journal categorisation. `web` serves the public API and the React pages. This ADR
records the calls made while building it (plan `docs/archive/plans/2026-11-15-m3-match-and-index.md`) and the facts
verified against the live CLB API on 2026-11-15.

## Decisions

### Closed full text waits in a transient spool, at most 14 days

- Full text that is not open-licensed is never written to the blob store (design: keep full text only for open-licensed
  works). The finder still has to read it once.
- `RESOLVE_CONTENT` writes the chosen document of a closed full text to the spool (`garrulus.content.spool-dir`,
  default `./data/spool`) as `<workId>-<docSha>.json.gz`, and only when it enqueues `FIND_NAMES`. `FIND_NAMES` reads it,
  commits the mentions, enqueues `MATCH_NAMES` and then deletes the file.
- Anything left behind (a task that never ran, a crash) is purged after 14 days (`garrulus.content.spool-max-age`),
  daily at 05:30 UTC (`Spool` itself; `REBUILD_STATS` no longer purges, so there is one purge with one configured age).
- If the spool file is gone, `FIND_NAMES` falls back to the rebuilt abstract and records `{"fallback":"abstract"}` in
  `work.finder_diagnostics`. A repeat `FIND_NAMES` for a document already named (same `names_doc_sha`) is a no-op, so a
  redelivery after the spool file was deleted never replaces full-text mentions with abstract ones. This holds even under
  a new finder version; M5's reprocessing adds a force flag.
- Snippets are cut 80 code points either side of the mention, at the block's edges and whole words, and capped at 200
  code points. A classification context's `verbatim` can be a whole heading block, so it is capped at 200 code points
  as well. Only snippets and derived data outlive the spool.
- The full text of a work is its newest non-`ABSTRACT` content row (by `fetched_at`, then id): content rows are kept
  per (work, route) and never removed, so a later, better route wins. `FIND_NAMES` and `/api/works/{id}` use the same
  rule (`Content.newestFullText`).

### `mention` is not partitioned yet

The design suggests partitioning `mention` by work year. M3 keeps one table with indexes on `work_id` and
`name_string_id`. The dev index has tens of thousands of works; partitioning pays off only at the backfill's 10^8 rows,
and the partition key (year) is not known for undated works. Revisit with M5's backfill. A later partitioning is a
migration of one table; nothing outside `IndexMapper` depends on its layout.

### The XR is pinned at the first key; switching is ADR-0007

- `XR_CHECK` (daily `0 0 6 * * *` UTC, ShedLock `xr-check`, dedup key `xr-check:<date>`, not behind the harvest switch)
  reads `GET /dataset/3LXR`. The first key it sees becomes the `current` row of `xr_release`. A later key is recorded and,
  since M5, starts an automatic switch (ADR-0007, "XR switch"); until then it was only recorded and logged. On 2026-11-15 that was 316691, "COL26.10 XR".
- Every match, cache entry and `taxon_path` refers to the current key. Moving to a new release (pre-match, gate, flip,
  re-placing every `work_name` without notifying anybody) is the XR switch of ADR-0007.
- Matching uses `GET /dataset/{key}/match/nameusage` with `mode=RELAXED`, `scientificName`, `rank`, `authorship` and the
  hints `kingdom`…`genus`, not throttled (M5, ADR-0007; retries and the User-Agent stay). The result is cached in `name_match` under
  (`name_string_id`, `hint_key`, `release_key`); `hint_key` is the sorted hints plus the authorship. The `code`
  parameter is not sent yet.
- `taxon_path` is the usage id, then the ids of the response's `classification[]`. For a synonym `classification[]` is
  the accepted lineage (verified 2026-11-15: *Felis leo* gives `CFSCR`, then accepted `4CGXP` *Panthera leo*, `6DBT`,
  …, Felidae `623RM`), so a work naming a synonym appears on the pages of the accepted taxon and its ancestors.
- CLB sends no `group` in today's match response; `ClbMatch` reads it when present, otherwise `TaxGroupAnalyzer`
  computes it.
- A CLB or gnfinder outage defers the task by 30 minutes without using an attempt (`ServiceOutageException`); nothing
  goes `DEAD` because of an outage. Only a real outage counts:
  - gnfinder: a failure to connect (refused, unknown host, connect timeout) or HTTP 502/503/504. Any other status, a
    read timeout or a connection that breaks after the request was sent fails the task like any error, so a document
    gnfinder always chokes on ends `DEAD` where it can be seen instead of being retried forever. A finder service
    (`RemoteNameFinder`) is unavailable on 502/503/504 and on connection failures only.
  - CLB: a match call that still fails after `PoliteHttp`'s retries, or that gets a 4xx, is followed by a probe of
    the **same endpoint and release**: `GET /dataset/{key}/match/nameusage?scientificName=Animalia&rank=kingdom&mode=RELAXED`
    (through `PoliteHttp`, never cached). Not `GET /dataset/3LXR`: Varnish sends that to CLB's read-only server (and
    may answer it from cache), while matching runs on the read-write server, so a 3LXR probe would call CLB "up" while
    every match fails, and every name of every work would end `NONE` for good.
    - Probe answers: the name is at fault. It is placed `NONE` (a context element counts as unmatched), logged as a
      WARN with the name and not cached, and the work goes on.
    - Probe fails retryably (5xx after the retries, connection): CLB is down, the task is deferred (outage).
    - Probe gets a 4xx (release removed or private, an API change): the release or the API is broken, not the name.
      The task fails as an ordinary error (attempts, then `DEAD`, visible); no name is placed `NONE`.
    - **Breaker:** more than 3 names at fault in one `MATCH_NAMES` task is systemic, not bad luck: the task is deferred
      as an outage and nothing of it is written (`work_name` untouched; matches already cached for other names stay).
  - Every outage deferral of a task first enqueued more than 24 hours ago is logged as a WARN (task id, type,
    service), so a task that waits for days is noticed.

### Local bundle matching

- `GARRULUS_CLB_MATCH_BASE_URL` (`garrulus.clb.match-base-url`, default empty = `garrulus.clb.base-url`)
  points all match calls and the N1 probe at a local CLB release bundle (backend `docs/BUNDLE.md`), which serves the
  same keyed API: `/dataset/{releaseKey}/match/nameusage`. Everything else stays on `base-url`. The bundle is not
  throttled (`localhost`, `127.0.0.1`, `::1` and the host of the match URL have no interval, unless configured under
  `garrulus.http.min-interval`); retries and the Garrulus User-Agent stay.
- The release key comes from the bundle: `GET {match-base-url}/dataset` is rewritten by the bundle to its one release
  (`key`, `alias`). With no release pinned yet, `XR_CHECK` (or the first `MATCH_NAMES`) pins that key. With a release
  pinned and a different bundle key, matching is refused: `MATCH_NAMES` is deferred 30 minutes without using an attempt
  (M5, ADR-0007; it used to fail DEAD at once), no NONE placements are written, and `XR_CHECK` logs it. Every `MATCH_NAMES` task asks the bundle for its release before its first match call (a bundle swapped under a
  running indexer must not write wrong-release matches into `name_match` under the pinned key; match responses carry
  no dataset key); inside a task the answer is reused for 30 seconds. A bundle is for development only; switching the
  release is by hand (`XR_SWITCH`).
- Mismatches before M5 ended `DEAD`. To rerun such tasks once the right bundle runs (`data/run/psql.sh`):
  `UPDATE task SET state='QUEUED', attempts=0, run_after=now(), finished=NULL, last_error=NULL, locked_by=NULL,
  locked_at=NULL WHERE type='MATCH_NAMES' AND state='DEAD' AND last_error LIKE '%XrMismatchException%';`
- A bundle that cannot be reached (refused, or its host does not resolve) is an outage, deferred like CLB.
- The `name_match` cache stays valid: ids and the release key are the same as on `api.checklistbank.org`.

### Placement rules

`Placer.place` decides one `placement_method` per name and work:

| CLB result for the name | Placement |
|---|---|
| `exact`, `variant` or `canonical` with a usage | `MATCH`: the usage and its path |
| `higherrank` to a **genus**, for a binomial, trinomial, infrageneric or abbreviated name (an expanded "U. microps") | `GENUS`: the genus and its path (an unknown or new species) |
| `higherrank` to a rank above genus, or to a species (a trinomial whose subspecies is missing) | the context fallback below |
| `none` or `ambiguous` | the context fallback below |
| an OTU (BOLD BIN, UNITE SH) | `NONE`, never sent to CLB |

- **Context fallback** (`VERBATIM_CONTEXT`): every element of every classification context of the work is matched on
  its own, without hints, as its own `name_string` (kind `UNINOMIAL`). The lowest-ranked element with an exact, variant
  or canonical match wins; unranked and "other" ranks never beat a ranked one, and of equal ranks the later one wins
  (a verbatim classification lists higher names first). The context is the one of the name's first mention that has
  one, else the work's document-scope context. Without a matched context the name is `NONE`.
  **Amended 2026-11-29 (issue #2):** a name whose parsed rank is known and not below the chosen context taxon's rank
  (a phylum under a family, a family under a family) stays `NONE`; unknown and unranked ranks still fall back.
- All contexts are matched even when every name matches directly, so the "how does the literature classify X" view has
  its data. A context element is asked with the rank stored on its `name_string` (the first rank it was seen with),
  not the rank of the context at hand: the cache key has no rank, so a cached match must always answer the same query.
- The name page (`/api/names/{id}`) shows, of the name's `name_match` rows on the current release (one per hint set),
  the one of the usage its `MATCH`/`GENUS` `work_name` rows point at most often, else the hintless row, else a row with
  a usage. Most names are matched with context hints or an authorship and have no hintless row.
- **Hints** for the name's own match come from the same context: only the ranks `kingdom`…`genus`.
- **Code and `TaxGroup`:** the match's code, else the group's single code; the group from the response, else
  `TaxGroupAnalyzer` on the usage and its classification. An unplaced name gets its group from the verbatim context's
  ranks when there is one.

`higherrank` above genus is deliberately not a placement: "Carabus xyzzyus" landing on genus *Carabus* is useful, but a
name landing on a family or order says only that CLB did not know the genus, and the article's own classification is
then the better evidence.

### Salience with untuned defaults

```
s = title*inTitle + abstract*inAbstract + act*hasAct + heading*inHeading
    + share*(bodyCount / maxBodyCountInWork) + repeat*min(1, (bodyCount-1)/4)
    - ubiquity*min(1, ubiquityShare / ubiquityFullShare)
salience = clamp(s, 0, 1); main_subject = salience >= threshold
```

- Defaults in `garrulus.salience.*`: `title=0.40`, `abstract=0.20`, `act=0.35`, `heading=0.15`, `share=0.25`,
  `repeat=0.15`, `ubiquity=0.50`, `ubiquity-full-share=0.02`, `threshold=0.35`. They are **not tuned**. The design wanted
  the threshold tuned on curated main-subject labels in M3; Markus moved all tuning (finder, salience) to a final
  finder-tuning stage after M3, once the curated set is annotated.
- Counts exclude `REFERENCE` blocks. `inAbstract` is an `ABSTRACT` block, or the whole document for an abstract-only
  work. A name only in references scores 0 and is never a main subject; an act on a reference mention gives no act
  weight and does not set `work.has_acts` (it still shows in the name's `act_types`).
- `ubiquityShare` is the name's share of indexed works of the last 5 calendar years (`name_ubiquity`, nightly), 0 for a
  name without a row. A lab organism mentioned in 2% or more of all works loses the full 0.50.
- **Cold start:** salience is computed when the work is indexed, so works indexed before `name_ubiquity` is meaningful
  (the first nights of the dev run, any fresh install) carry no ubiquity penalty. `RESCORE_SALIENCE`
  (`{"afterId":n,"batch":500}`) handles it: it recomputes salience, `main_subject` and the work's `codes`, `taxgroups`
  and `has_acts` of INDEXED and NOTIFIED works from the stored mentions and the current ubiquity, reusing
  `WorkIndexer.aggregate`. Placements (method, usage, path, code, taxgroup), work state and `indexed_at` are never
  touched, and there is no CLB call. One transaction per work (work row locked first), one batch per task; a full batch
  enqueues `rescore:all:<lastId>` or `rescore:changed:<lastId>` (the mode is in the key, so chains never merge) at REPROCESS with the parent's `run_after`. It is **targeted**: only works with a
  `work_name` of a name whose ubiquity penalty factor `min(1, share / ubiquity-full-share)` differs by more than 0.05
  from the one of `name_ubiquity.scored_share` (the share last scored with, null as 0; migration V6). A name that left
  the ubiquity stays as a row with share 0 until scored, so it counts as changed too. The last batch (fewer works than
  the batch size) sets `scored_share = share` for those names and deletes scored rows with share 0; marking at the end
  means a dead run is simply picked up again by the next night. When `name_ubiquity` was rebuilt during the run, nothing is
  marked (2026-12-24: the time of the rebuild the run began with travels in the payload, `ubiquityOf`): its first works were
  not scored with the new shares, and the run of the next night takes the names again. `REBUILD_STATS` starts no run while
  one is queued or running. It enqueues it (`{"afterId":0}`, dedup
  `rescore:changed:<date>`, REPROCESS) only when at least one name changed, so the nightly drift of shares does not rescore
  everything. An admin task with `{"all":true}` rescores every work (after changing the salience properties, tuning).
- Lag and drift: in `REBUILD_STATS`, `taxon_stats` and `CATEGORISE_SOURCES` run before the rescore it enqueues, so they
  lag a rescore by one night. Works indexed between rescores use the current share, while `scored_share` is per name,
  so a name's works can be scored with slightly different shares until the next rescore (bounded drift: a name is
  rescored once its penalty factor moves by more than 0.05).
- `work.codes` and `work.taxgroups` aggregate the main-subject names only, `taxgroups` with every ancestor group, so a
  filter on Insects is an array contains.

### Journal categorisation only after 20 indexed works

- `CATEGORISE_SOURCES` runs after the nightly `REBUILD_STATS` (dedup key `categorise:<date>`). It recomputes a source
  only when it has at least 20 `INDEXED` works published in the current year or the two before.
- Groups and codes with a share of at least 20% of the main-subject, non-reference `work_name` rows are kept, groups as
  `{"Coleoptera":0.62,…}` (2 decimals). `act_rate` is the share of works with acts; a source is `TAXONOMIC` with
  `act_rate >= 0.10` or tier `CORE`, else `GENERAL`. `name_density` is the mean number of distinct non-reference names
  per work.
- There is no topic-based group seeding: until a source has 20 indexed works its taxonomic groups are empty and the
  other fields stay as seeded. A recomputed source with no named groups gets empty `taxgroups`.

### A hand-written OpenAPI file

`web/src/main/resources/static/api/openapi.yaml` (OpenAPI 3.1) is written by hand and served at `/api/openapi.yaml`.
No springdoc: it would add a dependency and runtime reflection for a dozen GET endpoints, and its generated schemas are
not what we want to promise to portal and third-party callers. `OpenApiCoverageTest` keeps the file honest in both
directions: every public GET mapping under `/api` (outside `/api/admin`) must be a path in the file, and every path in
the file must be a mapped GET. Parameters and schemas are not checked.

### The browser calls CLB directly for the taxon picker and the taxon header

`web` never calls external services (it only reads the index, the blob store and `taxon_stats`). The taxon picker uses
`GET https://api.checklistbank.org/dataset/{xrKey}/nameusage/suggest`, and the taxon page header (name, rank,
classification) uses `/dataset/{xrKey}/taxon/{id}` and its classification, with the pinned key from `GET /api/xr`. CLB
already serves these with CORS, and doing them server-side would add a CLB dependency and a cache to the always-on
`web`. `/api/taxa/**` itself sends CORS headers for the portal origins only (`garrulus.web.cors-origins`), GET only,
for the planned portal literature widget.

### Smaller calls

- `FIND_PENDING` (`{"limit":n}`) is an admin task that enqueues `FIND_NAMES` for up to n `CONTENT_RESOLVED` works the
  finder never saw, highest work id first.
- **V5** adds the index `name_match (release_key, usage_id)` for lookups of the match rows of a usage within a release
  (the M5 XR switch and usage-based queries). The comment in `V5__name_match_usage_idx.sql` says the name page uses it;
  that is wrong (the name page reads `name_match` by its primary key, the name string), but the file is an applied
  migration and a changed comment would change its Flyway checksum, so it stays as is.
- **Depth-first queue order.** The queue claims by priority, then `run_after`, then id. A follow-up
  (`RESOLVE_CONTENT` → `FIND_NAMES` → `MATCH_NAMES`, `REBUILD_STATS` → `CATEGORISE_SOURCES`) inherits both the priority
  and the `run_after` of the task that enqueues it, so it takes its parent's place in the queue and runs before the
  peers queued after the parent. A work therefore goes all the way to `INDEXED` before the next one starts, instead of
  every queued `FIND_NAMES` of a large backlog running before the first `MATCH_NAMES` (which made the index look empty
  for days in the M3 dev run). Peers enqueued in one transaction share a `run_after`; among them the id decides, so a
  follow-up still waits behind those few.
- `REBUILD_STATS` runs at `LIVE` priority (`0 30 4 * * *` UTC, `garrulus.stats.cron`, ShedLock `stats`),
  regardless of the harvest switch, so a `REPROCESS` backlog cannot hold up the nightly stats.
- The taxon filter and taxon pages ignore reference-only names; the name filter keeps them, because the name–literature
  index should list every place a name appears. `WorkSummary.mainNames` lists main-subject names only.
- `GET /api/taxa/{id}/works` defaults to `mainSubjectOnly=true`.

## Consequences

- A work whose closed full text was resolved before M3 (no spool yet) is named from its abstract, with
  `fallback=abstract` in its diagnostics. Content re-checks are scheduled only for `ABSTRACT_ONLY` and `TITLE_ONLY` works, so such a
  `FULLTEXT` work stays named from its abstract; nothing recovers it automatically. A one-off re-resolve fixes it:
  enqueue `RESOLVE_CONTENT` for every work whose `finder_diagnostics` has `fallback=abstract`; the closed full text is
  fetched again, goes to the spool and is named.
- Main-subject flags, taxon pages, facets and the categorisation all depend on the untuned salience defaults. Expect
  false main subjects (common names repeated in the body) and misses (a taxon named once in the title of a long paper)
  until the tuning stage.
- The XR no longer goes stale: M5 switches to each new monthly release (ADR-0007).
- The categorisation stays at its seed values for small or newly onboarded journals for some weeks.
