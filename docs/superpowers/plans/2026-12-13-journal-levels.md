# Journal levels Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Separate following a journal (`FOLLOWED` / `CANDIDATE` / `EXCLUDED`, the only harvest switch) from
describing it (a measured level `TAXONOMIC` / `SPECIES` / `BROAD`, pinnable by an admin), and replace `journalType`,
the public `tier` filter and every old proposal with the level.

**Architecture:** Three migrations: V26 folds `CORE`/`BROAD` into `FOLLOWED`, V27 adds the level columns, V28 drops
`journal_type`, `name_density`, `act_rate`. The indexer is the only writer of measured levels: `CATEGORISE_SOURCES`
from indexed works (title and abstract only), `SAMPLE_SOURCE` from samples. `web` reads them: a repeatable public
`level` filter and facet, admin proposals computed in SQL from `source.level`, a pin through the admin PATCH.

**Tech Stack:** Java 25, Spring Boot 4.1, MyBatis, Flyway (Postgres 19), Testcontainers ITs; React/Mantine with
vitest and msw.

**Spec:** `docs/superpowers/specs/2026-12-13-journal-levels-design.md` (approved 2026-12-13).

## Global Constraints

- Levels, checked top down: `TAXONOMIC` acts in >= 0.05 of works; `SPECIES` >= 1.0 species-level names per work;
  `BROAD` >= 0.2; else `NONE`. Not measured: level unchanged; never measured: null.
- Species-level names: `name_string.kind` in `BINOMIAL`, `TRINOMIAL`, `ABBREVIATED` (the `NameKind` names), outside
  the references, in the title or abstract; distinct per work (by name string in the index, by name text in a sample).
- Acts: a work counts when a mention with an act type stands in a `TITLE` or `ABSTRACT` block (not `work.has_acts`).
- Index basis: `FOLLOWED` journals, indexed works (`state IN ('INDEXED','NOTIFIED')`) with `year >= this year - 2`, at
  least 20. Sample basis: candidates always, followed journals with fewer than 20; newest sample of at least 5 articles.
- Properties (indexer, `@ConfigurationProperties("garrulus.levels")`): `taxonomic-act-share` 0.05, `species-names`
  1.0, `broad-names` 0.2, `min-works` 20, `min-articles` 5; env `GARRULUS_LEVELS_*`.
- A pinned level (`level_set_by = 'ADMIN'`) is never overwritten; the figures are still written.
- Proposals (admin only, never applied): candidate with level TAXONOMIC/SPECIES/BROAD → `FOLLOW`; candidate `NONE` →
  `EXCLUDE`; followed `NONE` → `UNFOLLOW`.
- Public `level` filter: exact levels, repeated values OR'ed, `none` = level `NONE` or null, facet counts those as `''`.
  No public `tier` or `journalType` parameter anywhere. No backward compatibility (site not advertised).
- Labels shown to people: "Taxonomic", "Species", "Broad"; follow states "Followed", "Candidate", "Excluded".
- Migrations V26, V27 and V28; never edit V1 or older migrations. `web` validates the schema.
- Commit on `main`, stage only the task's files; conventional messages as in `git log`; never mention Claude, no
  trailers. Never commit `eval/reports/OVERLAP/`, `frontend/vite.*.config.ts`, `.playwright-mcp`.
- ITs in the sandbox: prefix Maven with `JAVA_TOOL_OPTIONS="-Djava.io.tmpdir=$TMPDIR"`; add `-o` when offline. One IT:
  `mvn -B -pl <module> -am verify -Dit.test=<Class> -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false`.

## Review Focus

1. A pinned journal measured again keeps its level while its figures and `level_measured_at` change (Task 2:
   `pinnedLevelKeepsLevelButGetsFigures`).
2. A followed journal at exactly 20 indexed works is measured by the index, at 19 by its sample (Task 2:
   `twentyWorksIsIndexNineteenIsSample`).
3. A sample of fewer than 5 articles never clears or changes a level (Task 2: `smallSampleLeavesLevel`).
4. Works of a journal without a level stay listed with no `level` filter, and `level=none` finds them (Task 3:
   `unmeasuredJournalsWorksListedAndFoundByNone`).
5. An unknown value (`level=CORE`, admin `tier=CORE`, bulk tier `BROAD`) is a 400, not silently ignored (Task 3:
   `unknownLevelIs400`; Task 4: `oldTierValuesAre400`).

---

### Task 1: Follow state FOLLOWED

`CORE` and `BROAD` become one value everywhere; the public `tier` filter goes (all public journals are followed).

**Files:**
- Create: `store/src/main/resources/db/migration/V26__followed_tier.sql`
- Modify (replace `CORE`/`BROAD` tests by `FOLLOWED`): the store mappers `source/SourceMapper.xml|java`,
  `registry/SourceSampleMapper.xml|java`, `registry/RegistrationMapper.xml`, `route/SourceRouteMapper.xml`,
  `layer/LayerHealthMapper.xml`, `feed/FeedDiscoveryMapper.xml`, `source/AdminSourceFlags.java`; indexer
  `source/AddSourceHandler`, `SourceSeeder`, `OnboardSourceHandler`, `lookup/DiscoverFeedsHandler`,
  `route/VerifyRouteHandler`, `route/RouteLifecycle`, `content/ResolveContentHandler`, `content/route/OpenAlexTeiRoute`,
  `stats/SourceCategoriser`, `registry/sample/SampleSourceHandler`, `registry/RegistrationIdentifier`; web
  `api/AdminSourceController`, `AdminSourceViews`, `api/public_/SourceController`, `WorkController`,
  `PagePreviewController`, `feed/FeedController`, `registry/RegistrationController`, `me/SubscriptionController`,
  `static/api/openapi.yaml`; indexer `hits/HitMatcher`; store `search/WorkFilter.java`, `search/SearchMapper.xml`;
  frontend `api.ts`, `pages/admin/AdminJournalsPage.tsx`, `AdminJournalPage.tsx`, `MergeDialog.tsx`,
  `SuccessorDialog.tsx`, `pages/SourcePage.tsx`, `JournalsPage.tsx`, `components/FilterSidebar.tsx`,
  `FollowButton.tsx`, `RegisterJournalDialog.tsx`, `RegisteredJournals.tsx`; every test that names the old tiers
  (about 85 files: `grep -rlE "CORE|BROAD"` in the test trees and `frontend/src`).

V26: drop `source_tier_check`, `UPDATE source SET tier = 'FOLLOWED' WHERE tier IN ('CORE','BROAD')`, add
`CHECK (tier IN ('FOLLOWED','CANDIDATE','EXCLUDED'))`; the same rewrite for
`source_registration.tier_at_identification`; `UPDATE subscription SET filters = filters - 'tier'`.

Decisions:
- Seeding: a journal passing today's CORE or BROAD topic rule is `FOLLOWED` (`garrulus.seed.*` unchanged); the log
  line counts followed and candidates.
- `OpenAlexTeiRoute` for now: followed and `journal_type = 'TAXONOMIC'` (Task 3 moves it to the level).
- `SourceCategoriser`: `taxonomic = actRate >= TAXONOMIC_ACT_RATE` (the tier no longer implies it; removed in Task 2).
- Admin proposals until Task 4: drop `PROMOTE`/`DEMOTE`; a candidate's sample rule answers `FOLLOW` where it answered
  `CORE` or `BROAD`, `EXCLUDE` as before. `proposal` filter values become `FOLLOW`, `EXCLUDE` (and true/false).
- Admin endpoints accept tier `FOLLOWED`, `CANDIDATE`, `EXCLUDED` (PATCH, add forms, bulk tier, list filter); anything
  else is 400.
- Public: `tier` parameter removed from `/api/works`, `/api/sources`, the feeds and follow filters (`SubscriptionController`
  key set, `HitMatcher`, `WorkFilter.tier`, `SearchMapper` filter and facet); source items keep `tier` until Task 3.
- Frontend: admin selects and buttons "Followed / Candidate / Excluded" ("Make core", "Make broad" → "Follow"); the
  public Journals page loses its tier control; the follow dialog has no tier option.

- [ ] **Step 1: Failing tests** (store `SourceMapperIT`, indexer `SourceSeederTest`, web `AdminSourceControllerIT`,
  `RegistrationControllerIT` or the registration mail IT, frontend `AdminJournalsPage.test.tsx`):
  `coreTierRefused` (the CHECK refuses `tier = 'CORE'`),
  `seedingFollowsCoreAndBroadJournals` (`tierFor(...)` gives `FOLLOWED` for both rules, `CANDIDATE` below),
  `patchTierFollowed` (200, onboarding queued), `oldTierValuesAre400` (PATCH `{"tier":"CORE"}` → 400, bulk tier
  `"BROAD"` → 400, `GET /api/admin/sources?tier=CORE` → 400), `registrationAcceptedWhenCandidateFollowed` (mail state
  ACCEPTED after the candidate becomes `FOLLOWED`), frontend `followsTickedRows` (PATCH body `{"tier":"FOLLOWED"}`).
- [ ] **Step 2:** run them → FAIL.
- [ ] **Step 3:** migration and the replacements above.
- [ ] **Step 4:** `mvn -B verify` (whole build) and `cd frontend && npm test && npm run build` → PASS. Then
  `grep -rnE "'CORE'|\"CORE\"|'BROAD'|\"BROAD\"" indexer/src web/src store/src/main frontend/src` shows only
  `TaxGroup`/vocabulary uses unrelated to tiers.
- [ ] **Step 5:** commit `feat: one follow state FOLLOWED in place of CORE and BROAD`.

### Task 2: Measuring the level

**Files:**
- Create: `store/src/main/resources/db/migration/V27__journal_levels.sql`,
  `indexer/src/main/java/org/catalogueoflife/garrulus/indexer/stats/LevelProperties.java`,
  `store/src/main/java/org/catalogueoflife/garrulus/store/source/LevelBase.java`
- Modify: `store/.../source/SourceMapper.java|xml`, `store/.../registry/SourceSample.java`,
  `SourceSampleMapper.java|xml`, `indexer/.../stats/SourceCategoriser.java`,
  `indexer/.../registry/sample/SampleSourceHandler.java`, `SampleScheduler.java`, `SampleFollowedHandler.java`,
  `indexer/src/main/resources/application.yml`, `README.md` (Configuration table)
- Test: `store/src/test/.../source/SourceMapperIT.java`, `indexer/src/test/.../stats/SourceCategoriserIT.java`
  (existing or new), `indexer/src/test/.../registry/sample/SampleSourceHandlerIT.java` (existing),
  `LevelPropertiesTest.java`, `store/src/test/.../registry/SourceSampleMapperIT.java`

V27 adds to `source`: `level text CHECK (level IN ('TAXONOMIC','SPECIES','BROAD','NONE'))`, `level_set_by text NOT
NULL DEFAULT 'MEASURED' CHECK (level_set_by IN ('MEASURED','ADMIN'))`, `level_measured_at timestamptz`,
`species_per_work real`, `act_share real`, `level_works integer`, `level_basis text CHECK (level_basis IN
('INDEX','SAMPLE'))`; to `source_sample`: `species_per_article real`. (The old columns are dropped in Task 3.)

**Interfaces (produces):**
- `record LevelProperties(float taxonomicActShare, float speciesNames, float broadNames, int minWorks, int minArticles)`
  with `String level(double speciesPerWork, double actShare)` → `TAXONOMIC|SPECIES|BROAD|NONE`; bound like
  `SeedProperties`.
- `record LevelBase(long sourceId, int works, double speciesPerWork, double actShare)`.
- `SourceMapper.levelBase(int fromYear, int minWorks) -> List<LevelBase>` (FOLLOWED sources only; species and acts as
  in the Global Constraints; acts via `EXISTS (SELECT 1 FROM mention m WHERE m.work_id = w.id AND m.act_type IS NOT
  NULL AND m.block_type IN ('TITLE','ABSTRACT'))`).
- `SourceMapper.writeLevel(long id, String level, float speciesPerWork, float actShare, int works, String basis) -> int`:
  writes the figures, basis and `level_measured_at = now()` always, `level` only `WHERE level_set_by = 'MEASURED'`
  (`CASE`).
- `SourceMapper.countRecentIndexed(long sourceId, int fromYear) -> int`.
- `SourceMapper.updateCategorisation(long id, String[] taxgroups, String taxgroupSharesJson, String[] codes)` (density,
  act rate and journal type no longer written).
- `SourceSample` gains `@Nullable Float speciesPerArticle` (insert and result map).
- `SourceSampleMapper.dueForSampling(Instant sampledBefore, int fromYear, int minWorks, int limit)`: candidates and
  FOLLOWED sources with fewer than `minWorks` recent indexed works, active and not ceased, none queued or running;
  "due" = no sample after `sampledBefore` **or newest sample with `species_per_article` null**; order registered
  candidates, then followed, then never sampled, then score. `candidateRows` (rescoring) stays candidates only.

Decisions:
- `SourceCategoriser` writes, after the focus, `writeLevel(..., "INDEX")` for every `levelBase` row; `MIN_WORKS` and
  `TAXONOMIC_ACT_RATE` go (`LevelProperties.minWorks()`).
- `SampleSourceHandler` counts `speciesPerArticle` (distinct species-kind names per article, mean) beside
  `namesPerArticle`; after storing a sample of at least `minArticles` it writes `writeLevel(..., "SAMPLE")` for a
  candidate, or a followed journal with `countRecentIndexed < minWorks`. Its "sampled within 365 days" skip treats a
  newest sample without `species_per_article` as absent.
- `SAMPLE_FOLLOWED` gains `"tier":"FOLLOWED"|"CANDIDATE"` (default FOLLOWED) and uses the same "due" rule, so after
  the deploy one run each re-samples the journals lacking species counts (with Markus's go-ahead).
- Excluded and ceased journals are never sampled or measured (as today).

- [ ] **Step 1: Failing tests:**
  - `LevelPropertiesTest`: `level(0.4, 0.05)` = TAXONOMIC; `level(1.0, 0.049)` = SPECIES; `level(0.2, 0)` = BROAD;
    `level(0.19, 0)` = NONE.
  - `SourceCategoriserIT` `measuresFollowedJournalFromTitleAndAbstract`: 20 indexed works, 10 with one binomial in the
    abstract, 30 binomials only in body text, one uninomial in each title, one act in an abstract → species 0.5, acts
    0.05 → level TAXONOMIC, basis INDEX, works 20.
  - `twentyWorksIsIndexNineteenIsSample`: 19 works → no index level; the handler of a sample of 10 articles writes
    basis SAMPLE.
  - `pinnedLevelKeepsLevelButGetsFigures`: level SPECIES pinned (`level_set_by` ADMIN), measurement NONE → level SPECIES,
    `species_per_work` and `level_measured_at` updated.
  - `smallSampleLeavesLevel`: level BROAD, sample of 4 articles → level BROAD, figures unchanged.
  - `SourceSampleMapperIT` `dueIncludesSmallFollowedAndSamplesWithoutSpecies`: order registered candidate, followed
    with 3 works, never-sampled candidate; a candidate with a 10-day-old sample lacking `species_per_article` is due;
    a followed journal with 25 recent works is not.
- [ ] **Step 2:** run the store and indexer ITs and the unit test → FAIL.
- [ ] **Step 3:** implement; add `garrulus.levels.*` with env placeholders to the indexer `application.yml` and the
  README Configuration table (`ConfigurationDocTest`).
- [ ] **Step 4:** `mvn -B -pl store,indexer -am verify` → PASS (includes `ConfigurationDocTest`).
- [ ] **Step 5:** commit `feat(indexer): journal levels measured from indexed works and samples`.

### Task 3: The level in the public API, feeds and follows

**Files:**
- Create: `store/src/main/resources/db/migration/V28__drop_journal_type.sql`
- Modify: `store/.../source/Source.java` and its result maps, `SourceMapper.xml` (`listPublic`, `countPublic`),
  `store/.../search/WorkFilter.java`, `SearchMapper.xml|java`, `indexer/.../hits/HitMatcher.java`,
  `indexer/.../content/route/OpenAlexTeiRoute.java`, `indexer/.../stats/SourceCategoriser.java` (journal type gone),
  web `api/public_/WorkController.java`, `SourceController.java`, `dto/SourceItem.java`, `dto/SourceDetail.java`,
  `feed/FeedController.java`, `me/SubscriptionController.java`, `static/api/openapi.yaml`
- Test: `web/src/test/.../api/public_/WorkControllerIT.java`, `SourceControllerIT.java`, `FeedControllerIT.java`,
  `SubscriptionControllerIT.java`, `indexer/src/test/.../hits/HitMatcherIT.java`, `OpenAlexTeiRouteTest.java`

V28: drop `source.journal_type`, `name_density`, `act_rate`; `UPDATE subscription SET filters = filters - 'journalType'`.

**Interfaces (produces):**
- `Source`: slot `journalType` → `level`, `nameDensity` → `speciesPerWork`, `actRate` → `actShare` (same positions,
  so the 29/30-argument constructors keep compiling); appended after `homepage`: `String levelSetBy, String levelBasis,
  Integer levelWorks, Instant levelMeasuredAt` (convenience constructors pass `"MEASURED", null, null, null`). Seed and
  manual inserts never write `level`.
- `WorkFilter`: `journalType` → `List<String> level` (builder `level(List<String>)`); SQL: `(s.level IN (...) OR
  (<none given> AND (s.level IS NULL OR s.level = 'NONE')))`; facet `level`: `coalesce(nullif(s.level,'NONE'),'')`.
- `/api/works` and `/api/sources`: repeatable `level` (`TAXONOMIC`, `SPECIES`, `BROAD`, `none`, any case), else 400;
  facet name `level`. `SourceItem`/`SourceDetail`: `level` (null for `NONE` or unmeasured) in place of `tier` and
  `journalType`.
- Feeds: `/feeds/...atom?level=` like `/api/works`. Follow filters: key `level`, one value; `HitMatcher` builds
  `level(List.of(v))`.
- `OpenAlexTeiRoute`: paid TEI only for `"TAXONOMIC".equals(source.level())`.

- [ ] **Step 1: Failing tests:** `filtersWorksByExactLevel` (TAXONOMIC, SPECIES, BROAD journals with one work each:
  `level=SPECIES` → only the SPECIES work; `level=TAXONOMIC&level=SPECIES` → two; facet counts 1/1/1),
  `unmeasuredJournalsWorksListedAndFoundByNone` (a journal with level null and one with NONE: no filter lists both
  works, `level=none` → those two, facet `''` = 2), `unknownLevelIs400` (`level=CORE`, `level=GENERAL` → 400),
  `sourceItemCarriesLevel` (`/api/sources/{id}` has `level`, no `tier`, no `journalType`), `feedFiltersByLevel`,
  `followWithLevelFilterGetsOnlyThatLevel` (HitMatcher), `teiOnlyForTaxonomic` (SPECIES journal → route skipped),
  `OpenApiCoverageTest` still green.
- [ ] **Step 2:** run → FAIL.
- [ ] **Step 3:** implement; update `openapi.yaml` (parameter, facet, schema fields).
- [ ] **Step 4:** `mvn -B verify` → PASS (the frontend is fixed in Task 5; `npm test` may fail on `journalType` until
  then: run only the Java build here).
- [ ] **Step 5:** commit `feat: public level filter and facet in place of journal type`.

### Task 4: Admin proposals, pin and calibration

**Files:**
- Modify: `store/.../source/SourceMapper.xml|java` (`proposalExpr`, admin list `level` filter), delete
  `store/.../source/ProposalThresholds.java`, `store/.../source/AdminSourceQuery.java` (+ `level`),
  `store/.../registry/SourceSampleMapper.xml|java` (`stats`), web `api/AdminSourceController.java`,
  `AdminSourceViews.java`, `web/src/main/resources/application.yml` if it names `candidate-*`; frontend `api.ts`,
  `pages/admin/AdminJournalsPage.tsx`, `AdminJournalPage.tsx`
- Test: `store/src/test/.../source/SourceMapperIT.java`, `web/src/test/.../api/AdminSourceControllerIT.java`,
  `frontend/src/pages/admin/AdminJournalsPage.test.tsx`, `AdminJournalPage.test.tsx`

**Interfaces (produces):**
- `proposalExpr` exactly the Global Constraints' three rules; `adminFlags`/`adminList`/`adminCount` lose the
  thresholds parameter; `proposal` filter values `FOLLOW`, `EXCLUDE`, `UNFOLLOW` (any case) or true/false/1/0/yes/no/
  on/off, else 400.
- Admin list `level` filter: `TAXONOMIC`, `SPECIES`, `BROAD`, `NONE`, `UNMEASURED` (null), else 400; also accepted by
  `bulk-tier`'s filter map.
- PATCH `/api/admin/sources/{id}`: `level` (`TAXONOMIC|SPECIES|BROAD|NONE`) pins it (`level_set_by` ADMIN);
  `releaseLevel: true` sets `level_set_by` MEASURED (the level stays until the next measurement); both at once → 400.
- Views (list item and detail): `level`, `levelSetBy`, `levelBasis`, `levelWorks`, `speciesPerWork`, `actShare`,
  `levelMeasuredAt`; `nameDensity`/`actRate` gone; the sample carries `speciesPerArticle`.
- `GET /api/admin/sources/sample-stats`: rows for `FOLLOWED` and `CANDIDATE`: `journals`, `sampled` (newest sample with
  `species_per_article` and at least `garrulus.levels.min-articles` articles, `@Value` default 5), `p10`…`p90` of
  `species_per_article`, and `levels` `{TAXONOMIC, SPECIES, BROAD, NONE, UNMEASURED}` counts; no thresholds.
- Frontend: Journals page filters "Level" and "Proposal" (Follow, Exclude, Unfollow); row shows level with its figures
  ("Species · 1.4 species/work · acts 2% · index, 120 works") and the proposal; bulk buttons Follow / Make candidate /
  Exclude (ticked rows and whole filter, as now); calibration table per follow state. Journal page: level line with
  figures, basis and date, a "Pinned" badge, "Pin level" (select of the four) and "Release pin".

- [ ] **Step 1: Failing tests:** `SourceMapperIT` `proposalsFromLevel` (candidate SPECIES → FOLLOW, candidate NONE →
  EXCLUDE, candidate null → none, followed NONE → UNFOLLOW, followed BROAD → none, excluded NONE → none);
  `AdminSourceControllerIT` `pinAndReleaseLevel` (PATCH level SPECIES → detail `level` SPECIES, `levelSetBy` ADMIN;
  release → MEASURED, level unchanged), `pinAndReleaseTogetherIs400`, `levelFilter` (`level=UNMEASURED`),
  `sampleStatsByLevel`, `bulkTierByLevelFilter` (filter `{"level":"NONE","tier":"FOLLOWED"}` → set CANDIDATE);
  frontend `filtersByUnfollowProposal`, `pinsLevel` (PATCH body `{"level":"TAXONOMIC"}`).
- [ ] **Step 2:** run → FAIL.
- [ ] **Step 3:** implement; remove the `candidate-*` `@Value`s.
- [ ] **Step 4:** `mvn -B -pl store,web -am verify` and `cd frontend && npm test -- admin` → PASS.
- [ ] **Step 5:** commit `feat(admin): proposals from the level, pinning, calibration by level`.

### Task 5: The level on the public pages

**Files:**
- Modify: `frontend/src/api.ts`, `components/FilterSidebar.tsx`, `FollowButton.tsx`, `pages/SearchPage.tsx`,
  `JournalsPage.tsx`, `SourcePage.tsx`, `AboutPage.tsx`, `ui/` label helper if one maps tier/journal type
- Test: the matching `*.test.tsx`

Decisions: sidebar group "Journal level" with three checkboxes (repeatable `level`, URL `?level=…&level=…`) and their
facet counts; journals without a level are not offered as a choice. Follow dialog: "Journal level" select (Any,
Taxonomic, Species, Broad). Journals page: segmented "All / Taxonomic / Species / Broad". Journal page: "Level"
in its categorisation list. About page, one paragraph headed "Journal levels": Taxonomic — publishes nomenclatural
acts (new names, combinations) in at least 5% of its papers; Species — names on average at least one species per
paper; Broad — names a species in at least one paper in five; measured nightly from titles and abstracts of the last
three years.

- [ ] **Step 1: Failing tests:** `sidebarFiltersByLevel` (clicking Species and Taxonomic requests
  `level=SPECIES&level=TAXONOMIC`), `followDialogNarrowsByLevel` (POST body `filters.level = "BROAD"`),
  `journalsPageFiltersByLevel`, `sourcePageShowsLevel`, `aboutExplainsLevels` (text "Journal levels" and the three
  labels).
- [ ] **Step 2:** `cd frontend && npm test` → FAIL.
- [ ] **Step 3:** implement; remove every `journalType`.
- [ ] **Step 4:** `cd frontend && npm test && npm run build` → PASS; `grep -rn "journalType\|TAXONOMIC', 'GENERAL"
  frontend/src` → nothing.
- [ ] **Step 5:** commit `feat(frontend): journal levels on the public pages`.

### Task 6: Documentation and full build

**Files:** `CLAUDE.md` (tiers, proposals, bulk tier, sample stats, `SAMPLE_FOLLOWED` tier, `CATEGORISE_SOURCES`,
public API filters, `garrulus.levels.*`, the TEI route), `docs/adr/0009-registry-discovery-admins.md` (amendment
"Following and levels, 2026-12-13"), `README.md` (Protocols/API text naming `tier`/`journalType`),
`frontend/src/pages/ProtocolsPage.tsx` if it names them, the spec's status line ("built").

- [ ] **Step 1:** `grep -rn "CORE\|BROAD\|journalType\|journal_type\|name_density\|nameDensity\|PROMOTE\|DEMOTE"
  CLAUDE.md README.md docs/adr/0009* frontend/src/pages/ProtocolsPage.tsx` and rewrite each hit (historical ADR text
  stays, the amendment says what replaced it).
- [ ] **Step 2:** `mvn -B verify` and `cd frontend && npm test && npm run build` → PASS.
- [ ] **Step 3:** commit `docs: journal levels and the follow state`; push `main`.

After the deploy (each step with Markus's go-ahead): `CATEGORISE_SOURCES {}` once; `SAMPLE_FOLLOWED
{"tier":"FOLLOWED","limit":5000}` and `{"tier":"CANDIDATE","limit":5000}` at BACKFILL (OpenAlex budget applies).
