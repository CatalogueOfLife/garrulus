# Collections and the ZOBODAT route Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Admin-kept, domain and rule collections of journals with a `collection=` filter across API, feeds, follows and
website (part A), then a ZOBODAT route that maps ZOBODAT's series to journals, reads their volumes since 2000 and
their PDFs, one request at a time, behind a switch that is off (part B).

**Architecture:** Collections are two tables (`collection`, `collection_source`) plus rules and exclusions; the filter
expands at query time to member journal ids through `JournalFacts` (Elasticsearch) and a sub-select (SQL). ZOBODAT is
one HTML route per series (adapter `zobodat`), a weekly `ZOBODAT_SERIES` job for the series index, an in-flight limit
in `PoliteHttp`, an Anubis solver for consented hosts, and small changes to the PDF route, work matching and sampling.

**Tech Stack:** Java 25, Spring Boot 4.1, MyBatis, Flyway, Postgres 19, Elasticsearch, WireMock and Testcontainers in
tests, React + Mantine + Vitest, crawler-commons (`EffectiveTldFinder`).

**Spec:** `docs/superpowers/specs/2026-12-18-collections-design.md` (part A) and
`docs/superpowers/specs/2026-12-18-zobodat-route-design.md` (part B). Read both before any task.

## Global Constraints

- No request to zobodat.at, ever, while building or testing; ZOBODAT tests use WireMock or local fixtures only.
- `garrulus.zobodat.enabled` (`GARRULUS_ZOBODAT_ENABLED`) defaults to `false`; `zobodat.at` stays in
  `garrulus.discovery.feeds.exclude-hosts`.
- Migrations: collections `V35__collections.sql`, ZOBODAT `V36__zobodat.sql`; never edit an older one. The planned
  `work.fts` drop moves to V37: update `docs/search.md` and `CLAUDE.md` (status section) in task A1.
- Collection slug: `[a-z0-9]+(-[a-z0-9]+)*`, at most 40 characters, fixed after creation.
- Domain collections: only for registrable domains with at least 3 public journals (active and `tier = 'FOLLOWED'`).
- ZOBODAT pace: limiter key `zobodat.at` for the host and all subdomains, 1 s interval, at most 1 request in flight.
- Every new public GET under `/api` goes into `web/src/main/resources/static/api/openapi.yaml`; every new
  `application.yml` variable into README "Configuration"; new endpoints, feeds and crawling rules into README "Protocols"
  and `frontend/src/pages/ProtocolsPage.tsx`.
- Each task updates the reference doc of the part it changes in the same commit (`docs/public-api.md`,
  `docs/journal-admin.md`, `docs/html-layer.md`, `docs/pdf-route.md`, `docs/harvest.md`, `docs/journal-registry.md`).
- Commit on main, staging only the task's files; no attribution lines in commit messages.
- Both designs (Newspaper, Archive): type and colours from the tokens only.

## Review Focus

- A collection slug that exists but has no members, or only non-public members: works list empty, collection page shows
  0 journals, feed valid and empty; never a 500. (A2, A3)
- A journal merged away while it is a member, or while a ZOBODAT series points at it: membership and series move to the
  survivor without a duplicate key error. (A1, B6)
- Two ZOBODAT requests from different tasks at the same moment (a harvest, a PDF download, sampling): they never overlap,
  and the PDF route defers instead of blocking a worker for long. (B1, B3)
- A ZOBODAT citation line whose title itself contains " – " or ends without a final full stop, and a volume with year
  range `2014-2015`: title, pages and year still parsed. (B5)
- A challenge page from a host not in `challenge-hosts`, or an Anubis answer the solver does not understand: a refusal
  and an admin notice, never a loop. (B2)

---

## Part A: Collections

### Task A1: Schema and store for collections

**Files:**
- Create: `store/src/main/resources/db/migration/V35__collections.sql`
- Create: `store/src/main/java/org/catalogueoflife/garrulus/store/collection/{Collection.java,CollectionMapper.java}`,
  `store/src/main/resources/org/catalogueoflife/garrulus/store/collection/CollectionMapper.xml`
- Modify: `store/src/main/resources/org/catalogueoflife/garrulus/store/source/SourceMapper.xml` (`moveToHolder`),
  `docs/search.md`, `CLAUDE.md`
- Test: `store/src/test/java/org/catalogueoflife/garrulus/store/collection/CollectionMapperIT.java`

**Interfaces:**
- Produces: tables `collection (id, slug UNIQUE, kind CHECK ('CURATED','DOMAIN'), domain UNIQUE NULL, title,
  description, homepage, title_set_by_admin boolean, created_at, updated_at)`, `collection_source (collection_id,
  source_id, origin CHECK ('ADMIN','RULE','DOMAIN','ZOBODAT'), added_at, PK (collection_id, source_id))`,
  `collection_rule (collection_id, domain, PK)`, `collection_exclusion (collection_id, source_id, PK)`;
  `subscription_type_check` with `COLLECTION`.
- Produces: `record Collection(long id, String slug, String kind, @Nullable String domain, String title, @Nullable String
  description, @Nullable String homepage, boolean titleSetByAdmin)`.
- Produces `CollectionMapper`: `List<Collection> list(@Nullable String kind)`, `@Nullable Collection bySlug(String slug)`,
  `long insert(Collection c)`, `void update(Collection c)`, `void delete(long id)` (also deletes COLLECTION
  subscriptions with that slug), `List<Long> memberIds(long collectionId)`, `int publicMemberCount(long collectionId)`,
  `List<Collection> forSource(long sourceId)`, `void addMember(long collectionId, long sourceId, String origin)` (ON
  CONFLICT DO NOTHING), `void removeMember(long collectionId, long sourceId)`, `void replaceMembers(long collectionId,
  String origin, List<Long> sourceIds)` (deletes members of that origin not in the list, adds the rest, never touches
  other origins or excluded ids), rule and exclusion CRUD (`List<String> rules(long)`, `setRules(long, List<String>)`,
  `exclude(long, long)`, `unexclude(long, long)`, `List<Long> exclusions(long)`).

- [ ] **Step 1: Write the failing tests** in `CollectionMapperIT`: `insertAndFindBySlug` (round trip, `kind`
  `CURATED`); `replaceMembersKeepsAdminMembers` (ADMIN member 1, RULE members 2,3; `replaceMembers(c, "RULE", [3,4])` →
  members {1,3,4}); `replaceMembersSkipsExclusions` (exclude 4 → {1,3}); `deleteRemovesFollows` (a COLLECTION
  subscription with the slug is gone); `mergeMovesMembership` (source 7 and 8 both members, `moveToHolder` 8→7 leaves one
  row for 7, and a membership only 8 had moves to 7); `subscriptionTypeCollectionAccepted`.
- [ ] **Step 2: Run** `mvn -B -pl store -am verify -Dit.test=CollectionMapperIT` → FAIL (no table).
- [ ] **Step 3: Write V35, the record, mapper and XML; extend `moveToHolder`** with `INSERT … SELECT … ON CONFLICT DO
  NOTHING` then `DELETE` of the merged-away id's rows, before the source row is deleted. Header comment names the spec.
  In `docs/search.md` and `CLAUDE.md` replace "V35" for the `work.fts` drop with "V37".
- [ ] **Step 4: Run** the IT → PASS.
- [ ] **Step 5: Commit** `feat(collections): collection tables and mapper (V35)`.

### Task A2: The `collection` filter in search and SQL

**Files:**
- Modify: `store/.../search/WorkFilter.java` (component `@Nullable String collection` after `source`, Builder setter,
  `withMentionedIn`), `store/.../search/JournalFactRow.java` (`List<String> collections`),
  `store/src/main/resources/.../search/SearchDocMapper.xml` (`journalFacts` selects `ARRAY(SELECT c.slug FROM
  collection_source cs JOIN collection c ON c.id = cs.collection_id WHERE cs.source_id = s.id) AS collections`, and the
  query also returns journals that are members of any collection), `store/.../search/SearchMapper.xml` (`where`),
  `search/.../query/FilterQueries.java`
- Test: `search/src/test/java/.../WorkSearchAgreementIT.java`, `search/src/test/java/.../query/FilterQueriesTest.java`

**Interfaces:**
- Produces: `WorkFilter.collection()`, `JournalFacts.ids(r -> r.collections().contains(slug))`,
  `@Nullable Query FilterQueries.collection(WorkFilter f)` = `sourceIn(ids)` (empty list → match none).
- SQL: `AND w.source_id IN (SELECT cs.source_id FROM collection_source cs JOIN collection c ON c.id = cs.collection_id
  WHERE c.slug = #{f.collection})`.

- [ ] **Step 1: Failing tests:** `FilterQueriesTest.collectionExpandsToMembers` (facts with journals 1,2 in `zobodat` →
  a terms query on `source` with "1","2"); `collectionWithoutMembersMatchesNothing`; agreement IT cases
  `collectionOnly`, `collectionAndSource`, `collectionAndTaxon`, `emptyCollection` (ES ids equal SQL ids).
- [ ] **Step 2: Run** `mvn -B -pl search -am verify -Dtest=FilterQueriesTest -Dit.test=WorkSearchAgreementIT` → FAIL.
- [ ] **Step 3: Implement** the field, the facts column, the query clause (registered beside `source(f)`) and the SQL.
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `feat(collections): collection filter in search and follow SQL`.

### Task A3: Public API, feed and preview

**Files:**
- Create: `web/src/main/java/org/catalogueoflife/garrulus/web/api/public_/CollectionController.java`
- Modify: `WorkController.java` (param `collection`), `SourceController.java` (`collection` on `/api/sources`, via
  `listPublic`/`countPublic` in `SourceMapper.xml`), `TaxonTreeController.java` + `store/.../stats/TaxonTreeMapper.xml`
  (sum over `source_id = ANY(#{sources})`), `web/.../feed/FeedController.java` (`/feeds/collection/{slug}.atom`),
  `PagePreviewController.java` (`/collection/{slug}`), `openapi.yaml`, `docs/public-api.md`, `README.md` (Protocols),
  `frontend/src/pages/ProtocolsPage.tsx`
- Test: `CollectionControllerIT`, `WorkControllerIT`, `TaxonTreeControllerIT`, `FeedControllerIT`, `PagePreviewTest`

**Interfaces:**
- Consumes: `CollectionMapper` (A1), `WorkFilter.collection` (A2).
- Produces: `GET /api/collections?kind=` → `[{slug, kind, domain, title, description, homepage, journals}]` sorted by
  title, only collections with `journals > 0` unless `kind=CURATED`; `GET /api/collections/{slug}` → same plus
  `journalIds`, 404 for an unknown slug. As a filter an unknown slug is a 400 `unknown collection <slug>`.
  `collection` with `yearFrom`/`yearTo` on `/api/stats/taxa` is a 400, like `source`.

- [ ] **Step 1: Failing tests:** `CollectionControllerIT.listsCuratedWithPublicCount` (one FOLLOWED + one CANDIDATE
  member → `journals` 1), `unknownSlug404`, `detailHasOnlyPublicJournalIds`; `WorkControllerIT.collectionFilters`,
  `unknownCollection400`; `TaxonTreeControllerIT.collectionSumsMembers` (two journals with 2 and 3 works under a taxon →
  5), `collectionWithYears400`; `FeedControllerIT.collectionFeedListsMemberWorks`, `unknownCollectionFeed404`;
  `PagePreviewTest.collectionPreviewHasTitleAndCanonical`. `OpenApiCoverageTest` must pass.
- [ ] **Step 2: Run** `mvn -B -pl web -am verify -Dit.test='CollectionControllerIT,WorkControllerIT,TaxonTreeControllerIT,FeedControllerIT' -Dtest='PagePreviewTest,OpenApiCoverageTest'` → FAIL.
- [ ] **Step 3: Implement** the controller, params, mapper changes, feed, preview, docs and protocol entries.
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `feat(collections): public collections API, filter, feed and preview`.

### Task A4: COLLECTION follows

**Files:**
- Modify: `indexer/.../hits/WorkInfo.java` (`List<String> collections`, slugs of the work's journal), the mapper that
  builds `WorkInfo`, `indexer/.../hits/SubscriptionMatcher.java`, `store/.../SubscriptionMapper.xml` (`candidates`:
  `OR (type = 'COLLECTION' AND target IN (SELECT c.slug FROM collection c JOIN collection_source cs ON cs.collection_id
  = c.id WHERE cs.source_id = #{sourceId}))`), `web/.../me/SubscriptionController.java` (`TYPES`, slug validation, dto),
  `docs/public-api.md`
- Test: `SubscriptionMatcherTest`, `HitMatcherIT`, `SubscriptionControllerIT`

**Interfaces:**
- Produces: `WorkInfo(long id, @Nullable Long sourceId, String textLevel, List<String> collections)`; COLLECTION matches
  like SOURCE (membership, not names).

- [ ] **Step 1: Failing tests:** `SubscriptionMatcherTest.collectionMatchesMemberWork`, `collectionNoMatchOutside`,
  `collectionNewNamesOnlyNeedsAct`; `HitMatcherIT.collectionFollowGetsHit`; `SubscriptionControllerIT.followCollection`,
  `followUnknownCollection400`.
- [ ] **Step 2: Run** `mvn -B -pl indexer,web -am verify -Dtest=SubscriptionMatcherTest -Dit.test='HitMatcherIT,SubscriptionControllerIT'` → FAIL.
- [ ] **Step 3: Implement** (the matcher's `source` boolean becomes "membership type": SOURCE or COLLECTION).
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `feat(collections): COLLECTION follows`.

### Task A5: Admin API for collections and the journal list

**Files:**
- Create: `web/.../api/AdminCollectionsController.java`
- Modify: `AdminSourceController.java` (`collection=` filter; bulk "add to / remove from collection" beside `BulkTier`),
  `docs/journal-admin.md`
- Test: `web/src/test/java/.../api/AdminCollectionsControllerIT.java`, `AdminSourceControllerIT`

**Interfaces:**
- Produces: `GET/POST /api/admin/collections`, `GET/PATCH/DELETE /api/admin/collections/{slug}` (PATCH title,
  description, homepage; on a DOMAIN collection sets `title_set_by_admin`), `PUT /api/admin/collections/{slug}/rules`
  (`["springer.com", …]`, CURATED only, enqueues `REBUILD_COLLECTIONS`), `POST/DELETE
  /api/admin/collections/{slug}/members/{sourceId}` (CURATED only; DELETE of a RULE member records an exclusion),
  `POST /api/admin/collections/rebuild` (enqueues `REBUILD_COLLECTIONS` `{}` at BACKGROUND, key
  `collections:rebuild:<date>`), bulk `POST /api/admin/sources/bulk-collection` `{collection, action: ADD|REMOVE, ids |
  filter}`. A slug that is taken (or would be a domain's slug) is a 409.

- [ ] **Step 1: Failing tests:** `createCuratedAndList`, `slugInvalid400`, `slugTaken409`, `domainMembersReadOnly409`,
  `removeRuleMemberExcludes`, `rulesSaveEnqueuesRebuild`, `bulkAddByFilter`, `adminListFiltersByCollection`,
  `tokenRequired401`.
- [ ] **Step 2: Run** `mvn -B -pl web -am verify -Dit.test='AdminCollectionsControllerIT,AdminSourceControllerIT'` → FAIL.
- [ ] **Step 3: Implement** (model on `AdminLicencePagesController`).
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `feat(collections): admin collections API and journal list filter`.

### Task A6: Domain and rule membership task

**Files:**
- Create: `indexer/.../collection/{RebuildCollectionsHandler.java,Domains.java}`
- Modify: `RebuildStatsHandler.java` (enqueue `REBUILD_COLLECTIONS` when done), `docs/journal-registry.md`
- Test: `DomainsTest`, `RebuildCollectionsHandlerIT`

**Interfaces:**
- Produces: `static @Nullable String Domains.of(@Nullable String host)` via `EffectiveTldFinder.getAssignedDomain(host,
  true, false)` (lower case; null for null, IP or unknown suffix); task type `REBUILD_COLLECTIONS` (payload `{}`).
- Behaviour: domains with ≥ 3 public journals get a DOMAIN collection (slug = domain with `.` → `-`, `-domain` appended
  if a curated slug has it; title = domain unless `title_set_by_admin`; description "Journals whose website is on
  <domain>"); every DOMAIN collection `replaceMembers(origin DOMAIN, all journals of the domain)`; every CURATED
  collection with rules `replaceMembers(origin RULE, journals of its rule domains)`. DOMAIN collections are never deleted.

- [ ] **Step 1: Failing tests:** `DomainsTest`: `link.springer.com`→`springer.com`, `zookeys.pensoft.net`→`pensoft.net`,
  `www.bbc.co.uk`→`bbc.co.uk`, `127.0.0.1`→null. IT: `domainWithThreePublicJournalsGetsCollection`,
  `twoJournalsNoCollection`, `membersIncludeNonPublic`, `adminTitleKept`, `ruleAddsAndRemoves`, `exclusionRespected`,
  `domainCollectionKeptWhenEmpty`.
- [ ] **Step 2: Run** `mvn -B -pl indexer -am verify -Dtest=DomainsTest -Dit.test=RebuildCollectionsHandlerIT` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `feat(collections): domain collections and rule members`.

### Task A7: Website: journals filter, collection page, journal page, search chip, follow

**Files:**
- Create: `frontend/src/pages/CollectionPage.tsx` (+ test)
- Modify: `frontend/src/api.ts` (`listCollections`, `getCollection`, `listSources({collection})`, follow type
  `'COLLECTION'`, `FILTER_KEYS` gets `collection`), `routes.tsx` (`/collection/:slug`), `JournalsPage.tsx`,
  `SourcePage.tsx`, `SearchPage.tsx` (chip), `components/FilterSidebar.tsx` (`TREE_KEYS` + `collection`),
  `components/FollowButton.tsx`, `FollowActions.tsx`, `pages/FollowingPage.tsx`
- Test: `JournalsPage.test.tsx`, `CollectionPage.test.tsx`, `SourcePage.test.tsx`, `SearchPage.test.tsx`,
  `FollowingPage.test.tsx`

**Interfaces:**
- Consumes: A3 endpoints and A4 follow type.

- [ ] **Step 1: Failing tests:** journals page shows a "Collection" select with groups "Collections" and "Websites"
  only when collections exist, sets `?collection=`, and a line "Collections: ZOBODAT" linking `/collection/zobodat`;
  collection page shows title, description, homepage link, "Show papers" to `/?collection=zobodat`, feed link, Follow,
  journal rows; journal page shows "Collections: ZOBODAT" only when a member; search shows a removable chip
  "Collection: ZOBODAT"; following page labels "Collection".
- [ ] **Step 2: Run** `cd frontend && npm test -- --run` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npm test -- --run && npm run build` → PASS.
- [ ] **Step 5: Commit** `feat(collections): collections on the website`.

### Task A8: Admin website: collections pages, journal page, list default

**Files:**
- Create: `frontend/src/pages/admin/{AdminCollectionsPage.tsx,CollectionDialog.tsx}` (+ test)
- Modify: `AdminLayout.tsx` (nav "Collections"), `routes.tsx` (`admin/collections`), `AdminJournalPage.tsx`
  (collections of the journal, add/remove), `AdminJournalsPage.tsx` (collection filter, bulk add/remove, Status default
  ACTIVE: no `status` → `publicationStatus=ACTIVE`; `status=any` → none; the default does not apply with `q`, revival
  filter or `collection`), `api.ts`
- Test: `AdminCollectionsPage.test.tsx`, `AdminJournalsPage.test.tsx`, `AdminJournalPage.test.tsx`

- [ ] **Step 1: Failing tests:** create/edit/delete a curated collection, edit rules, rebuild button; DOMAIN rows show
  no member editing; `AdminJournalsPage` sends `publicationStatus=ACTIVE` by default, none with `status=any`, none with
  `q=` or `revival=true` or `collection=`; bulk "Add to collection" sends the selection.
- [ ] **Step 2: Run** `cd frontend && npm test -- --run` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npm test -- --run && npm run build` → PASS.
- [ ] **Step 5: Commit** `feat(admin): collections pages; journal list hides ceased journals by default`.

---

## Part B: The ZOBODAT route

### Task B1: One request in flight per host key

**Files:**
- Modify: `indexer/.../http/HostLimiter.java`, `indexer/.../http/PoliteHttp.java` (`keyFor`: `zobodat.at` and
  `*.zobodat.at` → key `zobodat.at`, channels included; slot held around `follow(...)` until the body is read),
  `indexer/.../HarvestConfig.java` (`garrulus.http.max-in-flight`), `indexer/src/main/resources/application.yml`,
  `README.md` (Configuration)
- Test: `HostLimiterTest`, `PoliteHttpInFlightIT` (WireMock, a 2 s delayed response)

**Interfaces:**
- Produces: `HostLimiter.Slot HostLimiter.enter()` (blocking) and `@Nullable HostLimiter.Slot tryEnter(Duration max)`,
  `Slot implements AutoCloseable`; `PoliteHttp.get(..., Duration slotWait)` overload: when the slot is not free within
  `slotWait` it throws `HostBusy(URI)` (a new unchecked exception in `http/`). `max-in-flight` format `host=n,...`,
  default empty; VM value `zobodat.at=1`.

- [ ] **Step 1: Failing tests:** `HostLimiterTest.secondEnterWaitsForClose`, `tryEnterTimesOut`;
  `PoliteHttpInFlightIT.noOverlapOnLimitedHost` (two threads, delayed stub, request start times differ by ≥ the response
  time), `subdomainsShareKey` (`www.zobodat.at` and `zobodat.at` resolve to one limiter; stub hosts mapped to WireMock),
  `busyThrowsHostBusy`, `unlimitedHostOverlaps`.
- [ ] **Step 2: Run** `mvn -B -pl indexer -am verify -Dtest=HostLimiterTest -Dit.test=PoliteHttpInFlightIT` → FAIL.
- [ ] **Step 3: Implement** (a `Semaphore` per limiter key; the start interval is still taken after entering).
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `feat(http): in-flight limit per host key; zobodat.at as one key`.

### Task B2: Answering Anubis for consented hosts

**Files:**
- Create: `indexer/.../http/challenge/{ChallengeHosts.java,ChallengeCookies.java,AnubisSolver.java}`
- Modify: `PoliteHttp.java` (on a challenge page from a consented host: solve, keep cookie, repeat once; cookie header
  sent to consented hosts), `HarvestConfig.java` (`garrulus.http.challenge-hosts`), `application.yml`, `README.md`
  (Configuration, Protocols), `ProtocolsPage.tsx`, `docs/adr/0014-html-adapters.md` (amendment)
- Test: `AnubisSolverTest` (recorded challenge JSON → nonce whose SHA-256 meets the difficulty), `AnubisIT`
  (Testcontainers, pinned `ghcr.io/techarohq/anubis:<version>` in front of a WireMock target, policy that challenges
  every User-Agent)

**Interfaces:**
- Produces: `boolean ChallengeHosts.consented(URI)`; `Optional<String> ChallengeCookies.cookieFor(URI)`;
  `AnubisSolver.Outcome solve(URI page, String html, PoliteHttp http)` with outcomes `SOLVED`, `UNSUPPORTED`,
  `FAILED`. An unsupported or failed challenge throws the existing refusal path and writes admin notice kind
  `CHALLENGE_UNSOLVED` (one a day per host).

- [ ] **Step 1: Failing tests:** `AnubisIT.solvesAndReusesCookie` (second request has no challenge),
  `notConsentedHostStaysRefused`, `unknownChallengeIsRefusalWithNotice`; `AnubisSolverTest.findsNonce`,
  `respectsTimeLimit`.
- [ ] **Step 2: Run** `mvn -B -pl indexer -am verify -Dtest=AnubisSolverTest -Dit.test=AnubisIT` → FAIL.
- [ ] **Step 3: Implement** after reading the pinned version's challenge protocol in the Anubis source; the
  User-Agent never changes; every exchange request goes through the limiter and slot (B1).
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `feat(http): answer Anubis challenges of consented hosts`.

### Task B3: PDF route: excluded hosts, host caps, BUSY

**Files:**
- Modify: `indexer/.../content/pdf/PdfRoute.java` (`blocked()` refuses `ExcludedHosts` unless the host is zobodat.at and
  `garrulus.zobodat.enabled`; per-host cap; `tryEnter` 3 s → outcome `BUSY`, asked again like `CAPPED`),
  `PdfProperties` (`host-daily-caps`), `application.yml`, `README.md`, `docs/pdf-route.md`
- Test: `PdfRouteIT` (or the existing PdfRoute test class)

**Interfaces:**
- Consumes: `ExcludedHosts`, `HostBusy`/`tryEnter` (B1).
- Produces: outcomes `EXCLUDED_HOST`, `BUSY`; `api_usage` key `PDF_HOST:<host>` for hosts in `host-daily-caps`
  (those do not count against `daily-cap`/`backfill-daily-cap`).
- Abstracts: check whether GROBID abstracts of closed PDFs are shown; if so add `garrulus.content.pdf.no-abstract-hosts`
  (VM `zobodat.at`) and test `zobodatAbstractNotShown`.

- [ ] **Step 1: Failing tests:** `excludedHostNotFetchedWhileSwitchOff` (no WireMock request recorded),
  `redirectIntoExcludedHostRefused`, `zobodatFetchedWhenEnabled`, `hostCapSeparateFromDailyCap`, `busySlotDefers`.
- [ ] **Step 2: Run** `mvn -B -pl indexer -am verify -Dit.test=PdfRouteIT` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `fix(pdf): honour excluded hosts; per-host caps and BUSY`.

### Task B4: ZOBODAT identifier and the volume–page match

**Files:**
- Modify: `store/.../ident/IdScheme.java` (builtin `ZOBODAT`, label "ZOBODAT", work only, digits, template
  `https://www.zobodat.at/publikation_articles.php?id={v}`, added to `ALL`), `indexer/.../layer/html/Entry.java`
  (component `List<Identifier> identifiers`, old constructor kept; `key()` uses the first identifier after the DOI),
  `HtmlEntries.java` (adds them), `store/.../work/WorkUpsert.java` (rule after `byTitle`), `WorkMapper.xml`
  (`findByVolumePage`), `docs/adr/0008-*.md` (amendment), `docs/merge-ranks.md` if wording on matching is there
- Test: `IdSchemeTest`, `WorkUpsertIT`, `HtmlEntriesTest`

**Interfaces:**
- Produces: `IdScheme.ZOBODAT`; match rule: no DOI on the record, same `source_id`, same `year`, same first number of
  `volume` (digits before the first non-digit), same first page, and same first-author family name when both have
  authors; never joins two different DOIs.

- [ ] **Step 1: Failing tests:** `IdSchemeTest.zobodatDigitsAndLink`; `WorkUpsertIT.volumePageJoinsDoiWork` (DOI work
  LBB 2006 vol "38" p "1045-1059"; ZOBODAT record vol "38_2", pages "1045 - 1059", different title → same id, ZOBODAT
  identifier added), `volumePageDifferentAuthorNoJoin`, `volumePageOtherYearNoJoin`; `HtmlEntriesTest.extraIdentifiers`.
- [ ] **Step 2: Run** `mvn -B -pl store,indexer -am verify -Dtest='IdSchemeTest,HtmlEntriesTest' -Dit.test=WorkUpsertIT` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `feat(work): ZOBODAT identifier; join by journal, year, volume and first page`.

### Task B5: Parsing ZOBODAT pages

**Files:**
- Create: `indexer/.../zobodat/ZobodatPages.java`, test resources `indexer/src/test/resources/zobodat/*.html`
  (hand-written, trimmed copies with the same markup as Markus's saved pages: series index with 3 series; series page
  with volumes `24_5 (2026)`, `13 (2014-2015)` and a `volumes_p=2` link; Carinthia-like header with `ISSN: 0374-6771`
  and `URL:`; Weevil-like "Keine Bände gefunden"; volume page with the "Süd-Kalimantan – …" entry)
- Test: `ZobodatPagesTest`

**Interfaces:**
- Produces: `record SeriesRef(int id, String title)`; `List<SeriesRef> series(Document index)`;
  `record Volume(int id, String label, @Nullable Integer year, String title)`; `record SeriesPage(String title,
  List<String> issns, @Nullable URI homepage, List<Volume> volumes, @Nullable URI next)`; `SeriesPage series(Document,
  URI base)`; `record Article(int id, List<String> authors, @Nullable Integer year, String title, @Nullable String
  pages, @Nullable URI pdf)`; `List<Article> articles(Document volume, String seriesTitle, String volumeLabel, URI base)`;
  `@Nullable URI next(Document)` for article lists.

- [ ] **Step 1: Failing tests:** `indexHas3Series`; `seriesPageVolumesNewestFirst` (labels, years 2026 and 2015 for
  `2014-2015`); `seriesNextPage` (`?id=2853&volumes_p=2`); `issnAndUrlFromHeader`; `noVolumes`;
  `titleWithDashKept` ("Süd-Kalimantan – entomologische und andere Beobachtungen. South Kalimantan – entomological and
  other observations"); `pagesAndPdf` ("43 - 64", absolute PDF URI); `authorsInOrder`; `onePageArticle` ("76");
  `missingFinalStop`.
- [ ] **Step 2: Run** `mvn -B -pl indexer -am verify -Dtest=ZobodatPagesTest` → FAIL.
- [ ] **Step 3: Implement** with jsoup (selectors `div.result`, `div.title`, `a[href^=publikation_volumes.php]`,
  `li.result`, `a[href^=publikation_articles.php]`, `a[href^=pdf/]`, `a[href^=personen.php]`); the title is cut from
  the right by the suffix " – <series> – <label>: <pages>" (final "." optional).
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `feat(zobodat): parse series index, series and volume pages`.

### Task B6: Series table and the `ZOBODAT_SERIES` job

**Files:**
- Create: `store/src/main/resources/db/migration/V36__zobodat.sql`, `store/.../zobodat/{ZobodatSeries.java,
  ZobodatSeriesMapper.java}` + XML, `indexer/.../zobodat/{ZobodatProperties.java,ZobodatSeriesHandler.java,
  ZobodatScheduler.java}`
- Modify: `SourceMapper.xml` (`moveToHolder` moves `zobodat_series.source_id`), admin list proposal kind `CEASE`
  (`AdminSourceController`, `docs/journal-admin.md`), `application.yml`, `README.md`, `docs/journal-registry.md`,
  `docs/harvest.md`
- Test: `ZobodatSeriesHandlerIT` (WireMock serving the B5 fixtures; `base-url` property points at it)

**Interfaces:**
- Produces: table `zobodat_series` (spec §4) and origin `ZOBODAT` in `source_origin_check`; properties
  `garrulus.zobodat.{enabled=false, base-url=https://www.zobodat.at/, series-cron=0 0 3 * * SUN, first-year}`; task
  `ZOBODAT_SERIES` payload `{"cursor":<series index position or null>}`, BACKGROUND, one series page per task page.
- Mapping order: ISSN → series id already mapped → unique `JournalTitleKey` → create (origin ZOBODAT, CANDIDATE,
  CEASED/UNKNOWN/`last_issue_year` when newest < 2000); no volumes → no journal. Joins collection `zobodat` (origin
  ZOBODAT; created if missing). Route `{"adapter":"zobodat","series":N}` for newest ≥ 2000, origin SEED, PENDING. New
  volume on a followed journal's ACTIVE route → LIVE `HARVEST_HTML` for that route. Existing journals are never
  re-tiered or ceased; proposal `CEASE` when ZOBODAT's newest volume < 2000 and the journal is ACTIVE.
- Disabled: `enabled()` false while the switch is off (tasks wait), and the scheduler enqueues nothing.

- [ ] **Step 1: Failing tests:** `switchOffNoRequests`; `newSeriesCreatesCandidate`; `oldSeriesCreatedCeased`
  (`last_issue_year` 1894); `issnMapsExistingJournal` (not re-tiered); `titleKeyMapsUniqueOnly`;
  `noVolumesNoJournal`; `membersOfZobodatCollection`; `routeCreatedPending`; `newVolumeQueuesLiveHarvest`;
  `existingOldGetsCeaseProposal`; `secondPageReadOnlyUntilBefore2000`; `mergeMovesSeries`.
- [ ] **Step 2: Run** `mvn -B -pl indexer -am verify -Dit.test=ZobodatSeriesHandlerIT` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `feat(zobodat): series index job, journals and routes (V36)`.

### Task B7: The `zobodat` adapter and its route lifecycle

**Files:**
- Create: `indexer/.../layer/html/sites/ZobodatAdapter.java`
- Modify: `RouteLifecycle.java` (ZOBODAT routes always enqueue `ROUTE_BACKFILL` on onboarding, also with an OpenAlex
  id), `LayerScheduler.java` (the HTML cron skips routes with adapter `zobodat`), the quiet-notice check (no
  `HTML_ADAPTER_QUIET` for `zobodat`), `docs/html-layer.md`
- Test: `ZobodatAdapterTest` (fake `SiteContext` serving B5 fixtures), `RouteLifecycleIT`, `LayerSchedulerIT`

**Interfaces:**
- Consumes: `ZobodatPages` (B5), `IdScheme.ZOBODAT` and `Entry.identifiers` (B4).
- Produces: adapter id `zobodat`, `defaultBase()` from `garrulus.zobodat.base-url`, config `series` (int, required);
  issues from the series page(s) (pages followed until a volume before `firstYear`), entries from the volume page(s);
  `Entry` with `articleUrl` = article page, `pdfUrl`, `identifiers` = [ZOBODAT id], `date` = year; entries before
  `firstYear` skipped. `issues`/`entries` throw `IllegalStateException` while the switch is off.

- [ ] **Step 1: Failing tests:** `issuesFromSeriesPage`, `issuesStopBeforeFirstYear`, `entriesCarryZobodatId`,
  `switchOffRefuses`; `RouteLifecycleIT.zobodatRouteBackfillsWithOpenAlexId`; `LayerSchedulerIT.htmlCronSkipsZobodat`.
- [ ] **Step 2: Run** `mvn -B -pl indexer -am verify -Dtest=ZobodatAdapterTest -Dit.test='RouteLifecycleIT,LayerSchedulerIT'` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `feat(zobodat): site adapter and route lifecycle`.

### Task B8: Sampling HTML routes, with PDF text

**Files:**
- Modify: `indexer/.../registry/sample/SampleFetcher.java` (route `HTML`: VERIFIED or ACTIVE HTML route, newest 5
  articles from `garrulus.first-year` on, no two-year window; text = abstract, else GROBID abstract of the PDF, else
  the first 3,000 characters of its body; PDF fetched transiently under the host cap), `RouteLifecycle`/`VerifyRouteHandler`
  (a candidate's ZOBODAT route may be verified), `docs/journal-registry.md`
- Test: `SampleFetcherTest`, `VerifyRouteHandlerIT`

**Interfaces:**
- Consumes: `SiteAdapters`, `GrobidPdfClient`, host cap (B3).
- Produces: `Sample.route` value `HTML`.

- [ ] **Step 1: Failing tests:** `htmlRouteSampleFromAdapter`, `pdfTextCutAt3000`, `grobidAbstractPreferred`,
  `oldIssuesStillSampledFrom2000`, `pendingRouteNotSampled`; `VerifyRouteHandlerIT.candidateZobodatRouteVerified`.
- [ ] **Step 2: Run** `mvn -B -pl indexer -am verify -Dtest=SampleFetcherTest -Dit.test=VerifyRouteHandlerIT` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `feat(sampling): sample HTML routes, PDF text cut to abstract length`.

### Task B9: Admin and public credit, ADR, docs

**Files:**
- Create: `docs/adr/0017-zobodat.md` (agreement, pace, storage, challenge exception, matching rule)
- Modify: `AdminSourceController.java` + `AdminJournalPage.tsx` (series id with link, volume years, `PUT
  /api/admin/sources/{id}/zobodat-series` `{seriesId, action: MOVE|DETACH, targetId?}`), `frontend/src/pages/AttributionsPage.tsx`
  (ZOBODAT credit), `README.md` (Protocols: ZOBODAT, pace, challenge), `ProtocolsPage.tsx`, `CLAUDE.md` (status:
  ZOBODAT built, switch off, waits for the written confirmation)
- Test: `AdminSourceControllerIT.moveZobodatSeries`, `AttributionsPage.test.tsx`, `ConfigurationDocTest`,
  `ProtocolsDocTest`

- [ ] **Step 1: Failing tests** as listed.
- [ ] **Step 2: Run** `mvn -B -pl web -am verify -Dit.test=AdminSourceControllerIT -Dtest='ConfigurationDocTest,ProtocolsDocTest'` and `cd frontend && npm test -- --run` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the same, then the full `mvn -B verify` → PASS.
- [ ] **Step 5: Commit** `docs(zobodat): ADR-0017, credit, admin series mapping`. Move both specs and this plan to
  `docs/archive/` in the same commit.

## Deploy notes (not tasks; each with Markus's go-ahead)

- Indexer first (V35, V36), then web. Apache vhost (deploy repo `garrulus/`): proxy `/collection/` to web for previews.
- VM env after ZOBODAT confirms in writing: `GARRULUS_ZOBODAT_ENABLED=true`, `garrulus.http.challenge-hosts=zobodat.at`,
  `garrulus.http.max-in-flight=zobodat.at=1`, `GARRULUS_CRAWL_HOST_DELAYS` gains `zobodat.at=1s`,
  `garrulus.content.pdf.host-daily-caps=zobodat.at=40000`; then the going-live steps of the ZOBODAT spec §9.
