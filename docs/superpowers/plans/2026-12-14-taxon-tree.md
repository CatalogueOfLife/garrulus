# Taxon tree Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A COL taxon tree with paper counts on the search page and the journal page, opening at the lowest common
root; the focus taxon filters the papers; only the path to the focus and its children are shown.

**Architecture:** The nightly `REBUILD_STATS` also fills `taxon_node` (parent, name, rank of every taxon of the current
release's matches) and `source_taxon_stats` (works per journal and taxon). A public `GET /api/stats/taxa` reads them and
`taxon_stats` (years) and answers the path and children; the SPA draws them in the work page's tree style and sets the
existing `taxon` filter.

**Tech Stack:** Spring Boot 4.1, MyBatis, Flyway (Postgres 19), Testcontainers ITs; React/Mantine, vitest + msw.

**Spec:** `docs/superpowers/specs/2026-12-14-taxon-tree-design.md`

## Global Constraints

- Migration `V31__taxon_tree.sql`; never edit older ones. `web` validates the schema.
- Counts: works `INDEXED` or `NOTIFIED`, names `NOT only_reference`, every id on `work_name.taxon_path` (as `taxon_stats`).
- No live counting under other filters: the endpoint reads only `taxon_stats`, `source_taxon_stats`, `taxon_node`.
- `source` together with `yearFrom`/`yearTo` is a 400.
- Children: first 20 by works desc, then name; `all=true` returns every child; `childrenTotal` always the full number.
- Several top nodes: the path starts with `{"id":null,"name":"All","rank":null,"works":null}`.
- New public GET in `openapi.yaml` (`OpenApiCoverageTest`); `CLAUDE.md` public API section updated.
- Colours and type only from existing tokens and `work.module.css` / `list.module.css` classes.
- Commit on main, only the task's files; no Claude mention in commits.

## Review Focus

1. A focus taxon that is a synonym id or unknown to `taxon_node`: 404, and the page offers to clear it.
2. A focus above the common root (picked from the search sidebar's taxon picker): the path runs from the top to it.
3. A journal with names in two kingdoms: root "All", kingdoms as children.
4. Matches of an older release in `name_match`: not in `taxon_node`.
5. A path chain where the single child holds fewer papers than its parent (papers naming the parent itself): the
   descent stops there.

---

### Task 1: Tables and nightly rebuild

**Files:** Create `store/src/main/resources/db/migration/V31__taxon_tree.sql`,
`store/src/main/java/org/catalogueoflife/garrulus/store/stats/TaxonTreeMapper.java` + `.xml`,
`TaxonCount.java`; modify `StatsMapper.java/.xml` (`rebuildTaxonNodes`, `rebuildSourceTaxonStats`),
`indexer/.../stats/RebuildStatsHandler.java`. Test: `store/src/test/.../stats/TaxonTreeMapperIT.java`.

**Interfaces (produces):**
- `record TaxonCount(@Nullable String id, String name, @Nullable String rank, @Nullable Long works)`
- `TaxonTreeMapper.children(@Nullable String parent, @Nullable Long source, @Nullable Integer yearFrom, @Nullable Integer yearTo) -> List<TaxonCount>` (works > 0, sorted)
- `TaxonTreeMapper.path(String id, source, yearFrom, yearTo) -> List<TaxonCount>` (the taxon and its ancestors, root first; empty for an unknown id)

- [ ] Failing IT: `nodesComeFromTheCurrentReleaseWithoutSynonyms`, `childrenCountedOverAllYearsOrAYearRange`,
  `childrenOfAJournal`, `pathRunsFromTheTopToTheTaxon`.
- [ ] Implement V31 (`taxon_node (id PK, parent_id, name, rank)` + parent index; `source_taxon_stats (source_id
  REFERENCES source ON DELETE CASCADE, taxon_id, works, PK(source_id, taxon_id))`), the rebuilds and reads; call both
  rebuilds inside the handler's stats transaction.
- [ ] `mvn -B -pl store -am verify -Dit.test=TaxonTreeMapperIT` and `-pl indexer -Dit.test=RebuildStatsHandlerIT` PASS; commit.

### Task 2: `GET /api/stats/taxa`

**Files:** modify `web/.../public_/StatsController.java`, `openapi.yaml`; test `StatsControllerIT` (or a new
`TaxonTreeControllerIT`).

- [ ] Failing IT: `opensAtTheLowestCommonRoot`, `focusShowsItsPathAndChildren`, `severalKingdomsStartWithAll`,
  `sourceWithYearIs400`, `unknownTaxonIs404`, `firstTwentyChildrenUnlessAll`, `descentStopsWhenTheChildHoldsFewer`.
- [ ] Implement; PASS with `OpenApiCoverageTest`; commit.

### Task 3: The tree in the SPA

**Files:** create `frontend/src/components/TaxonTreeFacet.tsx` + test; modify `api.ts`, `FilterSidebar.tsx`,
`SearchPage.tsx`, `SourcePage.tsx` (+ tests), `ui/work.module.css`; `CLAUDE.md`.

- [ ] Failing tests: the path line and children with counts; a child click and a path click call `onFocus`; "Show all";
  404 offers "Show all taxa"; search sidebar hides the tree with other filters and keeps it with a year or a journal;
  journal page sends `taxon` with the list and hides feed and follow.
- [ ] Implement; `npm test`, `npx tsc --noEmit`, `npm run build` PASS; commit.
