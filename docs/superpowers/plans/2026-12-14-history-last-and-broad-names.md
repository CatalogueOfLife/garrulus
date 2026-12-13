# History backfills last, Broad on names of any rank — implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Upkeep tasks no longer wait behind the history backfill, and Broad means 0.1 names of any rank per work.

**Architecture:** A fourth task priority `BACKGROUND` (code 2) takes over every upkeep enqueue; `BACKFILL` becomes code
3 and holds only the history, with V29 moving the queued history. A second figure `names_per_work` (V30) decides Broad;
`CATEGORISE_SOURCES` re-derives sample-based levels from stored samples.

**Tech Stack:** Java 25, Spring Boot 4.1, MyBatis, Flyway (Postgres 19), Testcontainers ITs, React/Mantine + vitest.

**Spec:** `docs/superpowers/specs/2026-12-14-history-last-and-broad-names-design.md`

## Global Constraints

- Migrations `V29__background_priority.sql` and `V30__names_per_work.sql`; never edit an earlier migration.
- `TaskPriority`: `LIVE(0)`, `REPROCESS(1)`, `BACKGROUND(2)`, `BACKFILL(3)`; claim order and `task_claim_idx` unchanged.
- No backward compatibility needed (site not advertised); `web` and the indexer deploy together.
- Level rule, first met wins: `TAXONOMIC` act share ≥ 0.05; `SPECIES` species-level names (`BINOMIAL`, `TRINOMIAL`,
  `ABBREVIATED`) ≥ 1.0 per work; `BROAD` names of any kind but `OTU` ≥ `garrulus.levels.broad-names` = **0.1**; else
  `NONE`. Names count once per work, in title or abstract, not `only_reference`. Compare as floats (as today).
- README "Configuration" and CLAUDE.md change in the same commit as the code they describe (`ConfigurationDocTest`).
- Commits on `main`, conventional style as in `git log`, never mentioning Claude; stage only the task's files.
- Maven in the sandbox: `JAVA_TOOL_OPTIONS="-Djava.io.tmpdir=$TMPDIR" mvn -B -o ...
  -DargLine=-javaagent:$HOME/.m2/repository/org/mockito/mockito-core/5.23.0/mockito-core-5.23.0.jar`.

## Review Focus

1. A RESOLVE_CONTENT queued at code 2 by an onboarding pass (work origin not `BACKFILL`) stays at 2 after V29; one of a
   snapshot work moves to 3. Test in Task 1.
2. A layer job queued by a LIVE cron at code 0 whose payload has `mode` `BACKFILL` is untouched (V29 only reads code 2).
   Test in Task 1.
3. A journal pinned by an admin (`level_set_by` ADMIN) keeps its level when categorisation re-derives sample levels; its
   figures still update. Test in Task 2.
4. A sample-measured journal whose newest sample has fewer than `min-articles` articles or no `species_per_article`
   keeps its level. Test in Task 2.
5. A journal with species 0.04 and any-rank names 0.12 per work is `BROAD`; with species 1.2 it is `SPECIES` whatever
   the names. Test in Task 2.

---

### Task 1: The BACKGROUND priority

**Files:**
- Modify: `store/.../task/TaskPriority.java`; every `TaskPriority.BACKFILL` in `indexer/src/main` and
  `web/.../api/AdminSourceController.java` except the history sites below; `frontend/src/pages/admin/AdminStatusPage.tsx`
  (`PRIORITIES`) and any priority list in `frontend/src/pages/admin/AdminTasksPage.tsx`
- Keep `BACKFILL`: `backfill/BackfillHandler.java`, `backfill/BackfillFileHandler.java`, `route/RouteBackfill.java` (both
  enqueues), `layer/blr/BlrLayer.java` (`case BACKFILL`)
- Create: `store/src/main/resources/db/migration/V29__background_priority.sql`
- Test: `store/src/test/.../BackgroundPriorityMigrationIT.java` (pattern of `FollowedTierMigrationIT`: own database,
  Flyway target 28 then 29), `store/src/test/.../task/TaskQueueSpreadIT.java` or a new claim-order test, frontend test of
  the status page if one lists priorities
- Docs: CLAUDE.md (the queue-order sentence "The queue runs by priority (`LIVE`, `REPROCESS`, `BACKFILL`)", and every
  place that tells an admin to queue upkeep "at `BACKFILL`" or describes upkeep as queued at `BACKFILL`: discovery
  offers, `LINK_WORK`, `SAMPLE_FOLLOWED`, `DISCOVER_FEEDS_ALL`, `FILL_HOMEPAGES`, onboarding keys), an amendment
  "History last (2026-12-14)" in `docs/adr/0007-lifecycle-and-backfill.md`

**Interfaces:**
- Produces: `TaskPriority.BACKGROUND` (code 2), `TaskPriority.BACKFILL` (code 3).

V29: `UPDATE task SET priority = 3 WHERE priority = 2 AND state IN ('QUEUED','RUNNING') AND (type IN ('BACKFILL',
'BACKFILL_FILE') OR (type LIKE 'HARVEST\_%' AND payload->>'mode' = 'BACKFILL') OR EXISTS (SELECT 1 FROM work w WHERE
payload ? 'workId' AND w.id = (payload->>'workId')::bigint AND w.origin = 'BACKFILL'))` (check the work origin column's
name and values in V1).

- [ ] **Step 1: Failing tests.** Migration IT `historyMovesToTheLowestPriority`: rows at code 2 QUEUED of
  `BACKFILL_FILE`; `HARVEST_OAI` `{"mode":"BACKFILL"}`; `RESOLVE_CONTENT` of a work with origin `BACKFILL`;
  `RESOLVE_CONTENT` of a work with origin `LIVE`; `ONBOARD_SOURCE`; `SAMPLE_FOLLOWED`; a DONE `BACKFILL_FILE`; a
  code-0 `HARVEST_OAI` `{"mode":"BACKFILL"}` → after V29 the first three are 3, all others unchanged. Claim test
  `backgroundRunsBeforeBackfill`: a `BACKFILL` task with an older `run_after` and a `BACKGROUND` task → `BACKGROUND`
  claimed first. `TaskPriority.fromCode(3) == BACKFILL`.
- [ ] **Step 2: Run** `mvn -B -pl store -am verify -Dit.test='BackgroundPriorityMigrationIT,TaskQueueSpreadIT'` → FAIL.
- [ ] **Step 3: Implement** the enum, V29, the call sites, the frontend list, the docs.
- [ ] **Step 4: Run** the same, plus `mvn -B -pl indexer,web -am verify` (the modules' tests and ITs; priorities
  asserted in existing tests change from `BACKFILL` to `BACKGROUND` where the site changed) and `cd frontend && npm test`
  → PASS.
- [ ] **Step 5: Commit** `feat: background priority for upkeep, history backfills last`.

### Task 2: Broad on names of any rank (store and indexer)

**Files:**
- Create: `store/src/main/resources/db/migration/V30__names_per_work.sql` (`ALTER TABLE source ADD COLUMN
  names_per_work real`)
- Modify: `store/.../source/LevelBase.java` (+`namesPerWork`), `SourceMapper.java/.xml` (`levelBase` computes it beside
  `speciesPerWork` with `ns.kind IS DISTINCT FROM 'OTU'`; `writeLevel` takes and writes `namesPerWork`; new
  `sampleLevelBase(int minArticles)`), `store/.../source/Source.java` or the admin row types that read the level
  figures (whatever reads `species_per_work` gets `names_per_work` beside it)
- Modify: `indexer/.../stats/LevelProperties.java` (`level(double speciesPerWork, double namesPerWork, double
  actShare)`, `DEFAULTS` broadNames 0.1f, javadoc), `indexer/.../stats/SourceCategoriser.java`,
  `indexer/.../registry/sample/SampleSourceHandler.java` (passes `namesPerArticle`), `indexer/.../HarvestConfig.java` and
  `indexer/src/main/resources/application.yml` (`broad-names` default 0.1)
- Docs: README Configuration row of `GARRULUS_LEVELS_BROAD_NAMES` (0.1, names of any rank), CLAUDE.md "follow state and
  journal levels" (rules, figures, writers incl. the sample re-derivation), ADR-0009 amendment "Broad on names of any
  rank (2026-12-14)", `docs/superpowers/specs/2026-12-13-journal-levels-design.md` (a superseded note on Broad)
- Test: `LevelPropertiesTest`, `SourceMapperIT` (levelBase, sampleLevelBase), `SourceCategoriserIT` (or its existing
  test), `SampleSourceHandler` test

**Interfaces:**
- Consumes: nothing from Task 1.
- Produces: `SourceMapper.writeLevel(long id, String level, float speciesPerWork, float namesPerWork, float actShare, int
  works, String basis)` (keep the existing parameter order, add `namesPerWork` after `speciesPerWork`);
  `record SampleLevelBase(long sourceId, int articles, float speciesPerArticle, float namesPerArticle, float actShare)`;
  `List<SampleLevelBase> sampleLevelBase(int minArticles)`: per source with `level_basis = 'SAMPLE'`, its newest
  `source_sample` row, only when that row has `species_per_article` and `names_per_article` and `articles >= minArticles`.
  Admin views read `names_per_work` as `namesPerWork` (Task 3).

`SourceCategoriser`, after the index levels: for each `sampleLevelBase(minArticles)` row, `writeLevel(... basis
"SAMPLE")` with `levels.level(species, names, acts)` (the level CASE already keeps a pin).

- [ ] **Step 1: Failing tests.** `LevelPropertiesTest`: `(0.04, 0.12, 0)` → BROAD; `(0.04, 0.09, 0)` → NONE;
  `(1.2, 0.0, 0)` → SPECIES; `(0, 0, 0.05)` → TAXONOMIC; `(0, 0.1, 0)` → BROAD (float boundary). `SourceMapperIT`:
  `levelBaseCountsNamesOfAnyRank` (a work with one genus `UNINOMIAL` and one `BINOMIAL` in the abstract and one `OTU` →
  names 2, species 1; a name only in the references not counted); `sampleLevelBaseTakesTheNewestUsableSample` (newest row
  with 3 articles is skipped for min 5; a source with `level_basis` INDEX is not listed). Categoriser:
  `sampleLevelsAreDerivedAgain` (a SAMPLE journal measured BROAD under the old rule with names 0.05 → NONE),
  `pinnedLevelKeptFiguresUpdated`. Sample handler: the level uses `namesPerArticle`.
- [ ] **Step 2: Run** `mvn -B -pl store,indexer -am verify -Dtest='LevelPropertiesTest,SampleSourceHandler*'
  -Dit.test='SourceMapperIT,SourceCategoriser*'` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the same and `mvn -B -pl web -am verify -Dit.test='SchemaCheckIT'`, plus the indexer's
  `ConfigurationDocTest` → PASS.
- [ ] **Step 5: Commit** `feat(indexer): Broad journals measured on names of any rank`.

### Task 3: Names per work on the admin pages, the About page

**Files:**
- Modify: `web/.../api/AdminSourceViews.java` (items and detail carry `namesPerWork`), `frontend/src/api.ts`,
  `frontend/src/pages/admin/AdminJournalsPage.tsx` and `AdminJournalPage.tsx` (names per work beside species per work
  wherever the level figures are shown), `frontend/src/pages/AboutPage.tsx` (Broad: "on average at least one scientific
  name of any rank, a species, a genus or a family, for every ten papers")
- Test: `web/src/test/.../api/AdminSourceControllerIT.java` (the field), `AdminJournalsPage.test.tsx`,
  `AdminJournalPage.test.tsx`, `AboutPage` test if it asserts the wording

**Interfaces:**
- Consumes: `names_per_work` column and the mapper fields from Task 2.

- [ ] **Step 1: Failing tests** `detailCarriesNamesPerWork` (IT), the Journals page shows `0.12` names per work for a
  row, the About text.
- [ ] **Step 2: Run** `mvn -B -pl web -am verify -Dit.test=AdminSourceControllerIT` and `cd frontend && npm test` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the same, `cd frontend && npm run build` → PASS.
- [ ] **Step 5: Commit** `feat: names per work on the admin pages, Broad rule on the About page`.

### Task 4: Admin link on the public journal page

Markus 2026-12-14: an admin looking at a journal's public page gets a link to its admin page.

**Files:**
- Modify: `frontend/src/pages/SourcePage.tsx` (with `useMe()` from `auth/useMe.ts`: when `me?.admin`, a small link
  "Admin page" to `/admin/journals/<id>`, using the id the API answered, which is the survivor's for a merged id; react-router
  `Link`; no link for anyone else)
- Test: `frontend/src/pages/SourcePage.test.tsx`

- [ ] **Step 1: Failing tests** `adminSeesTheAdminLink` (msw `/api/me` answers `admin: true` → a link with href
  `/admin/journals/<id>`), `othersSeeNoAdminLink` (signed out, and signed in without `admin`).
- [ ] **Step 2: Run** `cd frontend && npm test -- SourcePage` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `cd frontend && npm test && npm run build` → PASS.
- [ ] **Step 5: Commit** `feat(frontend): admins get a link from a journal's page to its admin page`.

## After the deploy (Markus's go-ahead for anything by hand)

`TARGET all` (V29 rewrites about 1.5 million queued rows at the indexer's start: a few minutes). Nothing by hand: the
two `SAMPLE_FOLLOWED` tasks and the stuck onboardings run at `BACKGROUND`, and the next nightly `CATEGORISE_SOURCES`
re-measures every level with the new Broad rule (`CATEGORISE_SOURCES {}` brings it forward).
