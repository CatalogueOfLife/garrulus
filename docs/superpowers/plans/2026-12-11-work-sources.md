# Where a work came from ("Sources") — implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The public work page shows a "Sources" label that lists the harvest layers that found the work (first seen,
record link, which gave metadata, abstract, full text); `/api/works/{id}` carries the same as `provenance`.

**Architecture:** read-only over stored data: `work_sighting`, `work.meta_layer`, the abstract source columns,
`content.route`, and the work's identifiers; a `Provenance` DTO built in `WorkController`; a React component on
`WorkPage`.

**Tech Stack:** Java 25, Spring Boot 4.1, MyBatis, React/Mantine + vitest/msw.

**Spec:** `docs/superpowers/specs/2026-12-11-work-sources-design.md`.

## Global Constraints

- No migration. `content.source_url` is never exposed; a closed full text shows only its route label.
- `openapi.yaml` documents `provenance` (`OpenApiCoverageTest`).
- Colours and type from `frontend/src/styles/tokens.css`; both designs (Archive, Newspaper) render it.
- Commits: conventional style, never mentioning Claude, no trailers.

## Review Focus

1. A work only one layer saw (a snapshot backfill: OPENALEX only; a feed item: FEED only) shows one line, no empty
   roles list problems. Test in Task 1.
2. An abstract from a top-up (Europe PMC, Springer, SciELO, CiNii) or the full text, and full text from a content route
   (PMC) that is no harvest layer, appear in the top-level `abstract`/`fulltext` fields, not as a fake layer. Test in Task 1.
3. A layer whose identifier is missing (OAI without a URL) has `url` null and the page shows no dead link. Tests in
   Tasks 1 and 2.
4. Legacy works with no `work_sighting` rows (stored before sightings existed) answer `layers` empty and the page hides
   the label. Tests in Tasks 1 and 2.

---

### Task 1: `provenance` in the work API

**Files:**
- Modify: `store/.../ident/WorkSightingMapper.java/.xml` (`List<Sighting> forWork(long workId)`, `record Sighting(String
  layer, Instant firstSeen)`), the content mapper if no per-work route query exists
- Create: `web/.../api/public_/dto/Provenance.java` (`record Provenance(List<LayerLine> layers, @Nullable String
  abstractSource, @Nullable String fulltext)`, `record LayerLine(String layer, String label, Instant firstSeen,
  @Nullable String url, List<String> roles)`), `web/.../api/public_/ProvenanceBuilder.java` (labels, roles, links
  from the `IdentifierLink`s the detail already builds)
- Modify: `WorkDetail.java` (+ `provenance` last), `WorkController.java`, `web/src/main/resources/static/api/openapi.yaml`
- Test: `web/src/test/.../ProvenanceBuilderTest.java` (unit), `WorkControllerIT.java` (one end-to-end case)

Roles: `metadata` for `meta_layer`; `abstract` for the layer named by `abstract_jats_source` or `abstract_source` when it
is a harvest layer (map the stored values to layers by reading their CHECK lists in V1 and later migrations); else the
top-level `abstractSource` gets the label (e.g. "SciELO"); `fulltext` for the layer of the retained/best content
route when it is a layer (EUROPEPMC), else the top-level `fulltext` gets the route label (e.g. "PMC").

- [ ] **Step 1: failing tests** — `oneLayerOneLine`, `rolesFromMetaAbstractAndContent`, `topUpAbstractIsTopLevel`,
  `contentRouteNotALayerIsTopLevel`, `layerWithoutIdentifierHasNoUrl`, `noSightingsEmptyLayers`,
  `orderedByFirstSeen`; IT `workDetailCarriesProvenance`.
- [ ] **Step 2–4:** `$TMPDIR/m.sh -pl web -am verify -Dtest=ProvenanceBuilderTest -Dit.test=WorkControllerIT -Dsurefire.failIfNoSpecifiedTests=false` and `-Dtest=OpenApiCoverageTest` FAIL → implement → PASS.
- [ ] **Step 5:** commit `feat(web): a work's provenance in the work API`.

### Task 2: "Sources" on the work page

**Files:**
- Modify: `frontend/src/api.ts` (types), `frontend/src/pages/WorkPage.tsx`
- Create: `frontend/src/components/WorkSources.tsx` (label + popover)
- Test: `frontend/src/pages/WorkPage.test.tsx` (or `WorkSources.test.tsx`)

- [ ] **Step 1: failing tests** — `showsSourcesWithRolesAndLinks`, `noLinkWithoutUrl`, `hiddenWithoutLayers`,
  `topLevelAbstractAndFulltextShown`, `rendersInNewspaperDesign`.
- [ ] **Step 2–4:** `cd frontend && npm test -- WorkPage WorkSources` FAIL → implement → PASS; `npm run build`.
- [ ] **Step 5:** commit `feat(frontend): a Sources label on the work page`.

### Task 3: Docs

- Modify: `CLAUDE.md` (public API: `/api/works/{id}` carries `provenance`), the spec status line.
- [ ] Full build `$TMPDIR/m.sh verify -Dfailsafe.runOrder=alphabetical`, `cd frontend && npm test && npm run build`;
  commit `docs: work provenance`.
