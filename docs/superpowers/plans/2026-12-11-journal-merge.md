# Merging duplicate journals — implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** An admin merges one journal into another (works and everything else move, the removed id redirects to the
survivor), sees possible duplicates, and is warned when adding an ISSN-less journal whose title Garrulus already has.

**Architecture:** web validates and queues `MERGE_SOURCE`; the indexer merges under the identity locks, sharing the
moves with `SourceFold` (one extracted method), and writes `source_redirect` (V18). Public reads and feeds resolve a
removed id through the redirect; tasks that still name a removed journal end DONE.

**Tech Stack:** Java 25, Spring Boot 4.1, MyBatis, Flyway (Postgres 19), Testcontainers ITs, React/Mantine + vitest/msw.

**Spec:** `docs/superpowers/specs/2026-12-11-journal-merge-design.md`.

## Global Constraints

- One migration `V18__source_redirect.sql`; never edit earlier ones; deploy web and indexer together.
- Works are only moved: no work deduplication (decided by Markus).
- 409 when the two journals have different OpenAlex ids; the survivor keeps its title, tier, publication status,
  disciplines and curation; the removed journal's OpenAlex id, ISSNs, ISSN-L, publisher, country and host fill only
  what the survivor lacks (`SourceMapper.updateIdentity`), its admin ISSN lists and homepage follow `carryAdminData`.
- `web` makes no outbound request (unchanged). Admin endpoints: `AdminAccess.check`, `/api/admin/**` XSRF rules.
- Commits: conventional style as in `git log`, never mentioning Claude, no trailers. `docs/merge-ranks.md` unchanged.

## Review Focus

1. A LIVE harvest job queued before the merge with the removed journal in `sourceIds` (or a route id that moved)
   ends DONE or runs for the survivor; it never ends DEAD on a foreign-key error. Test in Task 3.
2. A user following both journals keeps one follow of the survivor; a user following only the removed one now follows
   the survivor. Test in Task 2.
3. A merged into B, then B into C: `/api/sources/A` and `/feeds/source/A.atom` answer C. Tests in Tasks 1 and 4.
4. An ISSN the survivor's admin removed is not brought back by the removed journal. Test in Task 2.
5. Merging while a fold or an ISSN PATCH touches one of the two journals: the locks order them; the loser of a lost
   deadlock defers (as identify does), never half-merges. Test in Task 2 (a concurrent fold of the survivor's key).

---

### Task 1: Redirect table and store queries

**Files:**
- Create: `store/src/main/resources/db/migration/V18__source_redirect.sql`
- Modify: `store/.../source/SourceMapper.java/.xml`
- Test: `store/src/test/.../source/SourceMapperIT.java` (or a new `SourceMergeMapperIT.java`)

V18: `CREATE TABLE source_redirect (from_id bigint PRIMARY KEY, to_id bigint NOT NULL REFERENCES source ON DELETE
CASCADE, merged_at timestamptz NOT NULL DEFAULT now())` (no FK on `from_id`: that row is gone).

**Interfaces (produces):**
- `int moveWorks(long from, long to)`: `UPDATE work SET source_id = to, modified = now() WHERE source_id = from`.
- `int deleteMerged(long id)`: deletes the source whatever its tier (cascades as a fold's delete).
- `void addRedirect(long from, long to)`: inserts the row and repoints every redirect whose `to_id = from` to `to`.
- `@Nullable Long redirectOf(long id)`: the survivor of a removed id (one hop, the table holds no chains).
- `List<Source> listTitles()` or a lighter `List<SourceTitle(long id, String title, String tier, @Nullable String
  host)>` for the duplicates page (Task 4 groups by `JournalTitleKey` in Java).

- [ ] **Step 1: failing ITs** — `moveWorksMovesAll`, `deleteMergedDeletesAFollowedJournal`, `redirectChainCollapses`
  (A→B, then B→C: `redirectOf(A) == C`, `redirectOf(B) == C`), `redirectOfUnknownIsNull`.
- [ ] **Step 2:** `$TMPDIR/m.sh -pl store -am verify -Dit.test=SourceMapperIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false` → FAIL.
- [ ] **Step 3:** migration and mapper.
- [ ] **Step 4:** same → PASS; `$TMPDIR/m.sh -pl web -am verify -Dit.test=SchemaCheckIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false` → PASS.
- [ ] **Step 5:** commit `feat(store): source redirects for merged journals (V18)`.

### Task 2: The `MERGE_SOURCE` task

**Files:**
- Modify: `indexer/.../registry/SourceFold.java` (extract `int moveAll(Source loser, Source survivor)`: signals,
  identifiers, languages, `carryAdminData` + `moveToHolder`, `updateIdentity`; `foldPair` keeps its refusal rules
  and its `deleteFoldable` guard and calls it)
- Create: `indexer/.../registry/MergeSourceHandler.java` (`TaskHandler`, type `MERGE_SOURCE`)
- Modify: the handler registration (where `IDENTIFY_SOURCE` is registered)
- Test: `indexer/src/test/.../registry/MergeSourceHandlerIT.java`, `SourceFoldIT` stays green

Payload `{"from":n,"into":n}`. Steps, in one transaction: lock both journals' identity keys
(`IssnLinkMapper.lockIdentity`, as `SourceFold` does), lock both rows, re-read them; DONE with an INFO when `from` is
gone (already merged), when `from == into`, when `into` is gone; DONE with a WARN when both have different OpenAlex
ids; then `moveWorks`, `SourceFold.moveAll`, `deleteMerged(from)`, `addRedirect(from, into)`. After commit:
`VerifyRouteHandler.enqueuePending` when the survivor is followed, `IDENTIFY_SOURCE {"sourceId":into}` (key
`identify:s<into>`) when it gained an ISSN. A lost deadlock (40P01) defers one minute without an attempt, as
`IdentifySourceHandler` does. Log one INFO line with the counts.

- [ ] **Step 1: failing tests** — `mergeMovesWorksRoutesFollowsAndRedirects` (a followed journal with works, a route,
  a signal, a sample, a registration, a follow, `continued_by` from a third journal, into another followed journal),
  `followerOfBothKeepsOneFollow`, `survivorKeepsTitleTierAndStatus`, `identityFillsOnlyGaps`,
  `adminRemovedIssnNotBroughtBack`, `differentOpenalexIdsRefused`, `alreadyMergedIsDone`,
  `pendingRoutesVerifiedForFollowedSurvivor`, `gainedIssnQueuesIdentify`, `concurrentFoldWaitsForTheMerge`.
- [ ] **Step 2:** `$TMPDIR/m.sh -pl indexer -am verify -Dit.test='MergeSourceHandlerIT,SourceFoldIT' -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false` → FAIL.
- [ ] **Step 3:** implement.
- [ ] **Step 4:** same → PASS.
- [ ] **Step 5:** commit `feat(indexer): MERGE_SOURCE merges one journal into another`.

### Task 3: Tasks that name a removed journal

**Files:**
- Modify: the handlers that read a source id from their payload and fail when it is missing — check each:
  `LayerHarvestHandler` (`sourceIds`, `routeId`), `OnboardSourceHandler`, `RouteBackfill`, `DiscoverFeedsHandler`,
  `ProbeEuropePmcHandler`, `LinkSourceHandler`, `IdentifySourceHandler`, `SampleSourceHandler`, `SeedRoutesHandler`,
  `VerifyRouteHandler` (route gone)
- Test: one IT per handler that needs a change (in its existing IT class), named `<handler>EndsDoneForAMergedJournal`

Rule: a handler whose journal (or route) no longer exists ends DONE with an INFO naming the id (and the survivor
from `redirectOf`, for the log). A harvest job whose route moved to the survivor runs as usual (its `routeId` still
exists); one whose `sourceIds` name a removed journal drops that id. No handler changes behaviour for live journals.

- [ ] **Step 1: failing tests** for every handler that does not already end DONE (write the test first for each;
  a handler that already passes gets no change and is named in the report).
- [ ] **Step 2–4:** run each handler's IT → FAIL → implement → PASS; then `$TMPDIR/m.sh -pl indexer -am verify` → PASS.
- [ ] **Step 5:** commit `fix(indexer): tasks of a merged journal end quietly`.

### Task 4: web — merge, duplicates, redirects

**Files:**
- Modify: `web/.../api/AdminSourceController.java` (`POST /api/admin/sources/{id}/merge`, `GET
  /api/admin/sources/duplicates?title=`), `web/.../api/public_/SourceController.java`, `web/.../feed/FeedController.java`
  (`/feeds/source/{id}.atom`), `web/.../api/public_/PagePreviewController.java` (`/source/{id}`),
  `web/.../api/public_/WorkController.java` (`source` filter), `AdminSourceController` detail (a merged id answers
  404 with `{"mergedInto":n}`)
- Test: `AdminSourceControllerIT.java`, `SourceControllerIT.java`, `FeedControllerIT.java`, `PagePreviewControllerIT.java`

**Interfaces (produces):**
- `POST /api/admin/sources/{id}/merge {"into":n}` → 202 `{"id"}` (task `MERGE_SOURCE`, LIVE, key
  `merge-source:<id>`); 400 `into` missing or equal; 404 either unknown (a merged `into` answers 404 `{"mergedInto"}`);
  409 `{"error":"different OpenAlex ids"}`.
- `GET /api/admin/sources/duplicates` → `[{"titleKey","sources":[{id,title,tier,issns,openalexId,homepage,works}]}]`
  groups of 2+ journals with one `JournalTitleKey` (CEASED included, EXCLUDED included); `?title=<text>` → the
  journals whose title key equals that text's (for the add form).
- Public: `/api/sources/{id}` and its sub-resources answer the survivor's resource for a removed id (same body as for
  the survivor, its own `id`); `/feeds/source/{id}.atom` the survivor's feed; `/source/{id}` the survivor's preview;
  `/api/works?source=<removed>` filters by the survivor.

- [ ] **Step 1: failing ITs** — `mergeQueuesTask`, `mergeIntoSelfIs400`, `mergeDifferentOpenalexIs409`,
  `duplicatesGroupsByTitleKey`, `duplicatesByTitle`, `removedSourceAnswersSurvivor` (API, feed, preview, works
  filter), `removedSourceChainAnswersLastSurvivor`.
- [ ] **Step 2–4:** `$TMPDIR/m.sh -pl web -am verify -Dit.test='AdminSourceControllerIT,SourceControllerIT,FeedControllerIT,PagePreviewControllerIT' -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false` FAIL → implement → PASS.
- [ ] **Step 5:** commit `feat(web): merge journals, list possible duplicates, redirect merged ids`.

### Task 5: Admin pages and the journal page

**Files:**
- Modify: `frontend/src/api.ts`, `frontend/src/pages/admin/AdminJournalPage.tsx` ("Merge into…": a journal id or a
  search, a confirmation with both journals' title, tier, ISSNs, works, routes; then the queued notice),
  `frontend/src/pages/admin/AdminJournalsPage.tsx` ("Possible duplicates" list with links and a merge action per
  pair; the ISSN-less add form calls `duplicates?title=` on blur and shows "Garrulus already has: …" with links),
  the public journal page (`SourcePage`): when the API answers another id than the address, replace the address
- Test: `AdminJournalPage.test.tsx`, `AdminJournalsPage.test.tsx`, the SourcePage test

- [ ] **Step 1: failing tests** — `mergesIntoAnotherJournal` (POST body asserted), `listsPossibleDuplicates`,
  `addFormWarnsAboutSameTitle`, `mergedJournalAddressIsReplaced`.
- [ ] **Step 2–4:** `cd frontend && npm test -- AdminJournalPage AdminJournalsPage SourcePage` FAIL → implement → PASS.
- [ ] **Step 5:** commit `feat(frontend): merge journals and see possible duplicates`.

### Task 6: Docs and the full build

**Files:**
- Modify: `CLAUDE.md` (task type `MERGE_SOURCE`, the merge and duplicates endpoints, redirects, the add-form warning),
  `docs/adr/0009-registry-discovery-admins.md` (amendment "Admin merge": why a task, what moves, what the survivor keeps, the
  OpenAlex refusal, redirects, no work dedup), the spec's status line
- [ ] **Step 1:** write the docs.
- [ ] **Step 2:** `$TMPDIR/m.sh verify -Dfailsafe.runOrder=alphabetical`; `cd frontend && npm test && npm run build` → green.
- [ ] **Step 3:** commit `docs: journal merge in ADR-0009 and CLAUDE.md`.

## Verification (end to end)

1. Full build and frontend green.
2. Locally (web 18080, indexer 18081): two journals with works and a follow; "Merge into…"; the task runs; the old
   journal page, API and feed show the survivor; the follow moved; the duplicates list no longer shows the pair.
3. On garrulus.app, with Markus's go-ahead: merge 19749 into 350.
