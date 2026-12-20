# Route Delete Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** An admin deletes one route (a journal's or a publisher feed) through the API and the admin pages.

**Architecture:** A `delete` statement in `SourceRouteMapper`; two DELETE mappings in `AdminRouteController` that reuse
`requireRoute` and, in one transaction, delete the row and re-queue onboarding when the journal just lost its last
usable route (the rule of `VerifyRouteHandler.onboardWithoutRoute`); a "Delete" `ConfirmButton` in `RouteActions`.

**Tech Stack:** Spring Boot 4.1, MyBatis, Postgres 19 (Testcontainers ITs), React + Mantine + Vitest/MSW.

**Spec:** `docs/superpowers/specs/2026-12-20-route-delete-design.md`

## Global Constraints

- Admin access as the other route endpoints: `access.check(given)` with header `X-Admin-Token` or an admin session.
- 204 on success; 404 for an unknown journal, unknown route, a route of another journal (merged ids included).
- Re-queued onboarding is exactly the indexer's: `ONBOARD_SOURCE`, payload `{"sourceId":<id>}`, `TaskPriority.BACKGROUND`,
  dedup key `onboard:<id>`, only for a FOLLOWED, active journal with `onboarded_at` null and no OpenAlex id (blank counts
  as none) that has no PENDING, VERIFIED or ACTIVE route left. (The spec said "not ceased"; `VerifyRouteHandler` does not
  check it because a ceased journal's routes are paused; mirror the handler and also skip CEASED.)
- No migration, no indexer change. Admin endpoints stay out of `openapi.yaml`.
- British spelling with -ize in docs and UI copy.

## Review Focus

- Deleting a route whose journal has another ACTIVE route of any layer: no onboarding task (pinned in Task 2).
- Deleting a PAUSED or BROKEN route of a not-onboarded journal whose other routes are all BROKEN: onboarding is queued
  (the deleted route was not usable, but the journal still has none; pinned in Task 2).
- Deleting a publisher feed (`source_id` null) by id: 204, no onboarding lookup on a null id (pinned in Task 2).
- Deleting an HTML route with `html_route`/`html_route_issue` rows: cascades, no FK error (pinned in Task 1).
- The confirmation copy for an automatic origin (SEED, DISCOVERED, REGISTERED) names re-creation and Pause (Task 3).

---

### Task 1: Mapper delete

**Files:**
- Modify: `store/src/main/java/org/catalogueoflife/garrulus/store/route/SourceRouteMapper.java`
- Modify: `store/src/main/resources/org/catalogueoflife/garrulus/store/route/SourceRouteMapper.xml`
- Test: `store/src/test/java/org/catalogueoflife/garrulus/store/route/SourceRouteMapperIT.java`

**Interfaces:**
- Produces: `int delete(@Param("id") long id)` — deletes the route (its HTML layer state cascades); returns 0 or 1.

- [ ] **Step 1: Write the failing test** `deleteRemovesRouteAndItsHtmlState`: insert a source and an `HTML` route, one
  `html_route` row and one `html_route_issue` row for it (columns from `V22__html_layer.sql`); `assertThat(mapper.delete(id)).isEqualTo(1)`;
  `mapper.get(id)` is null; both html tables have 0 rows for the route; `mapper.delete(id)` again returns 0.
- [ ] **Step 2: Run** `mvn -B -pl store -am verify -Dit.test=SourceRouteMapperIT` — expect a compile failure (no `delete`).
- [ ] **Step 3: Implement** `<delete id="delete" flushCache="true">DELETE FROM source_route WHERE id = #{id}</delete>`
  and the interface method with a one-line Javadoc.
- [ ] **Step 4: Run** the same command — PASS.
- [ ] **Step 5: Commit** `feat(routes): the mapper deletes a route`.

### Task 2: DELETE endpoints

**Files:**
- Modify: `web/src/main/java/org/catalogueoflife/garrulus/web/api/AdminRouteController.java`
- Test: `web/src/test/java/org/catalogueoflife/garrulus/web/api/AdminRouteControllerIT.java`
- Modify: `docs/harvest.md` (the route endpoint paragraph near "`PATCH /api/admin/sources/{id}/routes/{routeId}`" and the
  one near "`PATCH /api/admin/routes/{routeId}`"), `docs/journal-admin.md` (line with "the admin `discover-feeds`, `sample`
  and routes endpoints answer a plain 404": DELETE is among them)

**Interfaces:**
- Consumes: `SourceRouteMapper.delete(long)` (Task 1), existing `requireRoute(long, Long)`, `routes.forSource`, `sources.get`, `queue.enqueue`.
- Produces: `DELETE /api/admin/sources/{id}/routes/{routeId}` → `delete(...)`, `DELETE /api/admin/routes/{routeId}` →
  `deleteRoute(...)`, both `ResponseEntity<Void>` 204; private `void remove(long routeId, @Nullable Long sourceId)`.

- [ ] **Step 1: Write the failing tests** in `AdminRouteControllerIT` (helpers `call`, `source` exist; insert routes with
  `jdbc`):
  - `deleteRemovesTheRoute`: an ACTIVE OAI route of `source` → `DELETE /api/admin/sources/{source}/routes/{id}` with
    `test-token` is 204, the row is gone, no task.
  - `deleteNeedsTheToken`: without token the status equals what PATCH gives without token in this IT (read the existing
    no-token test and use the same code).
  - `deleteOfAnotherJournalsRouteIs404`: a route of a second source via the first source's path → 404, row kept;
    unknown route id → 404 on both paths.
  - `deletePublisherFeedById`: insert a source-less FEED route with config `{"url":"https://p.example.org/feed","scope":"multi"}`
    → `DELETE /api/admin/routes/{id}` 204, row gone, no task.
  - `deleteLastUsableRouteRequeuesOnboarding`: update `source` to `openalex_id = NULL, onboarded_at = NULL`; one PENDING
    FEED route and one BROKEN OAI route → delete the FEED route → exactly one task, type `ONBOARD_SOURCE`, dedup key
    `onboard:<source>`, payload `sourceId` = source.
  - `deleteKeepsOnboardingAloneWhenAnotherRouteIsUsable`: same journal state, a PENDING FEED and an ACTIVE OAI route →
    delete the FEED route → no task.
  - `deleteOfOnboardedOrOpenAlexJournalQueuesNothing`: `source` has `openalex_id` 'S1' (the default) and one ACTIVE route
    → delete it → no task.
- [ ] **Step 2: Run** `mvn -B -pl web -am verify -Dit.test=AdminRouteControllerIT` — the new tests fail (405).
- [ ] **Step 3: Implement** the two mappings (`@DeleteMapping`), each `access.check(given)` then `remove(routeId, id|null)`,
  returning `ResponseEntity.noContent().build()`. `remove`: inside a `TransactionTemplate` (built from the injected
  `PlatformTransactionManager`, as `AccountService` does) → `SourceRoute r = requireRoute(routeId, sourceId)`;
  `routes.delete(routeId)`; when `r.sourceId() != null`, apply the Global Constraints onboarding rule to
  `sources.get(r.sourceId())` and the remaining `routes.forSource(...)`. Update the class Javadoc with one sentence on
  DELETE (and that a deleted automatic route may be added again; Pause keeps it out).
- [ ] **Step 4: Run** the same command — PASS.
- [ ] **Step 5: Docs:** in `docs/harvest.md` add DELETE next to PATCH on both paragraphs (204, 404 rules, onboarding
  re-queue, "a deleted SEED/DISCOVERED/REGISTERED route may be added again by seeding, discovery, the Europe PMC probe,
  OAI beacons, candidate hints or the ZOBODAT job; Pause keeps it out"). In `docs/journal-admin.md` name DELETE among the
  routes endpoints that answer a plain 404 for a merged id.
- [ ] **Step 6: Commit** `feat(admin): delete a route` (code, test, docs).

### Task 3: Delete button

**Files:**
- Modify: `frontend/src/api.ts` (next to `setAdminRouteStatusById`)
- Modify: `frontend/src/pages/admin/RouteActions.tsx`
- Test: `frontend/src/pages/admin/AdminRoutesPage.test.tsx`, `frontend/src/pages/admin/AdminJournalPage.test.tsx`

**Interfaces:**
- Consumes: the Task 2 endpoints.
- Produces: `deleteAdminRoute(id: number, routeId: number): Promise<void>` and `deleteAdminRouteById(routeId: number): Promise<void>`
  (both via `send<void>('DELETE', …)`; check that `send` accepts an empty 204 body, else make it).

- [ ] **Step 1: Write the failing tests:**
  - AdminRoutesPage `deleteAfterConfirming`: MSW `http.delete('/api/admin/sources/41/routes/1', …)` returns 204 and
    counts calls; click "Delete", then the confirm label "Yes, delete"; one call; the list is fetched again.
  - AdminRoutesPage `deleteOfDiscoveredRouteWarns`: a route with `origin: 'DISCOVERED'`; after clicking "Delete" the text
    `may be added again` and `Pause` is shown in the question.
  - AdminJournalPage: a publisher-feed-free case is enough; the existing route row gets a "Delete" button.
- [ ] **Step 2: Run** `cd frontend && npx vitest run src/pages/admin/AdminRoutesPage.test.tsx src/pages/admin/AdminJournalPage.test.tsx` — FAIL.
- [ ] **Step 3: Implement** a `remove` mutation (`onSuccess: () => onDone()`) and a `ConfirmButton size="xs" color="red"
  variant="outline" confirmLabel="Yes, delete"` labelled "Delete" after "Verify again". Question copy: ADMIN →
  `Delete route ${route.id}? This cannot be undone.`; SEED, DISCOVERED, REGISTERED → `Delete route ${route.id}? It may be
  added again by seeding or discovery; Pause keeps it out for good.`
- [ ] **Step 4: Run** the same command, then `npm test` and `npm run build` — PASS.
- [ ] **Step 5: Commit** `feat(admin): Delete button for a route`.

### Task 4: Finish

- [ ] Run `mvn -B verify` (all modules) — PASS.
- [ ] Move the spec and this plan to `docs/archive/specs` and `docs/archive/plans`; commit `docs: archive the route delete spec and plan`.
