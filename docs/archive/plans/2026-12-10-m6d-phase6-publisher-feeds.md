# M6d phase 6: publisher-wide feeds — implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A `FEED` route of scope `multi` (a publisher's feed of many journals) belongs to no journal; each item is
placed on its journal by ISSN or journal name and stored only when that journal is followed, and items of journals
Garrulus does not know become a discovery signal (origin `FEED`).

**Architecture:** `source_route.source_id` becomes nullable for `FEED` routes with `"scope":"multi"` (V17). `FeedLayer`
gains a placement step (`FeedPlacement`) for such routes and records unplaceable-but-named journals in a new
`layer_unmatched_title`. The scheduler polls ACTIVE source-less routes; the journal-bound route machinery (rollout,
backfill, onboarding, folds, coverage misses) skips them. A new discovery origin `FEED` offers the unknown journals (by
ISSN at once, by name through the Crossref title resolution Plazi already uses). Admins add publisher feeds on the
Routes tab or from a site lookup. One deviation from the spec's wording: an unknown journal's items go to
`layer_unmatched_title` also when they carry an ISSN (the spec named `layer_unmatched` for those, but that table is
keyed by DOI and read by BLR's discovery; feed items often have no DOI), so one table and one origin hold the signal.

**Tech Stack:** Java 25, Spring Boot 4.1, MyBatis, Flyway (Postgres 19), WireMock + Testcontainers ITs, React/Mantine +
vitest/msw.

**Spec:** `docs/archive/specs/2026-12-09-m6d-feeds-and-reach-design.md` (Goals 3; "Feed layer": Route config,
Item → work, Where a `multi` feed lives; Phasing 6). Built so far: ADR-0013 and its phase 2, 4 and 5 amendments.

## Global Constraints

- One migration `V17__publisher_feeds.sql`; never edit earlier ones. `web` validates the schema: deploy both apps.
- Route config `{"url": "<feed URL>", "scope": "journal"|"multi"}` (`scope` default `journal`).
- "source the route's journal (`journal` scope) or, for `multi`, by ISSN (`prism:issn/eIssn`) else by
  `JournalTitleKey` of the journal name. A `multi` item is stored only when that journal is harvestable (active,
  onboarded CORE/BROAD, not CEASED), as every layer does; an item of a known journal that is not followed is skipped
  (counted), and one of an unknown journal is counted in … a new `layer_unmatched_title` (name) as a discovery signal
  (origin `FEED`, like BLR's)."
- "a route whose `source_id` is null (`source_route.source_id` becomes nullable, with a check that only `FEED` routes
  with `scope` `multi` may have none). The scheduler polls such a route when it is ACTIVE; the coverage check counts its
  works under their journals; the admin Routes tab lists it as 'publisher feed'."
- Everything a journal-scope feed does per item holds for a placed `multi` item (skips, dates, DOIs, abstracts, page
  reads within `garrulus.feeds.page-requests-per-run`, the crawling policy, conditional GET).
- `web` makes no outbound request except `RouteConfigCheck`'s DNS check; the feed URL passes `RouteConfigCheck.urlProblem`.
- No ZOBODAT fetches (zobodat.at stays excluded). Fixtures synthetic or CC BY (Pensoft, MDPI).
- Commits: conventional style as in `git log`, never mentioning Claude, no trailers. `docs/merge-ranks.md` is unchanged
  (no rank changes); update it if that turns out wrong.

## Review Focus

1. An item whose ISSN belongs to a known journal that is not followed (CANDIDATE, EXCLUDED, CEASED, inactive) is never
   stored and never a discovery signal; it is counted as skipped. Test in Task 2.
2. A journal name in citation form ("Zootaxa 5612 (1): 1–20") places on Zootaxa; two followed journals with one title
   key make the item ambiguous: skipped, stored under neither. Tests in Task 2.
3. The same unknown-journal item seen on every 3-hourly poll counts once (one row per item). Test in Task 3.
4. A source-less route reaches every query and loop that reads routes (rollout, backfill, coverage, folds, the admin
   lists, `SEED_ROUTES`, `IDENTIFY_SOURCE`, the Europe PMC probe) without a NullPointerException and without being
   treated as a journal's route. Tests in Tasks 1 and 3.
5. A URL that is already a journal's `FEED` route cannot also be added as a publisher feed, and the reverse (409 with
   the existing route). Test in Task 5.

---

### Task 1: Schema V17 and source-less routes in store

**Files:**
- Create: `store/src/main/resources/db/migration/V17__publisher_feeds.sql`
- Modify: `store/.../route/SourceRoute.java` (`sourceId` → `@Nullable Long`), `SourceRouteMapper.java/.xml`,
  `store/.../route/AdminRouteRow.java` (source fields nullable), every caller in `indexer` and `web` that reads
  `SourceRoute.sourceId()` (compile errors guide; a caller that only handles journal routes takes
  `Objects.requireNonNull` only where a source-less route cannot reach it, else skips it)
- Create: `store/.../layer/UnmatchedTitle.java` (record), `store/.../layer/LayerUnmatchedTitleMapper.java/.xml`
- Test: `store/src/test/.../route/SourceRouteMapperIT.java`, `store/src/test/.../layer/LayerUnmatchedTitleMapperIT.java`

V17:
- `ALTER TABLE source_route ALTER COLUMN source_id DROP NOT NULL`; `CHECK (source_id IS NOT NULL OR (layer = 'FEED' AND
  config->>'scope' = 'multi'))` named `source_route_publisher_feed`; `CREATE UNIQUE INDEX source_route_publisher_url ON
  source_route ((config->>'url')) WHERE source_id IS NULL`.
- `source.origin` CHECK: the V1 list plus `'FEED'` (drop and re-add the constraint by its name in V1).
- `CREATE TABLE layer_unmatched_title (layer text NOT NULL, item_key text NOT NULL, title_key text NOT NULL, journal
  text NOT NULL, issn text, first_seen timestamptz NOT NULL DEFAULT now(), PRIMARY KEY (layer, item_key))` and an index
  on `(layer, title_key)`. One row per item (`item_key` = the item's DOI, else its normalised URL), so a feed polled
  every 3 hours counts each item once.

**Interfaces (produces):**
- `SourceRouteMapper.insertPublisherFeed(String config, String origin) -> long` (PENDING; returns the id),
  `findPublisherFeedByUrl(String url) -> @Nullable SourceRoute`, `findFeedByUrl(String url) -> List<SourceRoute>`
  (any `FEED` route whose `config->>'url'` equals it); `listByStatus` and the admin list (`AdminRouteRow`) include
  source-less routes (LEFT JOIN; `sourceTitle` etc. null).
- `record UnmatchedTitle(String titleKey, String journal, @Nullable String issn, int items, Instant lastSeen, String example)`.
- `LayerUnmatchedTitleMapper`: `int record(String layer, String itemKey, String titleKey, String journal, @Nullable String issn)`
  (`ON CONFLICT DO NOTHING`), `List<UnmatchedTitle> byJournal(String layer, Instant since)` (grouped by `title_key`:
  the most frequent `journal` spelling, the first non-null `issn`, `count(*)`, `max(first_seen)`, `min(item_key)`),
  `int purgeBefore(String layer, Instant before)`.

- [ ] **Step 1: failing ITs** — `publisherFeedHasNoSource` (insert, read back, `sourceId()` null, listed by
  `listByStatus("FEED","PENDING",…)` and the admin list with `sourceTitle` null), `sourceLessRouteOnlyForMultiFeeds`
  (inserting a source-less `OAI` route or a `FEED` without `"scope":"multi"` fails the CHECK), `samePublisherUrlTwiceRefused`,
  `unmatchedItemCountedOnce` (two `record` calls with one `item_key`: `byJournal` gives `items` 1),
  `unmatchedGroupedByTitleKey` (three items of two spellings, one with ISSN: one row, items 3, issn set, the more
  frequent spelling), `feedOriginAccepted` (a source with origin `FEED` inserts).
- [ ] **Step 2:** `$TMPDIR/m.sh -pl store -am verify -Dit.test='SourceRouteMapperIT,LayerUnmatchedTitleMapperIT' -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false` → FAIL.
- [ ] **Step 3:** migration, records, mappers; fix every caller of `SourceRoute.sourceId()` in `indexer` and `web` so
  the build compiles; no behaviour change for journal routes.
- [ ] **Step 4:** same command → PASS; `$TMPDIR/m.sh -pl web -am verify -Dit.test=SchemaCheckIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false` → PASS;
  `$TMPDIR/m.sh -pl indexer -am test` → PASS.
- [ ] **Step 5:** commit `feat(store): source-less publisher feed routes and unmatched feed journals (V17)`.

### Task 2: Placing an item on its journal

**Files:**
- Create: `indexer/.../layer/feed/FeedPlacement.java`
- Modify: `store/.../source/SourceMapper.java/.xml` only if a query is missing (ISSN lookups exist: `findByIssn`,
  `findByIssnL`; `listHarvestable`)
- Test: `indexer/src/test/.../layer/feed/FeedPlacementIT.java`

**Interfaces (produces):**
- `sealed interface Placement` with `record Placed(long sourceId)`, `record NotFollowed(long sourceId)`,
  `record Ambiguous(List<Long> sourceIds)`, `record Unknown(String titleKey, String journal, @Nullable String issn)`,
  `record Unplaceable()`.
- `FeedPlacement.forRun(SourceMapper sources) -> FeedPlacement` (loads the harvestable journals and their
  `JournalTitleKey`s once per feed page) and `Placement place(FeedItem item)`:
  1. each ISSN of the item (`issns()`, normalised with `Issn.normalise`): a source holding it (ISSN or ISSN-L) →
     `Placed` if harvestable, else `NotFollowed`; two different sources → `Ambiguous`;
  2. else the journal name (`journal()`): harvestable journals whose title key equals the name's, else those the name
     cites (`FeedCheck.citesJournal`); one → `Placed`, several → `Ambiguous`;
  3. else a name with a title key → `Unknown(titleKey, name, first ISSN or null)`; an item with an ISSN no source holds
     is `Unknown` too (title key of its name, else the ISSN itself as key);
  4. neither ISSN nor name → `Unplaceable`.
- Title keys only against harvestable journals (a name of a known but unfollowed journal without an ISSN is `Unknown`;
  the registry folds the offer into that journal by ISSN after Crossref resolves it).

- [ ] **Step 1: failing tests** — `issnPlacesOnFollowedJournal`, `issnOfUnfollowedJournalIsNotFollowed` (CANDIDATE,
  EXCLUDED, CEASED, inactive: each `NotFollowed`), `issnLOfFollowedJournalPlaces`, `nameInCitationFormPlaces`
  ("Zootaxa 5612 (1): 1–20" → Zootaxa), `nameOfTwoFollowedJournalsIsAmbiguous`, `unknownIssnAndNameIsUnknown`,
  `itemWithNeitherIsUnplaceable`, `issnWinsOverName` (ISSN of journal A, name of journal B → A).
- [ ] **Step 2:** `$TMPDIR/m.sh -pl indexer -am verify -Dit.test=FeedPlacementIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false` → FAIL.
- [ ] **Step 3:** implement.
- [ ] **Step 4:** same → PASS.
- [ ] **Step 5:** commit `feat(indexer): a publisher feed's item finds its journal by ISSN or name`.

### Task 3: Harvesting a publisher feed

**Files:**
- Modify: `indexer/.../layer/feed/FeedLayer.java` (a source-less route: place each item; `Placed` → the item is handled
  as a journal-scope item of that journal (skips, page reads within the run's budget, `LayerWorks.find` with that
  source, the DOI-holder rule per journal); `NotFollowed`, `Ambiguous`, `Unplaceable` → skipped (counted);
  `Unknown` → `LayerUnmatchedTitleMapper.record("FEED", itemKey, …)` and skipped),
  `indexer/.../layer/LayerScheduler.java` (`routeJobs`: an ACTIVE source-less route is polled; payload `sourceIds`
  empty), `indexer/.../route/RouteLifecycle.java` (last page of a source-less route: `markOk` only, never onboarding or
  backfill), `RouteRolloutScheduler`, `RouteBackfill`, `SeedRoutesHandler`, the coverage check, `SourceFold` (route moves),
  `IdentifySourceHandler`, `ProbeEuropePmcHandler`: skip source-less routes where they read routes of all journals
- Test: `indexer/src/test/.../layer/feed/FeedLayerIT.java` (new cases; a synthetic fixture
  `src/test/resources/feed/publisher-rss2.xml`: 6 items of 4 journals with `prism:issn`/`prism:publicationName`, one
  without either), `LayerSchedulerTest.java`, `CoverageCheckHandlerIT.java` (or the existing coverage IT)

- [ ] **Step 1: failing tests** — `publisherFeedStoresOnlyFollowedJournalsItems` (2 followed journals get their works
  with `source_id` set and a `FEED` sighting; the unfollowed journal's item and the unplaceable item are not stored;
  the run's skipped count is 3 or as many as the fixture makes), `unknownJournalItemsRecordedOnce` (two polls of the
  feed, the second a 200 with the same items: `layer_unmatched_title` has one row per unknown item),
  `publisherFeedPageReadsUseTheRunsBudget`, `publisherFeedRunMarksTheRouteOkOnly` (route `last_ok` set; no
  `ONBOARD_SOURCE`, no `ROUTE_BACKFILL`, no source onboarded), `schedulerPollsActivePublisherFeed`,
  `rolloutAndBackfillIgnorePublisherFeeds`, `coverageCountsPublisherFeedWorksUnderTheirJournals` (a `FEED` sighting of a
  placed work counts as the journal's `FEED` yield; the journal is no miss candidate for `FEED` without its own route).
- [ ] **Step 2:** `$TMPDIR/m.sh -pl indexer -am verify -Dit.test='FeedLayerIT,CoverageCheckHandlerIT' -Dtest=LayerSchedulerTest -Dsurefire.failIfNoSpecifiedTests=false` → FAIL.
- [ ] **Step 3:** implement.
- [ ] **Step 4:** same → PASS; `$TMPDIR/m.sh -pl indexer -am verify` (whole indexer) → PASS.
- [ ] **Step 5:** commit `feat(indexer): publisher feeds place every item on its journal`.

### Task 4: Verifying a publisher feed

**Files:**
- Modify: `indexer/.../route/VerifyRouteHandler.java` (`FEED` with `"scope":"multi"` and no source)
- Test: `indexer/src/test/.../route/VerifyRouteHandlerIT.java`

Rule: the URL parses as a feed with at least one item (as now); of the first 20 items at least one is `Placed`
(`FeedPlacement`) → pass, the route ACTIVE at once (a publisher feed has no journal to onboard and no history);
else BROKEN "no item belongs to a followed journal". `FeedCheck.multiJournal` is not required (a publisher feed may
hold one followed journal today). A `multi` config on a route that has a source fails "a publisher feed belongs to no
journal". A crawl refusal or `search=no` as for any feed.

- [ ] **Step 1: failing tests** — `publisherFeedWithAFollowedJournalsItemIsActive`, `publisherFeedOfUnfollowedJournalsIsBroken`,
  `multiScopeOnAJournalsRouteIsBroken`, `publisherFeedRobotsDisallowIsBroken`.
- [ ] **Step 2–4:** `$TMPDIR/m.sh -pl indexer -am verify -Dit.test=VerifyRouteHandlerIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false` FAIL → implement → PASS.
- [ ] **Step 5:** commit `feat(indexer): a publisher feed is verified by its items' journals`.

### Task 5: Discovery from publisher feeds

**Files:**
- Create: `indexer/.../registry/discovery/FeedDiscovery.java` (`DiscoverySource`, `ORIGIN = "FEED"`)
- Modify: `DiscoveryScheduler.java` (`ORIGINS` + `FEED`), `indexer/src/main/resources/application.yml`
  (`garrulus.discovery.feed.enabled: true`, `garrulus.discovery.feed.min-items: 2`)
- Test: `indexer/src/test/.../registry/discovery/FeedDiscoveryIT.java`, `DiscoverySchedulerTest.java`

Phase 1 (`{}`): `byJournal("FEED", now − 12 months)`, groups with `items >= min-items`: a group with an ISSN is offered at
once (`Candidate` origin `FEED`, signal key `""`, the ISSN, title = the journal name, detail `{"items","lastSeen","example"}`,
at `BACKFILL` like the other origins); a group without one is upserted into `discovery_title` (origin `FEED`, its title
key, name, `refs` = items, detail as above) and phase 2 resolves it through `TitleDiscovery` (Crossref, as Plazi).
Rows of `discovery_title` origin `FEED` no longer in the groups are deleted (as Plazi's `deleteExcept`);
`layer_unmatched_title` rows older than 13 months are purged.

- [ ] **Step 1: failing tests** — `issnGroupOfferedAtOnce` (a new CANDIDATE of origin `FEED` with the signal),
  `titleGroupGoesToCrossrefResolution` (a `discovery_title` row and a phase-2 continuation; with a WireMock Crossref
  `/journals?query=` answer whose title key matches, phase 2 offers it), `singleItemIsNoSignal`,
  `knownFollowedJournalOnlyGetsTheSignal` (an ISSN group of a journal added since gets only a signal),
  `oldRowsPurged`, `schedulerEnqueuesFeedOrigin`.
- [ ] **Step 2–4:** `$TMPDIR/m.sh -pl indexer -am verify -Dit.test=FeedDiscoveryIT -Dtest=DiscoverySchedulerTest -Dsurefire.failIfNoSpecifiedTests=false` FAIL → implement → PASS.
- [ ] **Step 5:** commit `feat(indexer): journals seen only in publisher feeds become candidates`.

### Task 6: Publisher feeds on the admin pages

**Files:**
- Modify: `web/.../api/RouteConfigCheck.java` (`scope` `multi` allowed for `FEED`; the "come later" message goes),
  `web/.../api/AdminRouteController.java`: `POST /api/admin/routes` `{"layer":"FEED","config":{"url","scope":"multi"}}`
  (202 `{"id"}`, PENDING, origin ADMIN, `VERIFY_ROUTE` queued at LIVE with key `verify-route:<id>`; 400 for another
  layer or scope; 409 `{"routeId","sourceId","sourceTitle"}` when any `FEED` route has that URL),
  `PATCH /api/admin/routes/{routeId}` and `POST /api/admin/routes/{routeId}/verify` (any route, also source-less);
  `POST /api/admin/sources/{id}/routes` with `"scope":"multi"` → 400 "a publisher feed belongs to no journal: add it on
  the Routes tab"; a journal's `FEED` route with a URL a publisher feed has → 409; `RouteListView.sourceId` and its
  source fields nullable
- Modify: `frontend/src/api.ts`, `frontend/src/pages/admin/AdminRoutesPage.tsx` ("Add a publisher feed" form: URL;
  a source-less row shows "publisher feed" in the journal column; Pause/Activate/Verify through the new endpoints),
  `RouteActions.tsx` (route ids without a journal), `AdminLookupPage.tsx` (a `multiJournal` feed gets "Add as publisher
  feed")
- Test: `web/src/test/.../api/AdminRouteControllerIT.java`, `RouteConfigCheckTest.java`,
  `frontend/src/pages/admin/AdminRoutesPage.test.tsx`, `AdminLookupPage.test.tsx`

- [ ] **Step 1: failing tests** — `addPublisherFeedQueuesVerify`, `publisherFeedUrlOfAJournalRouteIs409`,
  `journalRouteUrlOfAPublisherFeedIs409`, `multiScopeOnJournalRoutesIs400`, `publisherFeedListedWithoutJournal`,
  `patchAndVerifyPublisherFeed`; frontend `addsAPublisherFeed` (POST body asserted), `showsPublisherFeedRow`,
  `lookupOffersAddAsPublisherFeed`.
- [ ] **Step 2–4:** `$TMPDIR/m.sh -pl web -am verify -Dtest=RouteConfigCheckTest -Dit.test=AdminRouteControllerIT -Dsurefire.failIfNoSpecifiedTests=false`,
  `cd frontend && npm test -- AdminRoutesPage AdminLookupPage` FAIL → implement → PASS.
- [ ] **Step 5:** commit `feat: publisher feeds on the admin Routes tab and from a site lookup`.

### Task 7: Docs and the full build

**Files:**
- Modify: `docs/adr/0013-feeds-and-crawling-policy.md` (amendment "Phase 6": source-less routes and their CHECK,
  placement rules, what is skipped and counted, `layer_unmatched_title`, the `FEED` discovery origin, verification,
  the admin endpoints), `CLAUDE.md` (feed layer: `scope` `multi`; route endpoints; discovery origin `FEED` with its
  switches; `DiscoveryScheduler` origins list), `docs/archive/dev-checks/m6d-dev-check.md` (section "Phase 6": local run; garrulus.app
  steps with Markus's go-ahead: add a publisher feed found by a site lookup, `VERIFY_ROUTE`, a week later the
  `layer_unmatched_title` groups and the `FEED` candidates), the spec's status line (phase 6 built)

- [ ] **Step 1:** write the docs.
- [ ] **Step 2:** full build `$TMPDIR/m.sh verify -Dfailsafe.runOrder=alphabetical`; `cd frontend && npm test && npm run build` → green.
- [ ] **Step 3:** commit `docs: M6d phase 6 in ADR-0013, CLAUDE.md and the dev check`.

## Verification (end to end)

1. Full build and frontend green.
2. Locally (indexer 18081, web 18080, harvest switch off), with Markus's go-ahead for a live feed: a site lookup of a
   publisher's all-journals feed shows "publisher feed" and "Add as publisher feed"; the route verifies ACTIVE; a
   by-hand `HARVEST_FEED` stores items of followed journals only and fills `layer_unmatched_title`; `DISCOVER_SOURCES
   {"origin":"FEED"}` offers the unknown journals with two or more items.
3. After deploy (Markus): the phase 6 dev-check list.
