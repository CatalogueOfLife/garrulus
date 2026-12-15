# Work search in Elasticsearch (design)

Asked by Markus 2026-12-14: "loading a non cached homepage still takes 20s or more - that is way too much", then
"Nothing should ever be over 1s and the goal is <100ms". Approach chosen by Markus: Elasticsearch, as an index in the
CoL ES cluster, with a rebuild that builds a new index in parallel and swaps it live by moving an alias.

## Intent

Every public search request of garrulus.app answers in under 100 ms, and never over 1 s, at today's size (1,063,599
listed works, 603,856 named, 2026-12-14) and as the index grows. It will grow considerably (Markus): the snapshot
backfill so far covers 2010 to 2026, the years 2000 to 2009 have not run, and the live harvest and the PDF route add works
and names every day. The design is sized for **10M listed works and 60M names outside the references** (Markus: 8 to 10M works; about 9.5
and 13 times today, allowing for more names per work as full text grows), and its performance is checked at that size before the deploy. Search covers the work list with its count, facets and
full-text `q`, and everything built on the same search. Postgres cannot count and facet result sets of that size per
request; `design.md` already planned "Elasticsearch only if needed later". Now it is needed.

### What was measured (garrulus.app, 2026-12-14, `curl` time to first byte)

| Request | Time |
|---|---|
| `/api/works?hasNames=true&limit=20&facet=…` (the SPA's default list, cache cold, as after a restart) | 38.8 s |
| the same, Insects chip (`taxgroup=Insects`) / "New names only" chip (`hasActs=true`) | 18.0 s / 21.6 s |
| `…&facet=mentionedIn` alone, named works | 38.1 s (a `code` facet: about 0.5 s) |
| `/api/works?taxgroup=Plants&mentionedIn=TITLE&limit=20` | 9.5 s |
| `/api/taxa/V2/works?limit=20` | 2.8 s |
| `/api/sources/440` (journal page: year counts, recent works, languages) | 1.9 s |
| `/feeds/taxgroup/Insects.atom` | 1.4 s |
| `/api/works?source=440&limit=20&facet=year` | 1.3 s |
| `/api/names?q=Carabus` (name search, not work search) | 1.0 s |

`WorkController.page` runs the list, the count and every facet one after the other, each a scan of `work` (0.5–5 s), and
the `mentionedIn` facet aggregates `work_name` per work (10–38 s). `FrontPageCounts` hides this only for the unfiltered
and the named list, and only while its in-memory figures are warm.

## Goals

- `/api/works` (list, total, every facet in `SearchMapper.FACETS`, `q`), `/api/taxa/{colId}/works`, the journal page's
  year counts, recent works and languages (`/api/sources/{id}`), and the public Atom feeds (`/feeds/{taxon,source,name,
  taxgroup}/…`) read from Elasticsearch: p50 under 100 ms, never over 1 s.
- **The same answers as today.** Every filter, facet, sort and paging rule of `SearchMapper.xml` holds unchanged. The
  public API, the OpenAPI file and the SPA do not change.
- A work change shows in search within seconds of its commit in Postgres.
- A rebuild builds a fresh index alongside the live one, while the live one keeps serving and keeps being updated, and
  then moves the alias in one atomic call. It runs on demand (better processing) and on its own when the index schema
  changes.

## Non-goals

- Name search (`/api/names?q=`, 1.0 s today) stays in Postgres; a follow-up of its own.
- The taxon tree and the other precomputed statistics (`/api/stats/*`, `/api/taxa/{id}/stats`, already 80–130 ms) stay
  in Postgres.
- Follow matching (`EVALUATE_HITS`, `SubscriptionMatcher`), private feeds (`/feeds/s/…`, read from `hit`), the admin lists
  and the work detail stay as they are.
- No relevance ranking: a `q` search stays sorted by the list date, as now.

## Anti-goals

- ES answering differently from today's SQL: a work listed by one and not the other, a different total or facet count.
- Two search implementations side by side. Search runs on ES only (Markus); the SQL search is removed, not kept as a
  fallback.
- Touching any CLB index on the shared cluster. Garrulus creates, writes and deletes only indices under its own prefix.
- ES trouble holding up the indexer's other work.

## Constraints

- The CoL ES cluster: Elasticsearch 9.3, a master plus five data nodes on port 9200, plain HTTP, no login (host names
  in the private deploy repo, as CLB's `configs/prod/config.yml`); shared with CLB prod, dev and test (indices `clbprod`, `clbdev`,
  `clbtest`). The garrulus VM (`garrulus.checklistbank.org`) must be able to reach it.
- Two apps, one database (`CLAUDE.md` ground rules): `web` reads, `indexer` writes. Both may now also talk to ES: `web`
  only searches, the `indexer` only writes.
- Postgres stays the source of truth; ES holds nothing that cannot be rebuilt from it.
- Java client `co.elastic.clients:elasticsearch-java`, the 9.x line CLB uses (9.3.0); Testcontainers'
  `testcontainers-elasticsearch` for ITs, as in CLB.
- Locally ES runs in docker (`docker compose --profile es`, bound to 127.0.0.1), never the CoL cluster from a laptop.

## Approaches

1. **Elasticsearch (chosen by Markus).** A works index in the CoL ES cluster. Counts and facets over a million
   documents come from inverted indexes and doc values (tens of ms). The cost is a second store to keep in step, and a
   service to depend on.
2. **An in-memory index in `web`.** Column arrays and bitsets of every listed work, refreshed from Postgres. No new
   service, but the per-name filters (taxon, name, a part of the work) need `work_name`'s tens of millions of rows, which
   do not fit; big taxa would stay slow.
3. **Postgres, precomputed.** Part flags on `work`, a cached front page, facets in one pass. The home page gets fast,
   but any other filter stays at 0.5–2 s, because one scan of `work` costs that much. Misses the 100 ms goal.

## Decisions (Markus)

- Elasticsearch, as an index in the CoL ES cluster.
- A rebuild task (or script) that rebuilds the index whenever the schema changes or processing gets better. It creates
  a new index in parallel and swaps it live by changing its alias.
- **All search on ES, no Postgres fallback** (2026-12-14): the redundant SQL search goes. When ES is unavailable,
  search is unavailable.

## Design (my calls, unless marked)

### Index, alias and schema version

- Alias `garrulus-works-v<N>` per schema version N (prefix `garrulus.search.index`); physical indices
  `garrulus-works-v<N>-<yyyyMMdd-HHmmss>`. Searches go to the alias of the app's own version. A rebuild creates a new
  physical index and moves the alias with one `_aliases` call (remove old, add new). Garrulus touches only indices named
  exactly `<prefix>-v<N>-<stamp>` or `<prefix>-scale-<stamp>` and the alias `<prefix>-v<N>` (final review: a prefix plus
  `-` alone would match another installation's `garrulus-works-dev-…`).
- Five primary shards, one replica (`garrulus.search.shards`, read when an index is created, so a change takes a
  rebuild): two shard copies on each of the five data nodes, 6 to 12 GB a shard at the target size. One shard would run
  every facet on one thread; five run it in parallel. Facets stay exact: the small ones (code, group, level, language, year, the booleans) have fewer values than the
  default `shard_size`, and the `source` facet asks every shard for all its journals (`shard_size` at least the number
  of journals).
- `index.max_result_window` 10,100 (offset at most 10,000 plus limit at most 100, `WorkController.checkPaging`).
- `track_total_hits: true` on every search (totals are exact today).
- The mapping and settings live in one JSON resource. `SearchSchema.VERSION` (an int) is stored in the index's
  `_meta.schemaVersion` and bumped by hand whenever the mapping or the document builder changes. A test pins a hash of
  the mapping JSON and the document builder's version together, so a change of the mapping without a bump fails the
  build.

### Document (one per listed work, `_id` = work id)

Listed = `work.state IN ('INDEXED','NOTIFIED')`; no other work is in the index.

- Work: `source` (long), `year`, `listDate` (`work_list_date(publication_date, first_seen_at)`, the list's sort key),
  `feedDate` (`COALESCE(first_indexed_at, first_seen_at)`), `publicationDate`, `firstSeen` (for the feed window),
  `codes`, `taxgroups` (as `work.taxgroups`, ancestors included), `hasActs`, `hasNames`, `language` (absent when
  undecided), `identifiers` (`SCHEME:value`, from `work_identifier`), `actTypes` (distinct `mention.act_type` of the
  work, the `actType` filter without a target).
- No journal fields. The level, subfields, OA model and country of a journal are not copied into its works: the
  nightly level measurement and identification would otherwise re-send every work of every changed journal, millions
  of documents at the target size. `web` resolves them at query time instead (below).
- `text`: what `work.fts` indexes (title, `title_en`, the cleaned JATS abstract else the plain one), analysed to match
  Postgres's `simple` configuration (lower-cased words, no stemming).
- `names` (nested), one per `work_name` row outside the references: `name` (name_string id), `path` (`taxon_path`),
  `group` (`taxgroup`), `main` (`main_subject`), `title`, `abstract`, `body` (`body_count > 0 OR in_heading`), `acts`
  (`act_types`), `species` (`name_string.kind` is `BINOMIAL`, `TRINOMIAL` or `ABBREVIATED`).
- `refNames`: the name_string ids of the reference-only rows (a plain array). The `name` filter without `mentionedIn`
  also matches them today. Keeping them out of the nested docs keeps those small: a full-text work cites many names.
- Display fields are not stored. ES returns ids; `web` loads the 20 summaries by id from Postgres (`byIds` and
  `summarise`, already fast) and keeps ES's order.

### Queries

- `WorkSearch` (ES) replaces `SearchMapper`'s `search`, `count`, `facet`/`facetRows`/`mentionedInFacet`, `yearCounts`
  and `feed`, and `FrontPageCounts`. Those SQL statements and that class are deleted, along with their tests, whose
  expectations move to the ES ITs. `WorkController.page`, `TaxonController`, `SourceController` (also its per-journal
  languages, today a live count) and `FeedController` call it. One ES request per page: the query, the sort (`listDate`
  desc, missing last, then id desc; feeds by `feedDate`), and one aggregation per requested facet.
- **What stays in SQL, and why:**
  - `workMatches`, with the `where` fragment it includes. `HitMatcher` checks a follow's filters on the one work being
    indexed, inside `EVALUATE_HITS`, before ES has that work. It is a lookup by id, not a search.
  - The lookups by id: `isIndexed`, `byIds`, `feedByIds`, `mainNames`, `titleMentions`, `workNames`, `namesDocSha`.
- **Indexes only the SQL search used** go in V34 (after the new `web` is out, see Deploy), each after checking it has no
  other reader: `work_list_date_idx`,
  `work_list_date_named_idx`, the `fts` column with `work_fts_idx`, and `work_language_idx` (V21). That saves space and
  write cost on `work`.
- Every rule of `SearchMapper.xml`'s `where` maps to a query clause. The per-name rules become `nested` queries on
  `names`, with all conditions on the same name, as in the SQL `EXISTS`: the taxon or name with `mentionedIn` and
  `mainSubjectOnly`; a group with `mentionedIn` (main subjects of the group's members in that part); acts on a target
  (`actsOnNames`); `hasSpecies`.
- **Journal filters at query time.** `web` keeps a map of every journal's id, level, subfields, OA model and country
  (thousands of rows), loaded from Postgres and refreshed every minute (final review: only followed journals and those
  with a listed work, refreshed by a scheduled job, never by a request). A `level`, `subfield`, `oa` or `country` filter
  becomes a terms query on `source` with the ids that match. `level` with `none` also matches works without a journal,
  as the SQL's `LEFT JOIN` does today. The `level` facet is a terms aggregation on `source` over all journals, summed
  per level in `web`.
- Facets as today: count descending, then value, at most 100 values; `''` for no group, no level or an undecided
  language; `hasActs` and `hasNames` as `"true"`/`"false"`. The `mentionedIn` facet is a `filters` aggregation of three
  nested queries (one per part) run without the request's own `mentionedIn`, while every other facet and the total keep
  it.
- `q` keeps `websearch_to_tsquery` semantics: words AND-ed, `"a phrase"`, `or`, `-word`. It is translated into a bool
  query on `text`.

### Keeping the index in step (indexer)

- **Outbox (migration V33).** `search_outbox (seq bigserial PRIMARY KEY, work_id bigint NOT NULL)`, no foreign key, so
  deletions reach ES. Postgres triggers fill it, so every writer is covered (the indexer, `web`'s admin edits, migrations,
  merges):
  - `work`: on insert and delete, and on update when the work is listed before or after and a column the document reads
    changed (state, source, title, `title_en`, abstracts, dates, `first_indexed_at`, codes, taxgroups, `has_acts`,
    `has_names`, language).
  - `work_name`, `mention`, `work_identifier`: statement-level triggers with transition tables (one row per distinct
    work, not per name).
  - A journal merge moves works (`work.source_id` changes), which the `work` trigger catches; nothing on `source` needs
    a trigger.
- **Sync.** `SearchSync` in the indexer, on a scheduler thread of its own (as the dispatcher's poll), every
  `garrulus.search.sync-interval` (2 s): reads up to `garrulus.search.sync-batch` (1,000) outbox rows after the live
  index's cursor, builds the documents of their distinct works from Postgres (deletes those no longer listed), sends one
  bulk request, then stores the new cursor. While the outbox holds more than one batch it loops without waiting. ES
  refreshes every second, so a change shows in search within about 3 s. When ES is down it tries again on the next tick
  and the outbox waits (no task deferral, nothing else held up).
- **Throughput.** Bulk events touch most of the index at once: an XR switch re-places every listed work
  (`XR_REPLACE`), and so do `REPROCESS_NAMES {"all":true}` and `RESCORE_SALIENCE {"all":true}`. At the target size the
  sync must keep up with at least 3,000 works a second (10M works in under an hour). If one bulk request in turn does
  not reach that, the sync sends bulks in parallel. The admin page shows the lag; search stays fast meanwhile, only
  behind.
- **Bookkeeping.** `search_index (name PK, schema_version, state BUILDING|LIVE|RETIRED|FAILED, created, start_seq,
  cursor_seq, built_until_id, docs, swapped_at)`. Outbox rows below every index's cursor are purged by the sync.

### Rebuild (Markus: new index in parallel, alias swap)

- **Disk (Markus 2026-12-14: the cluster is shared and about 60% full, so a rebuild must not need room for a third
  copy).** Garrulus never holds more than two copies of its index, as CLB does when it rebuilds:
  1. drop the live index to 0 replicas;
  2. build the new index with 0 replicas;
  3. move the alias;
  4. delete the old index;
  5. raise the new index to 1 replica.

  While a build runs, search reads single copies: a node lost then takes part of the index away until the build is
  done. That is the same trade CLB makes.
- **Disk check before a build.** `SEARCH_REBUILD` first reads the cluster's disk allocation and its low watermark
  (85% by default). It refuses to start when the new copy, estimated as the live index's primary size plus 20% and
  spread evenly over the data nodes, would push a node past the watermark. The refusal is the task's error and an admin
  notice (`SEARCH_DISK_LOW`). The admin search page shows the Garrulus index size and every node's free disk.
- Task `SEARCH_REBUILD` (`{}`; admin, also queued by `POST /api/admin/search/rebuild`). It creates the next physical
  index from the current mapping (replicas 0, refresh off) and a BUILDING row, with `start_seq` = the outbox's current
  last seq. It then continues per batch (`{"index","afterId","batch":2000}`), writing every listed work in id order. The
  batches queue at LIVE priority, whatever priority the first task had: each is short, and while a schema change
  builds, the old index is frozen, so the build must not wait behind a REPROCESS or BACKFILL backlog.
- After the last batch: catch up from `start_seq` through the outbox until the lag is small (every work touched since
  the start is written again from its current state, so a batch that read a work before a change cannot leave it
  stale). Then refresh 1 s, wait for the index to be green (all primaries started), move the alias atomically, mark it
  LIVE, delete the old index of the same version, and raise the new one to 1 replica. An index of an older version
  waits for the new `web` (below) before it is deleted and the replica raised.
- The live index keeps serving (at 0 replicas) and keeps being synced while a build runs. Only one build at a time: a second
  `SEARCH_REBUILD` during a build is a no-op with an INFO. A build that dies is FAILED; the next rebuild deletes leftover
  indices under the prefix that are neither LIVE nor BUILDING. No rollback task: a bad index is fixed by rebuilding.
- **Bootstrap and schema changes (automatic).** At start, the indexer queues `SEARCH_REBUILD` (key
  `search-rebuild:v<VERSION>`) when there is no alias of its own version. It syncs only the index of its own version.
- **Deploys (Markus 2026-12-14).** A deploy that leaves `SearchSchema.VERSION` as it is (new API methods, UI, fixes)
  deploys as now with `TARGET=all`: `web` and the indexer keep using the live alias of that version, with no rebuild and
  no gap. A rebuild for better processing within one version is a `SEARCH_REBUILD` at any time, with no deploy.
- **Schema changes without a gap (Markus: two steps, for actual schema changes only).** With no fallback, `web` must
  always find an index of its own schema version. The alias carries the version, `garrulus-works-v<N>`, and points at a
  physical index `garrulus-works-v<N>-<yyyyMMdd-HHmmss>`. A rebuild within one version moves that alias (Markus's swap).
  A commit that bumps `VERSION` deploys in two steps:
  1. The indexer of version N+1 (Jenkins `TARGET=indexer`) builds `v<N+1>` in parallel. `web` of version N keeps
     searching `v<N>`, fast but frozen: the new indexer no longer syncs the old index. At the target size the build may
     take a few hours (the scale test measures it), and new works show only after step 2.
  2. Once `v<N+1>` is live, `web` is deployed (`TARGET=web`) and searches it. `web` records the schema version it
     reads every minute (`search_reader (version PK, seen_at)`). When the version N+1 `web` has been seen and no
     version N `web` for 10 minutes, the indexer deletes the `v<N>` index and raises `v<N+1>` to 1 replica. Until then
     `v<N+1>` stays at 0 replicas, so the cluster never holds more than two copies.

  The same two steps make the first deploy. A `web` that finds no alias of its version answers search with 503, so a
  `VERSION` bump deployed with `TARGET=all` by mistake costs search until the build is live, nothing worse. The commit
  that bumps `VERSION` says "search schema vN: deploy the indexer first" in its message, and `CLAUDE.md` states the
  rule.

### When ES fails (web)

- ES unreachable, answering 5xx, or no alias of `web`'s version: the search endpoints answer 503 `{"error":"search is
  unavailable"}`, and the SPA shows its error state. One WARN per minute; `ELASTICSEARCH` shows on the admin Services
  tab (indexer register).
- Client timeouts: connect 1 s, socket 2 s (`garrulus.search.timeout`); a timeout is a 503 too.

### Configuration

| Variable | Property | Default | Meaning |
|---|---|---|---|
| `GARRULUS_SEARCH_ES_URLS` | `garrulus.search.es-urls` | `http://localhost:9200` | ES hosts, comma-separated `http://host:port` |
| `GARRULUS_SEARCH_INDEX` | `garrulus.search.index` | `garrulus-works` | prefix of the aliases and indices |
| `GARRULUS_SEARCH_SYNC_INTERVAL` | `garrulus.search.sync-interval` | `2s` | indexer: outbox poll |
| `GARRULUS_SEARCH_SYNC_BATCH` | `garrulus.search.sync-batch` | `1000` | indexer: outbox rows per bulk |
| `GARRULUS_SEARCH_TIMEOUT` | `garrulus.search.timeout` | `2s` | web: socket timeout of a search |
| `GARRULUS_SEARCH_SHARDS` | `garrulus.search.shards` | `5` | indexer: primary shards of a new index (replicas: 1) |

Set the same URLs and prefix for both apps. garrulus.app: the six hosts CLB uses. Locally ES is a `docker-compose.yml`
service (`es`, 127.0.0.1:9200) started with the database: `docker compose up -d db es`. ITs that search start an ES
Testcontainer and index their fixtures directly (a test helper that writes the documents and refreshes); ITs that don't
search switch the sync off.

### Admin

- `GET /api/admin/search`: alias, live and building index (schema version, documents, created, cursor, build progress
  as `built_until_id` against the highest listed id), outbox lag (rows and seconds), last sync, last error.
- `POST /api/admin/search/rebuild` (202, the task id).
- The Status page's Index tab shows them, with a "Rebuild search index" button behind a confirmation.

### Tests

- **Agreement IT (the main guarantee).** Postgres and ES Testcontainers, a fixture set like `SearchMapperIT`'s and
  `MentionedInAgreementIT`'s (every part flag, main and minor names, reference-only names, groups with members, acts with
  and without targets, levels including unmeasured journals and works without a journal, languages, identifiers, `q`
  texts). The ES side runs with at least two shards, so the exactness of the facets across shards is tested too. For a matrix of filters, the oracle is the SQL
  `workMatches`, which stays: ES must list exactly the fixture works it accepts, in list-date order, with paging. The
  total and every facet must equal what the oracle's works give when counted in the test. `q` has no SQL oracle once
  `fts` is gone, so it gets fixed expectations of its own.
- The expectations of today's `SearchMapperIT` search and facet tests, moved to ES. `MentionedInAgreementIT` compares ES
  search with `SubscriptionMatcher`.
- Outbox: each trigger fires for its writer and not for unlisted works; the sync applies inserts, updates and deletes.
- Rebuild: a build while works change ends with an index equal to Postgres; the alias moves in one call; the old index
  is deleted; a second build is refused; a failed build's index is cleaned up; a new version builds beside the old
  version's alias without touching it.
- ES unavailable: the search endpoints answer 503.
- The schema-hash test.
- **Scale test (before the deploy, with Markus's go-ahead).** Build the index from garrulus.app's works, copied up to
  the target size (each work written several times under offset ids, its names alike), into a scratch index under the
  prefix on the CoL cluster, at 0 replicas and deleted afterwards (one copy, 20 to 40 GB, after the disk check). Run
  the latency script's queries against it with an ES-only harness: p50 under 100 ms,
  every query under 1 s. Measure the sync throughput and the build time, and record the results in the deploy README.
  If a query misses, the levers are in this order:
  - more shards;
  - for the aggregations, a second, `size: 0` request in the same `_msearch`, which ES's shard request cache can answer;
  - a longer refresh interval, so that cache lives longer.
- `scripts/search-latency.sh <base URL>`: times the requests of the table above (and the chips) for the check after the
  deploy.

### Documents to update with the code

`CLAUDE.md` (configuration and a search section), `README.md` Configuration (`ConfigurationDocTest`) and Protocols, the
`/protocols` page if it lists services, `docs/design.md` ("Search starts in Postgres" → ES), and a new
`docs/adr/0016-work-search-elasticsearch.md`. The deploy repo's `garrulus/README.md` gets the ES steps.

### Deploy (each step with Markus's go-ahead)

1. From the VM, check that the cluster's master (deploy repo) answers on port 9200; open the firewall if not.
2. Set `GARRULUS_SEARCH_ES_URLS` in `garrulus.env`. Deploy the indexer only (`TARGET=indexer`). It migrates V33 and
   queues the bootstrap `SEARCH_REBUILD`; the old `web` keeps searching Postgres meanwhile. V33 must therefore leave
   what the old `web` reads (the list indexes, `fts`) in place: their drop moves to a later migration (V34) that ships
   with or after the new `web`.
3. When `GET /api/admin/search` shows the index live, deploy `web` (`TARGET=web`).
4. Run `scripts/search-latency.sh https://garrulus.app` and compare with the table above.

### Measured (garrulus.app, 2026-12-14, Markus)

| | |
|---|---|
| `work_name` rows / outside the references | 5,808,337 / 4,612,268 |
| non-reference rows of one work: most / 99th percentile | 15,991 / 67 |
| `taxon_path` length: mean / most (1% sample) | 9.3 / 21 |
| `work_name` in Postgres | 3,083 MB |

So the names stay nested: about 4.6M nested name documents beside 1.06M work documents today, and about 60M beside 10M at
the target size. That is still moderate for ES, whose shard limit is 2 billion Lucene documents.

- **Names per work.** The mapping sets `index.mapping.nested_objects.limit` to 100,000: one work already has 15,991
  names outside the references (ES's default is 10,000), and full text will add more. A work over the limit fails its
  bulk item; it is logged as a WARN and listed on the admin search page.
- **Size.** The index stores only what search needs:
  - `_source` is off. Garrulus never reads it (ES returns ids, a rebuild reads Postgres) and never updates part of a
    document, so the stored abstracts and names would only take disk.
  - `index.codec: best_compression`.
  - No norms on `text`: results are sorted by date, never scored.
  - Doc values only on fields that are aggregated or sorted.

  My estimate at the target size is 20 to 40 GB per copy, 40 to 80 GB with the replica; today's 1M works take a tenth
  of that. The first build measures the real size, and the scale test checks the target size.
- **Free disk (Markus, `_cat/allocation` 2026-12-14).** The five data nodes have 124 to 144 GB free each (58–64% used, 350
  GB each). Up to the 85% low watermark that leaves about 70 to 95 GB a node, some 400 GB in all, which CLB's own
  rebuilds also need. With at most two copies, Garrulus takes 40 to 80 GB of it at the target size.

## Left to the builder

The query and aggregation code, the bulk sizes, how the build batches read Postgres (one query per batch for works,
names, identifiers and act types), how `q`'s syntax is translated, the analyser details (as long as the agreement IT
passes on the `q` fixtures), the module layout (a shared `search` module for the mapping, document and query code is
the natural fit), and the admin page layout.
