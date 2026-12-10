# Duplicate journals Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The admin can empty the "Possible duplicates" list: merge journals that both carry an OpenAlex id (the removed
id becomes an alias of the kept journal), mark groups as not duplicates, and is warned of a same-title journal when
adding one by ISSN.

**Architecture:** V19 adds `source_openalex_alias` and `source_distinct`. `SourceMapper.findByOpenalexId` reads aliases,
so the registry, seeding and identification see an alias as the kept journal; the OpenAlex harvest, onboarding, snapshot
backfill, Crossref harvest and re-check build their OpenAlex-id → journal maps with aliases through one helper.
`MERGE_SOURCE` writes the alias and queues a 120-day alias pass. Web and frontend get the dismiss endpoints, the alias
list and the add warning.

**Tech Stack:** Java 25, Spring Boot 4.1, MyBatis, Flyway (Postgres 19), Testcontainers ITs, React/Mantine + vitest/msw.

**Spec:** `docs/superpowers/specs/2026-12-11-duplicate-journals-design.md` (approved 2026-12-11).

## Global Constraints

- Migration `V19__duplicate_journals.sql`; never edit earlier migrations. `web` validates the schema.
- The automatic fold (`SourceFold.foldPair`) still never merges two journals with different OpenAlex ids; only
  `MERGE_SOURCE` does.
- An OpenAlex id is never both an alias and a `source.openalex_id`; writers find the holder through
  `SourceMapper.findByOpenalexId` (no trigger).
- An alias's seeding writes only a `SEED_TOPIC` signal on the kept journal with `signal_key` = the alias id.
- Aliases are admin-only: no public API change.
- `docs/merge-ranks.md` is not affected (no `Layer`/`WorkMerger` change).
- Commit on `main`, conventional messages as in `git log`, never mentioning Claude; no trailers.
- Build wrapper for subagents: `mvn -B -o ... -am` (offline); frontend `cd frontend && npm test -- <file>`.

## Review Focus

1. A removed journal that already holds aliases (an earlier merge): all of them, and its own id, end on the survivor.
   Test `mergeCarriesTheRemovedJournalsAliases` in Task 2.
2. A kept journal without an OpenAlex id and a removed one with one: the id moves as today (`fillIdentity`), no alias
   row, no alias pass. Test `removedIdMovesWhenKeptHasNone` in Task 2.
3. An OpenAlex harvest batch whose payload `ids` still names the removed journal's id: it maps to the survivor, the batch
   is not trimmed. Test `resumedBatchMapsAnAliasToItsJournal` in Task 3.
4. Seeding an alias source whose ISSNs match a candidate row: no new row, no adoption, no fold, only the signal. Test
   `seedingAnAliasOnlyAddsItsSignal` in Task 3.
5. A dismissed group of three that gains a fourth journal comes back; one that loses a member to a merge stays hidden.
   Tests `newMemberBringsGroupBack`, `mergeKeepsDismissal` in Task 4.

---

### Task 1: Schema V19 and mappers

**Files:**
- Create: `store/src/main/resources/db/migration/V19__duplicate_journals.sql`
- Create: `store/src/main/java/org/catalogueoflife/garrulus/store/source/SourceAliasMapper.java` (+ `.xml`),
  `OpenalexAlias.java`, `SourceDistinctMapper.java` (+ `.xml`)
- Modify: `store/.../source/SourceMapper.xml` (`findByOpenalexId`, the admin search `q`)
- Modify: `store/.../registry/IssnLinkMapper.java` (`lockIdentity` overload)
- Test: `store/src/test/.../source/SourceAliasMapperIT.java`, `SourceDistinctMapperIT.java`, `SourceMapperIT.java`

V19 (as the spec): `source_openalex_alias (openalex_id text PRIMARY KEY, source_id bigint NOT NULL REFERENCES source ON
DELETE CASCADE, added_at timestamptz NOT NULL DEFAULT now())` + index on `source_id`; `source_distinct (a bigint NOT NULL
REFERENCES source ON DELETE CASCADE, b bigint NOT NULL REFERENCES source ON DELETE CASCADE, marked_at timestamptz NOT NULL
DEFAULT now(), PRIMARY KEY (a, b), CHECK (a < b))` + index on `b`.

**Interfaces (produces):**
- `record OpenalexAlias(String openalexId, long sourceId)`.
- `SourceAliasMapper`: `int add(String openalexId, long sourceId)` (ON CONFLICT DO UPDATE source_id),
  `List<String> forSource(long sourceId)` (sorted), `List<OpenalexAlias> forSources(List<Long> ids)`,
  `List<OpenalexAlias> all()`, `int moveAll(long from, long to)`.
- `SourceDistinctMapper`: `int mark(List<Long> ids)` (every pair a<b, ON CONFLICT DO NOTHING),
  `int unmark(List<Long> ids)`, `List<DistinctPair> among(List<Long> ids)` with `record DistinctPair(long a, long b)`, `int moveAll(long from, long to)` (repoints `from` to `to`, normalising the
  order; drops a pair that would be `(to, to)` or already exists).
- `SourceMapper.findByOpenalexId(id)`: the source whose `openalex_id = id`, else the source an alias row `id` points at.
- Admin search `q` that looks like an OpenAlex id also matches an alias.
- `IssnLinkMapper.lockIdentity(List<String> issns, List<String> openalexIds)`: the same sorted lock set with every
  OpenAlex id; the old signature delegates.

- [ ] **Step 1: Failing ITs** — `findByOpenalexIdReadsAnAlias` (alias S2 → source 1; `findByOpenalexId("S2").id() == 1`),
  `aliasesMoveWithTheirJournal` (moveAll 1→3: `forSource(3)` contains S2), `aliasDeletedWithItsJournal`,
  `markMarksEveryPair` (mark [5,3,9] → among([3,5,9]) has (3,5),(3,9),(5,9)), `unmarkRemovesPairs`,
  `moveAllRepointsAndDropsSelfPairs` (pairs (3,5),(5,9); moveAll(5→3) → only (3,9)), `adminSearchFindsAnAlias`.
- [ ] **Step 2:** `mvn -B -o -pl store -am verify -Dit.test='SourceAliasMapperIT,SourceDistinctMapperIT,SourceMapperIT'` → FAIL.
- [ ] **Step 3:** migration, records, mappers.
- [ ] **Step 4:** same → PASS; `mvn -B -o -pl web -am verify -Dit.test=SchemaCheckIT` → PASS.
- [ ] **Step 5:** commit `feat(store): OpenAlex aliases and journals marked not duplicates (V19)`.

### Task 2: MERGE_SOURCE across OpenAlex ids

**Files:**
- Modify: `indexer/.../registry/MergeSourceHandler.java`, `indexer/.../registry/IdentityLocks.java`,
  `indexer/.../registry/SourceFold.java` (`moveAll` moves aliases and distinct marks; report counts in `Moved`)
- Modify: `indexer/.../source/OnboardSourceHandler.java` (alias pass)
- Test: `indexer/src/test/.../registry/MergeSourceHandlerIT.java`, `SourceFoldIT.java`, `source/OnboardSourceHandlerIT.java`

**Interfaces:**
- Consumes: Task 1 mappers.
- Produces: `IdentityLocks.lock(List<String> issns, List<String> openalexIds)`; `ONBOARD_SOURCE` payload
  `{"sourceId":n,"alias":"S…","from":…,"cursor":…,"page":…}`, key `onboard-alias:<alias>[:pos]`.

Behaviour: the refusal of different OpenAlex ids goes; the locks cover both journals' ISSNs, both OpenAlex ids and both
alias lists (first and second round). When both have an id: before `deleteMerged`, `aliases.add(removed.openalexId,
kept)`; `moveAll` repoints the removed journal's aliases and marks (`SourceFold.moveAll`, so the fold does it too);
`fillIdentity` keeps the kept id. When only the removed one has an id, `fillIdentity` moves it as today. In the same
transaction, when an alias was written and the kept journal is followed (CORE/BROAD, active, not CEASED) and onboarded:
enqueue `ONBOARD_SOURCE {"sourceId":kept,"alias":<id>}` at BACKFILL, key `onboard-alias:<id>`. `OnboardSourceHandler`
with `alias`: skips the "already onboarded" return, filters `primary_location.source.id:<alias>` over the last 120
days, maps the alias to `sourceId`, and on the last page changes nothing on the source (no `setOnboarded`, no probe);
an alias no longer pointing at `sourceId` ends DONE with an INFO. A not yet onboarded kept journal's normal onboarding
filters `<id>|<aliases>` and maps all of them.

- [ ] **Step 1: Failing tests** — `mergesTwoOpenalexJournals` (A S1 into B S2: A gone, redirect A→B, `aliases.forSource(B)
  == [S1]`, B keeps S2, one `ONBOARD_SOURCE` with `"alias":"S1"`), `mergeCarriesTheRemovedJournalsAliases` (A holds alias
  S9: B gets S1 and S9), `removedIdMovesWhenKeptHasNone` (no alias row, B.openalexId == S1, no alias pass),
  `noAliasPassForAnUnfollowedKeptJournal`, `mergeMovesDistinctMarks` (marks (A,C) → (B,C)), `foldMovesAliases`,
  `aliasPassFiltersTheAliasAndLeavesOnboardingAlone` (WireMock filter contains `source.id:S1`, works filed under B,
  `onboarded_at` unchanged), `onboardingOfANewJournalReadsItsAliases` (filter `S2|S1`).
- [ ] **Step 2:** `mvn -B -o -pl indexer -am verify -Dit.test='MergeSourceHandlerIT,SourceFoldIT,OnboardSourceHandlerIT'` → FAIL
  (the existing test of the old refusal is changed to `mergesTwoOpenalexJournals`).
- [ ] **Step 3:** implement.
- [ ] **Step 4:** same → PASS.
- [ ] **Step 5:** commit `feat(indexer): merge journals with different OpenAlex ids; the removed id becomes an alias`.

### Task 3: Aliases in the harvest and the registry

**Files:**
- Create: `indexer/.../source/OpenalexSourceIds.java`
- Modify: `indexer/.../harvest/OpenAlexHarvestHandler.java`, `backfill/BackfillFileHandler.java`,
  `harvest/CrossrefHarvestHandler.java`, `harvest/OpenAlexRecheckHandler.java`, `source/SourceSeeder.java`,
  `registry/SeedUpsert.java`, `registry/JournalCompletion.java`, `registry/CandidateRegistry.java`,
  `source/AddSourceHandler.java` (only where a test shows a change is needed)
- Test: `OpenalexSourceIdsTest.java`, `OpenAlexHarvestHandlerIT.java`, `BackfillFileHandlerIT.java`,
  `SourceSeederIT.java`, `JournalCompletionIT.java`, `AddSourceHandlerIT.java`

**Interfaces:**
- Consumes: `SourceAliasMapper.forSources/all`, `findByOpenalexId` (Task 1).
- Produces: `OpenalexSourceIds.map(List<Source> sources, List<OpenalexAlias> aliases) -> Map<String, Long>` (own ids
  and aliases of the listed sources) and `OpenalexSourceIds.ids(Source s, List<OpenalexAlias> aliases) -> List<String>`.

Behaviour: the live and sweep harvest slice journals until the batch holds 50 ids (own + aliases; a journal is never
split); a resumed batch matches each stored id against own ids and aliases; a batch whose id set changed restarts its
cursor as today. Backfill, Crossref and re-check build their maps with `OpenalexSourceIds.map`. Seeding: when
`findByOpenalexId(id)` finds a journal through an alias (its `openalex_id` differs from `id`), only
`signals.upsert(kept, "SEED_TOPIC", id, detail)`; no upsert, adoption, tier or fold. Identification/registry: an
OpenAlex answer equal to one of the journal's aliases is its own (nothing written, no fold). `ADD_SOURCE
{"openalexId":alias}` applies the admin's tier to the kept journal as for a known journal.

- [ ] **Step 1: Failing tests** — `mapsOwnIdsAndAliases`, `batchCountsIdsNotJournals` (49 journals + one with 2 aliases →
  that journal goes into the next batch), `resumedBatchMapsAnAliasToItsJournal`, `backfillFilesAnAliasWorkUnderItsJournal`,
  `seedingAnAliasOnlyAddsItsSignal` (signal key `S1`, kept title/tier/ISSNs unchanged, no new source),
  `identificationTreatsOwnAliasAsOwn`, `addSourceOfAnAliasPromotesTheKeptJournal`.
- [ ] **Step 2:** `mvn -B -o -pl indexer -am verify -Dtest=OpenalexSourceIdsTest -Dit.test='OpenAlexHarvestHandlerIT,BackfillFileHandlerIT,SourceSeederIT,JournalCompletionIT,AddSourceHandlerIT' -Dsurefire.failIfNoSpecifiedTests=false` → FAIL.
- [ ] **Step 3:** implement.
- [ ] **Step 4:** same → PASS.
- [ ] **Step 5:** commit `feat(indexer): OpenAlex aliases in the harvests, seeding and identification`.

### Task 4: Web — merge, aliases, not duplicates, add warning

**Files:**
- Modify: `web/.../api/AdminSourceController.java`, `web/.../api/AdminSourceViews.java` (detail `aliases`)
- Test: `web/src/test/.../api/AdminSourceControllerIT.java`, `AdminMergeIT.java` (or wherever the merge ITs live)

**Interfaces:**
- Consumes: Task 1 mappers.
- Produces: `POST /api/admin/sources/duplicates/dismiss` and `/undismiss` `{"ids":[…]}` (2 to 20 distinct existing ids,
  else 400/404; 204); `GET /api/admin/sources/duplicates?dismissed=true` (the groups every pair of which is marked; same
  `DuplicateGroup` shape); without it, such groups are left out; `?title=` ignores marks. Admin detail `"aliases":[…]`.
  `POST /api/admin/sources` (ISSN form) 202 `{"id":taskId,"similar":[{"id","title","tier"}]}` (same `JournalTitleKey`,
  any tier, `[]` for none). The merge endpoint no longer answers 409 "different OpenAlex ids".

- [ ] **Step 1: Failing ITs** — `mergeOfTwoOpenalexJournalsIsAccepted`, `detailListsAliases`, `dismissHidesGroup`,
  `dismissedListedOnRequest`, `undismissBringsGroupBack`, `newMemberBringsGroupBack`, `mergeKeepsDismissal` (group
  {A,B,C} all marked, merge rows by SQL as the handler would: `moveAll` → group {B,C} still hidden),
  `dismissNeedsTwoToTwentyIds`, `addByIssnNamesSimilarJournals`.
- [ ] **Step 2:** `mvn -B -o -pl web -am verify -Dit.test='AdminSourceControllerIT,AdminMergeIT'` → FAIL.
- [ ] **Step 3:** implement.
- [ ] **Step 4:** same → PASS.
- [ ] **Step 5:** commit `feat(web): merges across OpenAlex ids, journals marked not duplicates, same-title warning`.

### Task 5: Frontend

**Files:**
- Modify: `frontend/src/api.ts`, `frontend/src/pages/admin/MergeDialog.tsx`, `AdminJournalPage.tsx`,
  `AdminJournalsPage.tsx`
- Test: `AdminJournalPage.test.tsx`, `AdminJournalsPage.test.tsx`

Copy: the merge dialog, when both have an OpenAlex id: "The removed journal's OpenAlex source becomes an alias: its works
are harvested under the kept journal." (replaces the 409 message). Journal page: "OpenAlex aliases" line listing the ids
(linked like the OpenAlex id). Duplicates: per group "Not duplicates" (POST dismiss, group leaves the list); a "Show
dismissed" switch lists dismissed groups with "Undo" (POST undismiss). Add form (ISSN mode): the title-blur warning as in
the ISSN-less form; after submit, a non-empty `similar` shows "Added. Journals with the same title: …" with links.

- [ ] **Step 1: Failing tests** — `mergeDialogExplainsAlias`, `journalPageListsAliases`, `notDuplicatesDismissesGroup`
  (POST body `{"ids":[…]}` asserted), `showDismissedAndUndo`, `issnFormWarnsOnSameTitle`, `addShowsSimilarJournals`.
- [ ] **Step 2:** `cd frontend && npm test -- AdminJournalPage AdminJournalsPage` → FAIL.
- [ ] **Step 3:** implement.
- [ ] **Step 4:** same → PASS; `npm run build` → OK.
- [ ] **Step 5:** commit `feat(frontend): not duplicates, OpenAlex aliases, same-title warning when adding`.

### Task 6: Docs and script

**Files:**
- Modify: `CLAUDE.md` ("Merging journals": aliases, the alias pass, dismiss endpoints, `similar`; remove "409 different
  OpenAlex ids"), `docs/adr/0009-*.md` (amendment), `scripts/m6d-research-journals.sh` (prints `similar` titles after an
  add)
- [ ] **Step 1:** write; `bash -n scripts/m6d-research-journals.sh`; `scripts/m6d-research-journals.sh --dry-run | head`.
- [ ] **Step 2:** `mvn -B -o verify` and `cd frontend && npm test && npm run build` → all green.
- [ ] **Step 3:** commit `docs: OpenAlex aliases and journals marked not duplicates`.
