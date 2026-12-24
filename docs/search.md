# Search (Elasticsearch)


The public work search runs on Elasticsearch only (2026-12-14, ADR-0016, spec
`docs/archive/specs/2026-12-14-search-elasticsearch-design.md`; Markus: nothing over 1 s, goal under 100 ms, no
Postgres fallback). The cluster is the CoL one (hosts in the private deploy repo, never in this one); Garrulus creates,
writes and deletes only indices named exactly `<prefix>-v<N>-<yyyyMMdd-HHmmss>` or `<prefix>-scale-<yyyyMMdd-HHmmss>` and the
alias `<prefix>-v<N>` (`SearchSchema.ours`, prefix `garrulus.search.index`), so another installation whose prefix starts with
ours plus `-` (`garrulus-works-dev`) is never touched. Postgres stays the source of truth: the index holds nothing that
cannot be rebuilt from it.

- **What is in ES:** one document per listed work (state `INDEXED` or `NOTIFIED`), `_id` the work id, `_source` off. Work
  fields (`source`, `year`, `listDate`, `feedDate`, `codes`, `taxgroups`, `hasActs`, `hasNames`, `language`, `identifiers`,
  `actTypes`, ...), `text` (title, English title, cleaned JATS abstract else the plain one: what `work.fts` indexed),
  `names` (nested, one per `work_name` row outside the references) and `refNames` (the name ids of reference-only rows).
  No journal fields: `web` resolves `level`, `subfield`, `oa`, `country` and `collection` (the journals that are members of the collection with that slug; an unknown or empty collection matches nothing) to journal ids at query time and filters on
  `source`. `JournalFacts` holds them for the followed journals, every journal with a listed work and every member of a collection (not
  the registry's candidates), read from Postgres by `web`'s `JournalFactsRefresh` every minute (on its scheduler, the first time at start; `web`'s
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
  cursor; a long writing transaction delays the sync by its length (so the nightly `REBUILD_STATS` computes outside of one,
  `docs/indexing.md`). `SearchSync` (indexer, `garrulus.search.sync-interval` 2s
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
  key `search-rebuild:v<VERSION>`, queued at start of the indexer when its schema version has no live index or no alias, or
  when the index's cursor is ahead of the database's transaction ids, that is after a dump was restored into a new cluster;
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
  and raises the new one to 1 replica once the new `web` has been seen and no old one for 10 minutes. A `web` whose version has no alias answers search with 503 (so `TARGET=all` on a bump costs search until the
  build is live, nothing worse). A deploy that leaves `VERSION` alone is `TARGET=all` as ever.
- **When ES fails:** the search endpoints answer 503 `{"status":503,"error":"search is unavailable"}` (`ApiErrors`; the feeds
  answer 503 with no body, `FeedController`), never a reason, and the SPA shows its error state; one WARN a minute from
  `WorkSearch`. A timeout is a 503 too (`garrulus.search.timeout` 2s socket, connect 1 s; the indexer's calls use
  `bulk-timeout`, 60s, property only). A partial answer (a failed shard) is never served. Both apps start without ES (the clients
  connect lazily). There is no SQL fallback.
- **Admin:** `GET /api/admin/search` and `POST /api/admin/search/rebuild` (see running.md, "Admin status endpoints"), the Status page's "Index"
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
- **The `work.fts` drop (a later migration, numbered when it is written; with Markus's go-ahead, after the new `web` is out and each shown to have no other reader):** drops `work.fts`
  with `work_fts_idx`, `work_list_date_idx`, `work_list_date_named_idx` and `work_language_idx`. V33 left them in place because the
  old `web` still reads them; `workMatches` still has a `q` clause on `fts`, which goes first.
