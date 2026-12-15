# Work search on Elasticsearch Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `/api/works` (list, total, every facet, `q`), `/api/taxa/{colId}/works`, the journal page's counts and the
public Atom feeds answer from Elasticsearch in under 100 ms (p50) and never over 1 s, with the same answers as today's
SQL, and the SQL search is removed.

**Architecture:** A new Maven module `search` holds the ES client, the mapping, the document builder, the index
administration and the query builder; `web` and `indexer` depend on it. Postgres triggers write changed work ids into
`search_outbox`; the indexer's `SearchSync` writes their documents to the live alias every 2 s. `SEARCH_REBUILD` builds
a new physical index at 0 replicas beside the live one and moves the alias. `web` asks ES for ids, totals and facets and
reads the rows to show from Postgres by id, as today.

**Tech Stack:** Spring Boot 4.1, JDK 25, MyBatis, Flyway (Postgres 19), `co.elastic.clients:elasticsearch-java` 9.3.0
(rest5 client, `Jackson3JsonpMapper`), Testcontainers (`testcontainers-elasticsearch`), React/Mantine for the admin tab.

**Spec:** `docs/superpowers/specs/2026-12-14-search-elasticsearch-design.md`

## Global Constraints

- ES server 9.3 (CoL cluster). Root `pom.xml` property `<elasticsearch-client.version>9.3.0</elasticsearch-client.version>`
  (Boot 4.1.0 manages 9.4.5; a client must not be newer than the server's minor). Test image
  `docker.elastic.co/elasticsearch/elasticsearch:9.3.0` with `xpack.security.enabled=false`, `discovery.type=single-node`.
- Garrulus touches only indices and aliases whose name starts with `<garrulus.search.index>-` (default `garrulus-works-`).
  Never CLB's (`clbprod`, `clbdev`, `clbtest`), never `_all` or a bare `*`.
- Alias `garrulus-works-v<SearchSchema.VERSION>`; physical index `garrulus-works-v<N>-<yyyyMMdd-HHmmss>` (UTC). VERSION starts at 1.
- Never more than two copies of Garrulus index data: a build runs at 0 replicas and sets every LIVE index under the
  prefix to 0 replicas first; the replica goes back to 1 only after the old index is deleted.
- Same answers as the SQL of `SearchMapper.xml` at commit `01c6fbeb`: list order `listDate desc, missing last, then id
  desc`; total exact (`track_total_hits: true`); facets: zero counts dropped, order count desc then value ascending as
  text, at most 100, `''` for none; `hasActs`/`hasNames` facet values `"true"`/`"false"`.
- No public API, OpenAPI or SPA change. Admin only: `GET /api/admin/search`, `POST /api/admin/search/rebuild`, the Index tab.
- No SQL fallback. ES unreachable, 5xx, a timeout, a missing alias of web's version or any shard failure: 503
  `{"status":503,"error":"search is unavailable"}`; one WARN per minute at most.
- `web` client: connect 1 s, socket `garrulus.search.timeout` (2 s). Indexer client: connect 1 s, socket
  `garrulus.search.bulk-timeout` (property only, 60 s).
- Index settings: `number_of_shards` = `garrulus.search.shards` (5), replicas 0 at creation, `refresh_interval` -1 while
  building and 1s when live, `index.codec: best_compression`, `index.max_result_window: 10100`,
  `index.mapping.nested_objects.limit: 100000`, `index.max_terms_count: 100000`; `_source` disabled; no norms on `text`.
- Migrations: `V33__search_outbox.sql` ships with the first indexer deploy and must leave everything the old `web` reads
  (`fts`, `work_list_date_idx`, `work_list_date_named_idx`, `work_fts_idx`, `work_language_idx`). `V34` (Task 13) is
  committed only after deploy step 3, with Markus's go-ahead.
- Every `application.yml` variable added or removed changes `README.md` "Configuration" in the same commit
  (`ConfigurationDocTest`).
- Commit on main, stage only the task's files; no Claude mention in commits. No ES hostnames or secrets in this repo
  (they go in the private deploy repo only).
- Anything on garrulus.app or the CoL cluster (deploys, the scale test, `SEARCH_REBUILD` there) only with Markus's go-ahead.

## Review Focus

1. ES answers 200 with `_shards.failed > 0` (a red index at 0 replicas after a node loss): partial totals and facets
   must become a 503, never a short count. Test: Task 7, `responseWithShardFailuresIsUnavailable`.
2. ES returns an id that Postgres no longer lists (sync lag of up to ~3 s after an unlisting or delete): the page shows
   the remaining works in ES order, no 500, no null row. Test: Task 8, `pageSkipsAnIdPostgresNoLongerLists`.
3. A work ES rejects (more nested names than the limit): the sync must not stall on it; the cursor moves on, the work is
   recorded in `search_failure` and shown on the admin page. Test: Task 5, `rejectedDocumentDoesNotStallTheSync`.
4. The last page the API allows (`offset=10000&limit=100`, from + size = 10,100): answered, not an ES error. Test:
   Task 7, `lastAllowedPageIsAnswered`.
5. A `q` that yields no token (`q=-`, `q="`, `q=***`) or has an unbalanced quote: no results or the lenient reading
   `websearch_to_tsquery` gives, never a 500. Test: Task 7, `qWithoutTokensMatchesNothing` and `unbalancedQuoteIsAPhraseToTheEnd`.

---

## File structure

```
search/                                   new module garrulus-search (depends on garrulus-store, elasticsearch-java)
  pom.xml                                 also builds a test-jar (EsTestContainer, SearchFixtures)
  src/main/java/org/catalogueoflife/garrulus/search/
    SearchProperties.java                 @ConfigurationProperties("garrulus.search")
    SearchConfig.java                     client beans; imported by WebApplication and IndexerApplication
    SearchSchema.java                     VERSION, alias and index names, mapping resource
    SearchUnavailableException.java       ResponseStatusException 503 "search is unavailable"
    doc/WorkDoc.java, WorkDocNames.java   the document (records)
    doc/WorkDocLoader.java                Postgres rows -> WorkDoc (batch)
    doc/WorkDocWriter.java                bulk index/delete, per-item failures
    admin/SearchIndices.java              create, delete, list, alias, replicas, refresh, green, stats, disk
    admin/DiskCheck.java                  the watermark rule
    query/WorkSearch.java                 page, yearCounts, feed, sourceLanguages
    query/FilterQueries.java              WorkFilter -> ES Query (one method per rule)
    query/QueryText.java                  websearch_to_tsquery syntax -> Query
    query/Facets.java                     aggregations and their reading
    query/JournalFacts.java               source id -> level, subfields, oa, country (60 s cache)
  src/main/resources/org/catalogueoflife/garrulus/search/works-index.json   settings + mappings
store/src/main/resources/db/migration/V33__search_outbox.sql
store/src/main/java/.../store/search/SearchDocMapper.java (+ .xml)        doc rows, listed ids, journal facts
store/src/main/java/.../store/search/SearchStateMapper.java (+ .xml)      search_index, outbox, reader, failure
indexer/src/main/java/.../indexer/search/SearchSync.java, SearchWriteLock.java, SearchBootstrap.java,
  SearchRebuildHandler.java, SearchRetirement.java, SearchScaleTestHandler.java
web/src/main/java/.../web/search/SearchReaderHeartbeat.java
web/src/main/java/.../web/api/AdminSearchController.java
frontend/src/pages/admin/SearchIndexSection.tsx (+ test)
scripts/search-latency.sh
docs/adr/0016-work-search-elasticsearch.md
```

---

### Task 1: `search` module, client, mapping and schema version

**Files:**
- Modify: `pom.xml` (module `search` after `store`; property `elasticsearch-client.version` 9.3.0), `docker-compose.yml`
  (service `es`), `web/pom.xml`, `indexer/pom.xml` (depend on `garrulus-search`, test-jar in test scope),
  `web/.../WebApplication.java`, `indexer/.../IndexerApplication.java` (`@Import(SearchConfig.class)`),
  `web/src/main/resources/application.yml`, `indexer/src/main/resources/application.yml`, `README.md` (Configuration).
- Create: `search/pom.xml`, `SearchProperties.java`, `SearchConfig.java`, `SearchSchema.java`,
  `SearchUnavailableException.java`, `works-index.json`, test-jar `search/src/test/java/.../search/test/EsTestContainer.java`.
- Test: `search/src/test/java/.../search/SearchSchemaTest.java`, `search/src/test/java/.../search/SearchConfigIT.java`

**Interfaces:**
- Produces: `record SearchProperties(List<String> esUrls, String index, Duration timeout, Duration bulkTimeout, int shards,
  Duration syncInterval, int syncBatch, boolean syncEnabled)` (defaults `http://localhost:9200`, `garrulus-works`, 2s,
  60s, 5, 2s, 1000, true).
- Produces: `SearchSchema.VERSION` (int, 1); `String alias(String prefix)`; `String newIndexName(String prefix, Instant now)`;
  `boolean ours(String prefix, String indexName)` (starts with `prefix + "-"`); `int versionOf(String prefix, String name)`
  (-1 when not of the `-v<N>` form); `InputStream indexDefinition()`.
- Produces: beans `ElasticsearchClient searchClient` (socket timeout `timeout`) and `ElasticsearchClient bulkClient`
  (socket timeout `bulkTimeout`), both connect timeout 1 s, `Jackson3JsonpMapper`.
- Produces: `EsTestContainer.url()` (singleton container, started once per JVM).

- [ ] **Step 1: Write the failing tests.** `SearchSchemaTest.definitionIsPinned`: SHA-256 of `works-index.json` equals a
  pinned hex constant, `SearchSchema.VERSION == 1`, and the file's `mappings._meta.schemaVersion` equals
  `SearchSchema.VERSION`; the failure message reads "the index definition changed: bump
  SearchSchema.VERSION if web's queries depend on the change (two-step deploy: indexer first), else update the hash and
  queue SEARCH_REBUILD after the deploy". `SearchSchemaTest.names`: `alias("garrulus-works")` is `garrulus-works-v1`,
  `newIndexName("garrulus-works", 2026-12-14T15:30:00Z)` is `garrulus-works-v1-20261214-153000`, `ours` refuses
  `garrulus-worksx-1` and `clbprod`, `versionOf` of `garrulus-works-v12-20261214-153000` is 12 and of
  `garrulus-works-scale-1` is -1. `SearchConfigIT.clientReachesTheContainer`: a `SearchConfig` context with
  `garrulus.search.es-urls=EsTestContainer.url()` answers `info()` with version `9.3.0`, and creating an index from
  `indexDefinition()` succeeds.
- [ ] **Step 2: Run** `mvn -B -pl search -am verify -Dit.test=SearchConfigIT -Dtest=SearchSchemaTest` and see them fail
  (no module).
- [ ] **Step 3: Implement.** `works-index.json` holds the settings of Global Constraints and this mapping (`dynamic:
  strict`, `_source.enabled: false`):
  `id` long; `source` keyword (string ids: tie order as text); `year` integer; `listDate`, `feedDate`,
  `publicationDate`, `firstSeen` date; `codes`, `taxgroups`, `language`, `identifiers`, `actTypes`, `refNames` keyword;
  `hasActs`, `hasNames` boolean; `text` text with analyzer `garrulus_text` (tokenizer `standard`, filter `lowercase`),
  `norms: false`; `names` nested: `name` keyword, `path` keyword, `group` keyword, `main`, `title`, `abstract`, `body`,
  `species` boolean, `acts` keyword. Fields that are neither sorted nor aggregated get `doc_values: false` (`text`,
  `identifiers`, `refNames`, `publicationDate`, `firstSeen`, every `names.*`). yml in both apps:
  `garrulus.search.es-urls: ${GARRULUS_SEARCH_ES_URLS:http://localhost:9200}`, `index: ${GARRULUS_SEARCH_INDEX:garrulus-works}`;
  web: `timeout: ${GARRULUS_SEARCH_TIMEOUT:2s}`. README "Shared" gets the URL and index rows, "web" the timeout row,
  worded as the spec's configuration table. Compose service `es`: the 9.3.0 image, `127.0.0.1:9200:9200`, single node,
  security off, `ES_JAVA_OPTS=-Xms1g -Xmx1g`, a named volume; the header comment says `docker compose up -d db es`.
  The mapping carries `_meta: {"schemaVersion": 1}`.
- [ ] **Step 4: Run** the tests of step 2 and `mvn -B -pl store test -Dtest=ConfigurationDocTest`: PASS.
- [ ] **Step 5: Commit** `feat: search module with the ES client and the works index definition`.

### Task 2: Outbox, bookkeeping and triggers (V33)

**Files:**
- Create: `store/src/main/resources/db/migration/V33__search_outbox.sql`,
  `store/src/main/java/.../store/search/SearchStateMapper.java` + `SearchStateMapper.xml`, records `SearchIndexRow`,
  `OutboxRow`, `SearchReaderRow`, `SearchFailureRow`.
- Test: `store/src/test/java/.../store/search/SearchOutboxIT.java`, `SearchStateMapperIT.java`

**Interfaces:**
- Produces tables: `search_outbox (seq bigserial PK, work_id bigint NOT NULL)`; `search_index (name text PK,
  schema_version int NOT NULL, state text NOT NULL CHECK (state IN ('BUILDING','LIVE','RETIRED','FAILED')), created
  timestamptz NOT NULL DEFAULT now(), start_seq bigint NOT NULL, cursor_seq bigint NOT NULL, built_until_id bigint NOT
  NULL DEFAULT 0, docs bigint NOT NULL DEFAULT 0, swapped_at timestamptz, synced_at timestamptz, last_error text,
  task_key text)`; `search_reader (version int PK, seen_at timestamptz NOT NULL)`; `search_failure (work_id bigint PK,
  index_name text NOT NULL, error text NOT NULL, at timestamptz NOT NULL DEFAULT now())`.
- Produces `SearchStateMapper`: `long lastSeq()`; `List<OutboxRow> outboxAfter(long seq, int limit)` (`record
  OutboxRow(long seq, long workId)`); `long outboxCountAfter(long seq)`; `@Nullable Instant oldestAfter(long seq)`;
  `int purgeOutbox(long belowOrEqual)`; `void insertIndex(String name, int version, long startSeq, String taskKey)`;
  `@Nullable SearchIndexRow live(int version)`; `@Nullable SearchIndexRow building()`; `List<SearchIndexRow> byState(String
  state)`; `@Nullable SearchIndexRow byName(String name)`; `void setCursor(String name, long seq)`; `void
  setProgress(String name, long builtUntilId, long docs, String taskKey)`; `void setState(String name, String state,
  @Nullable String error)`; `void markSwapped(String name)`; `void setSyncError(String name, @Nullable String error)`;
  `void seen(int version)`; `List<SearchReaderRow> readers()`; `void recordFailure(long workId, String index, String
  error)`; `void clearFailures(Collection<Long> workIds)`; `List<SearchFailureRow> failures(int limit)`.

- [ ] **Step 1: Write the failing tests** (`SearchOutboxIT`, against `store`'s `AbstractPostgresIT`; each test reads
  `lastSeq()` first and looks only at rows after it):
  - `insertingAListedWorkQueuesIt`, `insertingAnUnlistedWorkQueuesNothing`;
  - `listingAWorkQueuesIt` (state `MATCHED` → `INDEXED`), `unlistingAWorkQueuesIt` (`INDEXED` → `MATCHED`);
  - `docColumnChangeQueuesIt`, one row per column of state, source_id, title, title_en, abstract, abstract_jats,
    publication_date, year, first_seen_at, first_indexed_at, codes, taxgroups, has_acts, has_names, language;
  - `otherColumnChangeQueuesNothing` (`modified`, `text_level`, `volume`);
  - `deletingAListedWorkQueuesIt`;
  - `workNameStatementQueuesEachListedWorkOnce` (one INSERT of 50 rows over 2 listed works and 1 unlisted gives exactly
    2 rows), the same for UPDATE and DELETE, for `mention` and for `work_identifier`.
  - `SearchStateMapperIT`: each mapper method once, incl. `purgeOutbox`.
- [ ] **Step 2: Run** `mvn -B -pl store verify -Dit.test='SearchOutboxIT,SearchStateMapperIT'`: FAIL.
- [ ] **Step 3: Write V33.** Listed means `state IN ('INDEXED','NOTIFIED')`. `work`: three row triggers calling one
  function that inserts `NEW.id`/`OLD.id`: AFTER INSERT WHEN listed(NEW); AFTER DELETE WHEN listed(OLD); AFTER UPDATE
  WHEN (listed(OLD) OR listed(NEW)) AND the row of the 15 columns above IS DISTINCT FROM in OLD and NEW. `work_name`,
  `mention`, `work_identifier`: statement triggers, one each for INSERT (NEW TABLE), UPDATE (OLD and NEW TABLE) and
  DELETE (OLD TABLE), inserting `SELECT DISTINCT t.work_id FROM <transition> t JOIN work w ON w.id = t.work_id AND
  w.state IN ('INDEXED','NOTIFIED')` (UPDATE: the union of both tables). Nothing on `source`. A comment in V33 says
  that V34 drops the old search indexes after the web deploy.
- [ ] **Step 4: Run** the tests of step 2 and `mvn -B -pl store verify -Dit.test=SchemaIT`: PASS.
- [ ] **Step 5: Commit** `feat: search outbox filled by triggers, index bookkeeping (V33)`.

### Task 3: Documents from Postgres and the bulk writer

**Files:**
- Create: `store/.../store/search/SearchDocMapper.java` + `.xml`, row records `DocWorkRow`, `DocNameRow`, `DocIdRow`,
  `JournalFactRow`;
  `search/.../doc/WorkDoc.java`, `WorkDocNames.java`, `WorkDocLoader.java`, `WorkDocWriter.java`;
  test-jar `search/src/test/java/.../search/test/SearchFixtures.java`, `AbstractSearchIT.java`, `SearchTestApplication.java`.
- Test: `search/src/test/java/.../search/doc/WorkDocLoaderIT.java`, `WorkDocWriterIT.java`

**Interfaces:**
- Consumes: Task 1 `SearchSchema`, beans; Task 2 tables.
- Produces `SearchDocMapper`: `List<DocWorkRow> works(Collection<Long> ids)` (listed works only); `List<DocNameRow>
  names(Collection<Long> ids)`; `List<DocIdRow> identifiers(Collection<Long> ids)` (value `scheme || ':' || value`);
  `List<DocIdRow> actTypes(Collection<Long> ids)` (distinct non-null `mention.act_type`); `List<Long> listedIdsAfter(long
  afterId, int limit)` (id order); `long maxListedId()`; `List<JournalFactRow> journalFacts()` (`id, level, subfields,
  oa_model, country` of every source).
- Produces `record WorkDoc(long id, @Nullable Long source, @Nullable Integer year, @Nullable LocalDate listDate, Instant
  feedDate, @Nullable LocalDate publicationDate, Instant firstSeen, List<String> codes, List<String> taxgroups, boolean
  hasActs, boolean hasNames, @Nullable String language, List<String> identifiers, List<String> actTypes, String text,
  List<WorkDocNames> names, List<String> refNames)` and `record WorkDocNames(String name, List<String> path, @Nullable
  String group, boolean main, boolean title, boolean abstract_, boolean body, boolean species, List<String> acts)` (JSON
  key `abstract`).
- Produces `WorkDocLoader.load(Collection<Long> ids) -> Map<Long, WorkDoc>` (ids absent from the map are not listed).
- Produces `WorkDocWriter.write(ElasticsearchClient client, String target, Collection<Long> ids, Map<Long, WorkDoc> docs,
  boolean requireAlias) -> WriteResult` with `record WriteResult(int indexed, int deleted, Map<Long, String> rejected)`:
  one bulk request; an id without a doc becomes a delete (a 404 item is no failure); a rejected item lands in
  `rejected`; a failure of the whole request (IO, 429, 5xx) throws `SearchUnavailableException`.
- Produces test-jar `SearchFixtures.indexAll(ApplicationContext ctx)`: creates the alias's index when missing (refresh 1s),
  writes every listed work, refreshes; `SearchFixtures.reset(ApplicationContext ctx)` deletes every index under the
  test prefix. `AbstractSearchIT`: Postgres 19 + `EsTestContainer`, Flyway migrate, `garrulus.search.index` =
  `garrulus-test-<random>` per JVM, `garrulus.search.sync-enabled=false`.

- [ ] **Step 1: Write the failing tests.** `WorkDocLoaderIT`: fixtures of one listed work with a JATS abstract, a title_en,
  two non-reference names (one main subject in the title with a `sp. nov.` act, one BINOMIAL in the abstract only, one
  with `body_count` 0 and `in_heading` true), one reference-only name, two identifiers, a mention act type, no language;
  plus one unlisted work. Assertions: the unlisted id is absent; `listDate` equals `work_list_date(...)` read from SQL;
  `feedDate` is `first_indexed_at`, else `first_seen_at`; `text` equals the V1 `fts` source text (title, title_en,
  cleaned JATS abstract; compare with `SELECT to_tsvector('simple', <loader text>) = fts`); the reference-only name is in
  `refNames` and not in `names`; flags `title`, `abstract`, `body`, `main`, `species`, `acts` as built; `identifiers`
  are `SCHEME:value`. `WorkDocWriterIT`: index two docs, delete one by passing its id without a doc, `count` is 1;
  a doc over a test index with `nested_objects.limit` 1 lands in `rejected` while the other doc is indexed.
- [ ] **Step 2: Run** `mvn -B -pl search -am verify -Dit.test='WorkDocLoaderIT,WorkDocWriterIT'`: FAIL.
- [ ] **Step 3: Implement.** The `text` SQL copies the expression of the `fts` column in V1 (lines 258-264) without
  `to_tsvector`. Names: `species` is `name_string.kind IN ('BINOMIAL','TRINOMIAL','ABBREVIATED')`, `body` is
  `body_count > 0 OR in_heading`, name ids as strings. A null `has_acts` is false. Four queries per batch, joined in Java.
- [ ] **Step 4: Run** the tests of step 2: PASS.
- [ ] **Step 5: Commit** `feat: search documents built from Postgres and written in bulk`.

### Task 4: Index administration and the disk check

**Files:**
- Create: `search/.../admin/SearchIndices.java`, `search/.../admin/DiskCheck.java`
- Test: `search/src/test/java/.../search/admin/SearchIndicesIT.java`, `DiskCheckTest.java`

**Interfaces:**
- Consumes: Task 1.
- Produces `SearchIndices` (every method refuses a name `SearchSchema.ours` rejects with `IllegalArgumentException`):
  `void create(String name, int shards, Map<String,Object> settingsOverride)` (replicas 0, refresh -1); `void
  delete(String name)`; `List<String> list()` (indices under the prefix); `@Nullable String aliasTarget(String alias)`;
  `void moveAlias(String alias, @Nullable String from, String to)` (one `_aliases` call: remove + add); `void
  setReplicas(String name, int n)`; `void setRefresh(String name, String interval)`; `void refresh(String name)`; `void
  waitGreen(String name, Duration timeout)`; `IndexStats stats(String name)` (`docs`, `primaryBytes`, `totalBytes`);
  `List<NodeDisk> nodeDisks()` (`node`, `totalBytes`, `usedBytes`, `availBytes`, `shards`; nodes with shards only);
  `String lowWatermark()` (from `_cluster/settings?include_defaults=true`, default `85%`).
- Produces `DiskCheck.problem(long neededPrimaryBytes, List<NodeDisk> nodes, String lowWatermark) -> @Nullable String`:
  each node gets `neededPrimaryBytes * 1.2 / nodes.size()`; a problem names the first node whose used bytes plus that
  share pass the watermark (a `%` value or a ratio of the total; an absolute value such as `50gb` as free space left).

- [ ] **Step 1: Write the failing tests.** `DiskCheckTest`: five nodes of 349.8 GB at 60% used and a 40 GB index pass at
  85%; the same nodes at 83% used fail and name a node; `0.85`, `85%` and `30gb` watermarks all parse; no nodes is a
  problem ("no data nodes"). `SearchIndicesIT`: create, list, alias moved from a to b in one call (the alias never points
  at both and never at none: read it after the call), replicas set, refresh set, stats read, `delete("clbprod")` throws
  without a request, `nodeDisks()` returns the container's node.
- [ ] **Step 2: Run** `mvn -B -pl search -am verify -Dit.test=SearchIndicesIT -Dtest=DiskCheckTest`: FAIL.
- [ ] **Step 3: Implement** with the typed client where it covers the call, `_cat` APIs with `format=json&bytes=b`.
- [ ] **Step 4: Run** the tests of step 2: PASS.
- [ ] **Step 5: Commit** `feat: search index administration and disk check`.

### Task 5: The sync

**Files:**
- Create: `indexer/.../indexer/search/SearchSync.java`, `SearchWriteLock.java`
- Modify: `indexer/.../task/SchedulerConfig.java` (scheduler `SEARCH`, one thread `search-sync-`),
  `indexer/.../service/ServiceCatalog.java` (`ELASTICSEARCH`), `indexer/src/main/resources/application.yml`,
  `indexer/src/test/java/.../indexer/AbstractPostgresIT.java` (`garrulus.search.sync-enabled=false`), `README.md`
- Test: `indexer/src/test/java/.../indexer/search/SearchSyncIT.java`, `ServiceCatalogTest` (existing, one case)

**Interfaces:**
- Consumes: Tasks 2, 3, 4.
- Produces `SearchWriteLock` (a `ReentrantLock` bean: the sync holds it per tick, the rebuild's swap holds it).
- Produces `SearchSync.tick() -> int` (works written; `@Scheduled(fixedDelayString = "${garrulus.search.sync-interval}",
  scheduler = SchedulerConfig.SEARCH)`, does nothing when `sync-enabled` is false or this version has no LIVE row).

- [ ] **Step 1: Write the failing tests** (`SearchSyncIT` extends the indexer's `AbstractPostgresIT` with the ES container
  and its own index; calls `tick()` directly):
  - `insertUpdateDeleteReachTheIndex`: list a work, tick, found by id; change its title, tick, found by the new word;
    unlist it, tick, gone; cursor equals `lastSeq()`; outbox rows below the cursor are purged.
  - `loopsWhileTheOutboxHoldsMoreThanOneBatch` (`sync-batch` 10, 25 works, one `tick()` writes all 25).
  - `esDownLeavesTheCursor`: point the client at the discard port, tick, cursor unchanged, `last_error` set, no exception
    out of `tick()`.
  - `rejectedDocumentDoesNotStallTheSync` (Review Focus 3): live index created with `nested_objects.limit` 1, a work with
    two names and one with one name; after a tick the cursor passed both, the second is indexed, the first is in
    `search_failure` with the ES reason; a later successful write of it clears the row.
  - `ServiceCatalogTest`: with `garrulus.search.es-urls=http://a:9200,http://b:9200` the catalog has `ELASTICSEARCH` at
    `http://a:9200`, test path `/_cluster/health`.
- [ ] **Step 2: Run** `mvn -B -pl indexer -am verify -Dit.test=SearchSyncIT -Dtest=ServiceCatalogTest`: FAIL.
- [ ] **Step 3: Implement.** Per batch: `outboxAfter(cursor, syncBatch)`, distinct work ids, `WorkDocLoader.load`,
  `WorkDocWriter.write(bulkClient, alias, …, requireAlias=true)` (never auto-creates an index), record/clear failures,
  `setCursor`, `synced_at`; repeat while a full batch came back. Purge: `purgeOutbox(min cursor_seq of this version's
  LIVE and BUILDING rows)`. ES errors: `setSyncError`, WARN at most once a minute, report through the register's
  `Permit` for `ELASTICSEARCH`. The catalog entry uses the first URL of the comma-separated list. yml:
  `sync-interval: ${GARRULUS_SEARCH_SYNC_INTERVAL:2s}`, `sync-batch: ${GARRULUS_SEARCH_SYNC_BATCH:1000}`,
  `bulk-timeout: 60s`, `sync-enabled: true`; README "indexer: tasks" gets the two variable rows.
- [ ] **Step 4: Run** the tests of step 2, then `mvn -B -pl indexer -am verify` (no other IT may change): PASS.
- [ ] **Step 5: Commit** `feat: SearchSync writes outbox changes to the live search index`.

### Task 6: Rebuild, bootstrap and retirement

**Files:**
- Create: `indexer/.../indexer/search/SearchRebuildHandler.java`, `SearchBootstrap.java`, `SearchRetirement.java`
- Modify: `indexer/src/main/resources/application.yml` (`shards: ${GARRULUS_SEARCH_SHARDS:5}`), `README.md`
- Test: `indexer/src/test/java/.../indexer/search/SearchRebuildIT.java`, `SearchRetirementIT.java`

**Interfaces:**
- Consumes: Tasks 2–5; `TaskQueue.enqueue(type, payloadJson, priority, dedupKey)`, `TaskQueue.live(dedupKey)`,
  `AdminNoticeMapper.insert(kind, dedupKey, subject, body)`, `NonRetryableTaskException(String)`.
- Produces task `SEARCH_REBUILD`, payloads `{}`, `{"index","afterId","batch":2000}`, `{"index","finish":true}`; keys
  `search-rebuild:v<VERSION>` (bootstrap), `search-build:<index>:<afterId>`, `search-build:<index>:finish`; all
  continuations at `TaskPriority.LIVE`.
- Produces `SearchRetirement.check()` (`@Scheduled` every minute on the default scheduler).

- [ ] **Step 1: Write the failing tests** (`SearchRebuildIT`, workers on, `garrulus.search.shards=2`):
  - `bootstrapBuildsAndSwaps`: no alias; `SearchBootstrap.onReady()` queues `search-rebuild:v1`; when the tasks are done
    the alias points at the new index, its row is LIVE with `cursor_seq` ≥ its `start_seq`, the index holds every listed
    work, replicas 1, refresh 1s.
  - `worksChangedDuringTheBuildEndUpCurrent`: between the first and second batch (batch 2) change one built work's title,
    unlist another, list a new one; after the swap the index equals what `WorkDocLoader` reads (ids and the title word).
  - `rebuildWithinAVersionReplacesTheLiveIndex`: a second `{}` builds a new index, sets the old LIVE to 0 replicas at
    start, moves the alias, deletes the old index, marks it RETIRED, raises the new one to 1 replica.
  - `secondRebuildDuringABuildIsANoOp`: a `{}` while a BUILDING row's `task_key` is live changes nothing (INFO).
  - `deadBuildIsFailedAndCleanedUp`: a BUILDING row whose `task_key` is not live is set FAILED and its index deleted by
    the next `{}`; indices under the prefix that are neither LIVE nor BUILDING are deleted too.
  - `diskLowRefusesTheBuild`: `DiskCheck` stubbed to a problem; the task fails non-retryably, admin notice
    `SEARCH_DISK_LOW` (key `search-disk-low:<UTC date>`), no index created.
  - `newVersionBuildsBesideTheOldAlias`: a LIVE row and alias of version 0 exist; a build of version 1 leaves the v0 alias
    and index in place (v0 at 0 replicas).
  - `SearchRetirementIT`: with v0 and v1 LIVE, `search_reader` v1 seen now and v0 seen 11 minutes ago, `check()` deletes
    the v0 index, marks it RETIRED and sets v1 to 1 replica; with v0 seen 5 minutes ago it does nothing; with no v1
    reader it does nothing.
- [ ] **Step 2: Run** `mvn -B -pl indexer -am verify -Dit.test='SearchRebuildIT,SearchRetirementIT'`: FAIL.
- [ ] **Step 3: Implement.**
  - `{}`: the no-op and FAILED rules above; disk check with the largest LIVE index's primary bytes under the prefix (none:
    skip); every LIVE index under the prefix to 0 replicas; `create(newIndexName, shards, Map.of())`; `insertIndex(name, VERSION,
    lastSeq(), key)`; enqueue the first batch.
  - Batch: `listedIdsAfter(afterId, batch)`, load, write with `requireAlias=false` to the physical name; `setProgress`;
    enqueue the next batch, or `finish` when fewer than `batch` ids came back.
  - Finish: catch up from `cursor_seq` through the outbox until fewer than `sync-batch` rows remain; then, holding
    `SearchWriteLock`, apply the rest, `setRefresh(1s)`, `waitGreen(5m)`, `moveAlias(alias, oldTarget, new)`,
    `markSwapped` + LIVE with the cursor, the old same-version row RETIRED and its index deleted; replicas 1 unless a
    LIVE index of another version remains (then `SearchRetirement` raises it).
  - `SearchBootstrap` (`@EventListener(ApplicationReadyEvent.class)`, only with `sync-enabled`): no alias of this version
    → enqueue `{}` at LIVE with `search-rebuild:v<VERSION>`.
  - `SearchRetirement.check()`: the rule of `SearchRetirementIT`.
  - README "indexer: tasks" gets the `GARRULUS_SEARCH_SHARDS` row.
- [ ] **Step 4: Run** the tests of step 2: PASS.
- [ ] **Step 5: Commit** `feat: SEARCH_REBUILD builds a new index beside the live one and moves the alias`.

### Task 7: Queries (`WorkSearch`) and the agreement IT

**Files:**
- Create: `search/.../query/WorkSearch.java`, `FilterQueries.java`, `QueryText.java`, `Facets.java`, `JournalFacts.java`
- Test: `search/src/test/java/.../search/query/WorkSearchAgreementIT.java`, `WorkSearchIT.java`, `QueryTextTest.java`

**Interfaces:**
- Consumes: Task 3 (`SearchDocMapper.journalFacts`, `SearchFixtures`), `WorkFilter` and `MentionedIn.groupMembers`
  (store), `SearchMapper.workMatches` (the oracle, stays).
- Produces `JournalFacts.ids(Predicate<JournalFactRow>) -> List<String>` and `levelIds(String level)` (reloaded on use
  when older than 60 s, one reload at a time, stale data served meanwhile).
- Produces `WorkSearch(ElasticsearchClient client, JournalFacts facts, String target)` with
  `SearchResult page(WorkFilter f, int limit, int offset, List<String> facets)` (`record SearchResult(long total, List<Long>
  ids, Map<String, List<FacetCount>> facets)`), `List<YearCount> yearCounts(WorkFilter f)`, `List<Long> feed(WorkFilter f,
  int windowDays, int limit)`, `List<LanguageYear> sourceLanguages(long sourceId)`, and `static final List<String>
  FACETS` (moved from `SearchMapper.FACETS`, same order). Every ES failure, and any response with `_shards.failed > 0`,
  throws `SearchUnavailableException`.

The rules, each a clause of the `where` fragment of `SearchMapper.xml` (keep its structure: one `FilterQueries` method
per `<if>`). "Nested" means one `nested` query on `names` whose conditions all hold for the same name; "parts" is the
request's `mentionedIn` OR-ed over `names.title`, `names.abstract`, `names.body`; "members" is `f.taxgroupMembers()`.

| Filter | Clause |
|---|---|
| always | listed works only exist in the index |
| `code` | term `codes` |
| `taxgroup` (mentionedIn empty, or taxon or name set) | term `taxgroups` |
| `taxgroupNone` | must_not exists `taxgroups` |
| `subfield`, `oa`, `country` | terms `source` ∈ `JournalFacts` ids |
| `level` | should: terms `source` ∈ ids of the named levels; if `levelNone()`: must_not terms `source` ∈ ids of TAXONOMIC, SPECIES, BROAD (includes works without a journal) |
| `source` | term `source` |
| `yearFrom`, `yearTo` | range `year` |
| `hasActs`, no act target | term `hasActs` |
| `hasActs` with act target, `actType` with act target | `hasActs` true AND nested(acts exists [acts = actType] [path = taxon] [name = name] [no taxon and no name: main AND group ∈ members] [main if mainSubjectOnly] [parts]); `hasActs=false` negates it |
| `hasNames` | term `hasNames` |
| `hasSpecies` | nested((title OR abstract) AND species); false negates it |
| `actType`, no act target | term `actTypes` |
| `identifier` | term `identifiers` = `SCHEME:value` |
| `languages` | terms `language` ∈ codes; OR must_not exists `language` for `none` |
| `q` | `QueryText.parse(q)` on `text` |
| `taxon` | nested(path = taxon [main if mainSubjectOnly] [parts]) |
| `name`, mentionedIn empty | nested(name [main if mainSubjectOnly]) OR (not mainSubjectOnly AND term `refNames`) |
| `name`, mentionedIn set | nested(name [main if mainSubjectOnly] parts) |
| (mainSubjectOnly or mentionedIn) and no taxon and no name | nested([main if mainSubjectOnly or (parts and taxgroup)] [group ∈ members if parts and taxgroup] [parts]) |

Facets (all aggregations of one request; Java drops zero counts, sorts count desc then value as text, keeps 100):
`code` terms `codes`; `taxgroup` terms `taxgroups` with `missing: ""`; `language` terms with `missing: ""`; `year`
terms; `source` terms `size: 100, shard_size: 65536, order: [_count desc, _key asc]`; `hasNames` terms; `hasActs` terms,
or with an act target a `filters` agg of the act clause and its negation; `level` a `filters` agg of TAXONOMIC, SPECIES,
BROAD (terms on their ids) and `""` (must_not all three); `mentionedIn` a `filters` agg TITLE, ABSTRACT, BODY, bucket P =
the query of `f.withMentionedIn(List.of(P))`. When `mentionedIn` is requested and `f.mentionedIn` is set, the main query
is `f.withMentionedIn(List.of())`, the mentionedIn clause goes to `post_filter`, and every other aggregation sits in a
`filter` agg of that clause, so total and other facets keep it. Sort: `listDate` desc `missing: _last`, `id` desc;
`track_total_hits: true`. `feed`: the query of `f` AND (name set: nested name), the window of `SearchMapper.feed` as
ranges on `publicationDate`, else `firstSeen` (as a UTC date), and the year rule; sort `feedDate` desc, `id` desc.
`yearCounts`: terms `year` size 1000 sorted by key. `sourceLanguages`: filter `source`, terms `year` with sub-terms
`language` (`missing: ""`), rows ordered as `StatsMapper.sourceLanguages` (year, works desc, language).

`QueryText` reads `websearch_to_tsquery` syntax: words are AND-ed; `"…"` is a phrase (an unclosed quote runs to the
end); `or` (any case) between two items ORs them; `-word` or `-"phrase"` excludes; tokens are what `garrulus_text`
produces; no token left matches nothing.

- [ ] **Step 1: Write the failing tests.**
  - `WorkSearchAgreementIT` (index with 2 shards; fixtures as in `SearchMapperIT` and `MentionedInAgreementIT`: every part
    flag, main and minor names, reference-only names, groups with members, acts with and without targets, journals of
    every level including unmeasured, works without a journal, languages and `none`, identifiers, two works with equal
    list dates, an undated work). Over a matrix of at least 60 filters built from each rule of the table alone and in
    the pairs that interact (taxon + mentionedIn, name + mainSubjectOnly, taxgroup + mentionedIn, hasActs + taxon,
    actType + name, level `none` + country): `page(f, 100, 0, FACETS)` ids equal, in order, the fixture works
    `workMatches(id, f)` accepts sorted by list date desc nulls last, id desc; `total` equals their number; every facet
    equals what counting the oracle's works gives (`mentionedIn` bucket P = the oracle count of `f.withMentionedIn([P])`).
    Paging: `offset` 3, `limit` 2 gives the 4th and 5th.
  - `WorkSearchIT`: ported expectations of `SearchMapperIT`'s search, count, facet, `mentionedInFacetCountsEachPartAsItsFilter`,
    yearCounts and feed tests; `lastAllowedPageIsAnswered` (Review Focus 4: 10,101 listed tiny docs written straight to
    the test index, `page(f, 100, 10000, [])` returns the last id); `responseWithShardFailuresIsUnavailable` (Review Focus
    1: `Facets`/`WorkSearch`'s response check given a `ShardStatistics` with `failed` 1 throws
    `SearchUnavailableException`); `missingAliasIsUnavailable`; `journalLevelChangeShowsWithoutReindex` (change a
    source's level, advance the `JournalFacts` clock 61 s, the level filter follows).
  - `QueryTextTest` with fixed texts: `carabus nov` matches a doc with both words only; `"sp nov"` matches the phrase,
    not `nov sp`; `carabus or bembidion`; `carabus -bembidion`; `qWithoutTokensMatchesNothing` (`-`, `"`, `***`);
    `unbalancedQuoteIsAPhraseToTheEnd` (`"sp nov` equals `"sp nov"`); case and accents: `Bäume` finds `bäume`, not
    `baume` (PG `simple` does not fold accents).
- [ ] **Step 2: Run** `mvn -B -pl search -am verify -Dit.test='WorkSearch*' -Dtest=QueryTextTest`: FAIL.
- [ ] **Step 3: Implement** `FilterQueries`, `Facets`, `QueryText`, `JournalFacts`, `WorkSearch` as specified above.
  `WorkSearch` logs one WARN a minute at most when it throws `SearchUnavailableException` (the reason, not the query).
- [ ] **Step 4: Run** the tests of step 2: PASS.
- [ ] **Step 5: Commit** `feat: work search queries on Elasticsearch, agreeing with the SQL filter`.

### Task 8: `web` searches ES

**Files:**
- Modify: `web/.../api/public_/WorkController.java` (`page`, facet validation), `TaxonController.java`,
  `SourceController.java` (year counts, recent works, languages), `web/.../feed/FeedController.java` (public feeds),
  `web/src/test/java/.../web/AbstractPostgresIT.java` (ES container, `garrulus.search.es-urls`, `SearchFixtures`),
  the web ITs that list works (`WorkControllerIT`, `TaxonControllerIT`, `FeedControllerIT`, `SubscriptionControllerIT`,
  every other IT that reads `/api/works`, `/api/taxa/*/works`, `/api/sources/*` or a public feed: grep for them).
- Create: `web/.../web/search/SearchBeans.java` (the `WorkSearch` bean on the alias of `SearchSchema.VERSION`),
  `web/.../web/search/SearchReaderHeartbeat.java`
- Test: `web/src/test/java/.../web/search/SearchUnavailableIT.java`, `SearchReaderHeartbeatIT.java`, additions to `WorkControllerIT`

**Interfaces:**
- Consumes: Task 7 `WorkSearch`, Task 2 `SearchStateMapper.seen`, `SearchFixtures.indexAll`.
- Produces: `WorkController.page(WorkFilter f, int limit, int offset, List<String> facets)` unchanged in signature: ids
  from `WorkSearch.page`, rows from `SearchMapper.byIds` re-ordered by the ES ids (ids Postgres does not return are
  skipped), total and facets from ES.

- [ ] **Step 1: Write the failing tests.**
  - The existing web ITs call `SearchFixtures.indexAll(ctx)` after inserting their fixtures; their expectations stay.
  - `WorkControllerIT.pageSkipsAnIdPostgresNoLongerLists` (Review Focus 2): index three works, set one to `MATCHED` in
    Postgres without syncing; the page lists the other two in order, total 3 (ES's), status 200.
  - `SearchUnavailableIT`: with `garrulus.search.es-urls` at the discard port, `/api/works`, `/api/taxa/X/works`,
    `/api/sources/{id}` and `/feeds/taxgroup/Insecta.atom` answer 503 and `/api/works` has body
    `{"status":503,"error":"search is unavailable"}`; `/api/works/{id}` still answers 200 (no search).
  - `SearchReaderHeartbeatIT`: `beat()` writes `search_reader` (version 1, now).
- [ ] **Step 2: Run** `mvn -B -pl web -am verify`: the new tests FAIL.
- [ ] **Step 3: Implement.** `SourceController` takes years from `yearCounts`, languages from `sourceLanguages`;
  `FeedController.publicFeed` takes ids from `feed(f, windowDays, LIMIT)` and rows from `feedByIds`, ordered by the ids.
  `SearchReaderHeartbeat.beat()`: `@Scheduled(fixedDelay = 60s)`, `seen(SearchSchema.VERSION)`, a failure is a WARN.
  The 503 reaches feeds as the status only (no JSON body needed there).
- [ ] **Step 4: Run** `mvn -B -pl web -am verify`: PASS.
- [ ] **Step 5: Commit** `feat: web search, taxon works, journal counts and public feeds from Elasticsearch`.

### Task 9: Remove the SQL search

**Files:**
- Modify: `store/.../store/search/SearchMapper.java` + `SearchMapper.xml` (delete `search`, `count`, `facet`,
  `facetRows`, `mentionedInFacet`, `yearCounts`, `feed`, `FACETS`, the `partFlag` sql; keep `where`, `mentionedIn`,
  `actsOnNames`, `workMatches`, `isIndexed`, `byIds`, `feedByIds`, `mainNames`, `titleMentions`, `workNames`,
  `namesDocSha`), `StatsMapper.java`/`.xml` (`sourceLanguages`, if no other caller), `WorkFilter.java`
  (`listIndexed`, if no other caller), `web/.../WorkController.java`, `web/src/main/resources/application.yml`
  (`front-counts-ttl`), `web/src/test/.../AbstractPostgresIT.java`, `README.md` (row `GARRULUS_WEB_FRONT_COUNTS_TTL`),
  `store/src/test/.../search/SearchMapperIT.java` (search/facet tests now in `WorkSearchIT`),
  `indexer/src/test/java/.../indexer/hits/MentionedInAgreementIT.java` (stays in `indexer`, which has both
  `SubscriptionMatcher` and, through `search`, `WorkSearch`; starts the ES container itself).
- Delete: `web/.../FrontPageCounts.java`, `FrontPageCountsTest.java`.

- [ ] **Step 1:** Move `MentionedInAgreementIT` onto ES (`SearchFixtures.indexAll` + `WorkSearch.page` in place of
  `search`/`count`) and run `mvn -B -pl indexer -am verify -Dit.test=MentionedInAgreementIT`: PASS.
- [ ] **Step 2:** Delete the listed code and config; `grep -rn "FrontPageCounts\|front-counts\|mentionedInFacet\|facetRows\|listIndexed"`
  over `*/src` and `README.md` finds nothing.
- [ ] **Step 3: Run** `mvn -B verify`: PASS (every module).
- [ ] **Step 4: Commit** `refactor: remove the SQL work search and the front page count cache`.

### Task 10: Admin endpoint and Index tab

**Files:**
- Create: `web/.../web/api/AdminSearchController.java`, `frontend/src/pages/admin/SearchIndexSection.tsx`, `.test.tsx`
- Modify: `frontend/src/api.ts` (`getAdminSearch`, `rebuildSearch`, types), `frontend/src/pages/admin/AdminStatusPage.tsx`
  (Index tab renders `SearchIndexSection` above the existing tables)
- Test: `web/src/test/java/.../web/api/AdminSearchControllerIT.java`

**Interfaces:**
- Produces `GET /api/admin/search` → `{"alias","version","live":{name,docs,primaryBytes,totalBytes,created,cursorSeq,
  swappedAt,syncedAt,lastError}|null,"building":{name,builtUntilId,maxListedId,docs,created}|null,"outbox":{rows,
  oldestSeconds},"failures":[{workId,index,error,at}],"nodes":[{node,totalBytes,usedBytes,availBytes}],"esError":string|null}`
  (ES parts null and `esError` set when ES fails; the Postgres parts always answer).
- Produces `POST /api/admin/search/rebuild` → 202 `{"id"}` (task `SEARCH_REBUILD {}` at LIVE, key `search-rebuild:manual`;
  an identical queued task answers its id). Both behind `AdminAccess`, `@Conditional(AdminAccessConfigured.class)`.

- [ ] **Step 1: Write the failing tests.** `AdminSearchControllerIT`: without a token 404/401 as the other admin endpoints;
  with the token the JSON above for a LIVE fixture row; with ES down `esError` is set and `outbox` still answers; POST
  queues one task, a second POST returns the same id. `SearchIndexSection.test.tsx` (msw): shows live index name, docs,
  size, lag, the node disks; the "Rebuild search index" button opens a confirmation and POSTs only after "Rebuild".
- [ ] **Step 2: Run** `mvn -B -pl web -am verify -Dit.test=AdminSearchControllerIT` and `cd frontend && npm test -- SearchIndexSection`: FAIL.
- [ ] **Step 3: Implement** with the existing admin table components (`adminTables.tsx`, `bytesText`); colours and type
  only from existing tokens.
- [ ] **Step 4: Run** both test commands and `cd frontend && npm run build`: PASS.
- [ ] **Step 5: Commit** `feat: admin search index status and rebuild`.

### Task 11: Latency script and scale test

**Files:**
- Create: `scripts/search-latency.sh`, `indexer/.../indexer/search/SearchScaleTestHandler.java`
- Test: `indexer/src/test/java/.../indexer/search/SearchScaleTestIT.java`

**Interfaces:**
- Produces `scripts/search-latency.sh <base URL> [runs=3]`: times (curl `time_total`) the requests of the spec's
  measured table: the SPA's default list request with its facets (copy the query string from the frontend's work list
  request), the Insects and hasActs chips, `facet=mentionedIn`, `taxgroup=Plants&mentionedIn=TITLE`,
  `/api/taxa/V2/works`, `/api/sources/440`, `/feeds/taxgroup/Insects.atom`, `source=440&facet=year`; prints median and
  max per request and exits 1 when any run took over 1 s.
- Produces task `SEARCH_SCALE_TEST {"copies":9,"runs":20,"keep":false}` (admin only): disk check for (copies + 1) times
  the live primary size; index `garrulus-works-scale-<yyyyMMdd-HHmmss>` at 0 replicas; every listed work written
  `copies + 1` times with ids `id + k * 1_000_000_000`; logs docs/s and the index size; then runs the script's filters
  through a `WorkSearch` on that index `runs` times each and writes p50/p95/max per filter as INFO and as admin notice
  `SEARCH_SCALE_TEST` (key `search-scale-test:<index>`); deletes the index unless `keep`.

- [ ] **Step 1: Write the failing test.** `SearchScaleTestIT`: 20 fixture works, `copies` 2: the notice exists, its body
  names every filter with three figures, the scratch index is gone afterwards; with `keep` it holds 60 docs.
- [ ] **Step 2: Run** `mvn -B -pl indexer -am verify -Dit.test=SearchScaleTestIT`: FAIL.
- [ ] **Step 3: Implement** both; `bash -n scripts/search-latency.sh` and `shellcheck` if installed.
- [ ] **Step 4: Run** the IT: PASS. Locally run the script against a running `web` on 18080 with a filled index and
  keep its output for the commit message.
- [ ] **Step 5: Commit** `feat: search latency script and SEARCH_SCALE_TEST`.
- [ ] **Step 6 (after the commit, with Markus's go-ahead only):** on garrulus.app queue `SEARCH_SCALE_TEST
  {"copies":9}`. If sync throughput is under 3,000 works/s or any filter's max is over 1 s, report the figures before
  any change: the levers, in the spec's order, are more shards, a size-0 `_msearch` for the aggregations, a longer
  refresh interval; for throughput, `garrulus.search.sync-parallelism` sending a batch as N concurrent bulks.

### Task 12: Documents

**Files:**
- Modify: `CLAUDE.md`, `README.md` (Protocols: Elasticsearch among the services Garrulus uses), `docs/design.md`
  ("Search starts in Postgres" → Elasticsearch), `frontend/src/pages/ProtocolsPage.tsx` (only if it lists services)
- Create: `docs/adr/0016-work-search-elasticsearch.md`
- Modify (private deploy repo, separate commit there): `~/code/col/deploy/garrulus/README.md` (the ES steps and the
  scale-test results; `GARRULUS_SEARCH_ES_URLS` in `garrulus.env`)

- [ ] **Step 1:** `CLAUDE.md`: a "Search (Elasticsearch)" section: what is in ES and what stays in SQL, the alias and
  index names, outbox and sync, `SEARCH_REBUILD`, the replica procedure, `SearchSchema.VERSION` and the two-step deploy
  rule ("search schema vN: deploy the indexer first"), the 503 rule, local `docker compose up -d db es`, ITs and
  `SearchFixtures`, `garrulus.search.sync-enabled`; remove the `FrontPageCounts`, `front-counts-ttl`,
  `work_list_date_*_idx` and "change the ORDER BY in SearchMapper.search" text; Commands add `es`.
- [ ] **Step 2:** ADR-0016: context (measured table), decision (the spec's decisions), consequences (no fallback, two
  copies, two-step deploy for a schema bump, V34 later).
- [ ] **Step 3: Run** `mvn -B -pl store test -Dtest='ConfigurationDocTest,ProtocolsDocTest'` and, if the page changed,
  `cd frontend && npm test -- ProtocolsPage`: PASS.
- [ ] **Step 4: Commit** `docs: work search on Elasticsearch (CLAUDE.md, README, design, ADR-0016)`; then in the deploy
  repo `docs: garrulus search on the CoL Elasticsearch cluster` (no secrets copied from other files).

### Task 13: Drop the old search indexes (V34), after deploy step 3

Only once Markus confirms the ES `web` is live on garrulus.app.

**Files:**
- Create: `store/src/main/resources/db/migration/V34__drop_sql_search_indexes.sql`
- Test: `store/src/test/java/.../store/SchemaIT.java` (one case)

- [ ] **Step 1:** For each of `work_list_date_idx`, `work_list_date_named_idx`, `work_fts_idx` with column `fts`,
  `work_language_idx`: `grep -rn` the column, index and function names over `*/src/main` and record which query still
  needs it (EXPLAIN on a local database with data, if a query filters or sorts on it). Keep any index a remaining query
  uses and the function `work_list_date` (the document builder calls it).
- [ ] **Step 2: Write the failing test** `SchemaIT.sqlSearchIndexesAreGone`: the dropped indexes and `work.fts` do not
  exist in `pg_indexes`/`information_schema.columns`.
- [ ] **Step 3: Write V34** with `DROP INDEX IF EXISTS` for each and `ALTER TABLE work DROP COLUMN fts`; run
  `mvn -B -pl store verify -Dit.test=SchemaIT`: PASS; then `mvn -B verify`: PASS.
- [ ] **Step 4: Commit** `feat: drop the indexes only the SQL search used (V34)`.

## After the tasks

Deploy as the spec's "Deploy" section says, each step with Markus's go-ahead: check that the CoL cluster answers from
the VM; set `GARRULUS_SEARCH_ES_URLS`; `TARGET=indexer` (V33, bootstrap build; the old `web` keeps the SQL search);
when `GET /api/admin/search` shows the index live, `TARGET=web`; run `scripts/search-latency.sh https://garrulus.app`.
Task 13 follows only then. Update the memory note `search-elasticsearch` with what was built and deployed.
