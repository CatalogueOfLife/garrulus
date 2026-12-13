# Journal levels: following and describing a journal apart

Status: built (2026-12-13), documented in `CLAUDE.md` ("follow state and journal levels") and ADR-0009. After the deploy,
each step with Markus's go-ahead: `CATEGORISE_SOURCES {}` once, then `SAMPLE_FOLLOWED {"tier":"FOLLOWED","limit":5000}`
and `{"tier":"CANDIDATE","limit":5000}` at BACKFILL.

Was: approved in conversation with Markus on 2026-12-13, written up for planning.

Superseded in part (2026-12-14): `BROAD` now counts names of any rank but OTU, at least 0.1 per work, not species-level
names; see `docs/superpowers/specs/2026-12-14-history-last-and-broad-names-design.md` and the ADR-0009 amendment of that
day.

## Why

Garrulus has two classifications of a journal that mean nearly the same thing:

- **Tier** `CORE` / `BROAD` (plus `CANDIDATE`, `EXCLUDED`): set by the monthly OpenAlex seeding from topic shares (CORE: at
  least 20 works and 30% with a taxonomy topic; BROAD: at least 30 and 50% with a wider biodiversity topic), changed by admins.
  It decides whether a journal is harvested (CORE and BROAD are), and the paid OpenAlex TEI route runs only for CORE.
  Otherwise the two behave the same.
- **Journal type** `TAXONOMIC` / `GENERAL`: written nightly by `CATEGORISE_SOURCES` (TAXONOMIC with an act rate of at
  least 0.10 or when the tier is CORE), a public filter on works and journals, and a follow filter.

Every CORE journal is TAXONOMIC by definition, so the two blur, and the admin proposals built on them (PROMOTE, DEMOTE,
candidate CORE/BROAD) cannot be explained to anyone. Markus wants clear definitions.

## What

Two separate things:

1. **Following** is the admin's decision and the only thing that decides harvesting: a journal is `FOLLOWED`, a
   `CANDIDATE` or `EXCLUDED`.
2. **The level** describes a followed journal and is measured, not set: `TAXONOMIC`, `SPECIES` or `BROAD`. Visitors filter
   works and journals by it. An admin can pin it by hand. Later, if a resource runs short, tasks may be prioritised by it
   (not part of this work).

### The levels

Measured over a journal's works, checked top down; the first rule met wins:

| Level | Label | Rule |
|---|---|---|
| `TAXONOMIC` | Taxonomic | acts in at least 5% of works |
| `SPECIES` | Species | at least 1 species-level name per work on average |
| `BROAD` | Broad | at least 0.2 species-level names per work on average |
| `NONE` | (none) | measured, below all three |

- **Acts** count the same way as names: a work counts when an act marker stands in its title or abstract (a mention
  with an act type in a `TITLE` or `ABSTRACT` block), not when the act is only in the full text, so index and sample
  measure the same thing (our call; `work.has_acts` also counts body acts and is not used for this).
- **Species-level names** are the finder's `BINOMIAL`, `TRINOMIAL` and `ABBREVIATED` kinds (`NameKind`, stored as
  `name_string.kind`). Uninomials (genera, families, and the place names and words the finder sometimes takes for one),
  `INFRAGENERIC` and `OTU` do not count. A name counts once per work, distinct by name string in the index and by the
  name's text in a sample, as `names_per_article` counts today.
- **Where the numbers come from.** A followed journal: its indexed works (`INDEXED`) of the last 3 years, names outside the
  references **in the title or the abstract** (`work_name.in_title OR in_abstract`, not `only_reference`), from at least
  20 works. A candidate, or a followed journal with fewer than 20 such works: its newest sample of at least 5 articles
  (the sample reads titles and abstracts). Counting only title and abstract in the index (our call) makes both sources
  measure the same thing, so one set of numbers serves both; full text would inflate the index figures (a typical CORE
  journal has 6.1 names per work with full text against 1.5 per sampled article).
- **Not measured** (no sample of 5 articles, fewer than 20 works): `level` stays as it was; a journal never measured has
  no level (null).
- **Leaving or never entering FOLLOWED** keeps the level as last measured (a candidate's level is its proposal; an
  excluded journal's level is history). A pin stays with the journal whatever its follow state.
- **Pinning:** `level_set_by` `MEASURED` (default) or `ADMIN`. A pinned level is never overwritten by a measurement; the
  measured figures are still stored and shown. The admin can release the pin.
- **Thresholds** are properties of the indexer (the one writer): `garrulus.levels.taxonomic-act-share` (0.05),
  `garrulus.levels.species-names` (1.0), `garrulus.levels.broad-names` (0.2), `garrulus.levels.min-works` (20),
  `garrulus.levels.min-articles` (5). They replace `garrulus.admin.proposals.candidate-*` in `web`.

### Proposals (admin only, never applied)

The level replaces every existing proposal (`PROMOTE`, `DEMOTE`, candidate `CORE`/`BROAD`/`EXCLUDE`):

- A **candidate** with a measured level `TAXONOMIC`, `SPECIES` or `BROAD`: proposal `FOLLOW` (the list shows the level).
- A **candidate** measured `NONE`: proposal `EXCLUDE`.
- A **followed** journal measured `NONE` (by its works or, under 20 works, its sample): proposal `UNFOLLOW`, flagged for
  the admin, who chooses candidate or excluded.
- The Journals page's proposal filter, bulk actions ("Follow", "Exclude", "Make candidate"; ticked rows or the whole
  filter as now) and the sample calibration move to these terms. The calibration shows, per follow state, the
  distribution of species-level names per work and the share with acts, so the thresholds can be checked.

## Data

- `source.tier` keeps the follow state only: values `FOLLOWED`, `CANDIDATE`, `EXCLUDED` (CHECK changed);
  `tier_set_by` unchanged. Migration: `CORE`, `BROAD` → `FOLLOWED`.
- New `source.level` (`TAXONOMIC`, `SPECIES`, `BROAD`, `NONE`, null), `source.level_set_by` (`MEASURED`, `ADMIN`),
  `source.level_measured_at`, and the figures it was measured from: `source.species_per_work`, `source.act_share`,
  `source.level_works` (works or articles counted) and `source.level_basis` (`INDEX` or `SAMPLE`).
- `source.journal_type`, `source.name_density` and `source.act_rate` are dropped, with the `TAXONOMIC_ACT_RATE` rule and
  every reader of them.
- `source_sample` gains `species_per_article` (distinct species-level names per article); `names_per_article` stays
  for the record. Existing samples have no species count: they are re-sampled (`SAMPLE_FOLLOWED` with force and the
  candidates' re-sample, after Markus's go-ahead; some fall through to OpenAlex and its daily budget).
- The migration sets an initial level from nothing it cannot measure: all levels start null, and the first nightly
  measurement after the deploy fills them (index-based ones at once, sample-based ones as the re-samples arrive).

## Behaviour changes

- **Harvesting** checks `tier = 'FOLLOWED'` wherever it checks `CORE` or `BROAD` today (indexer handlers, schedulers,
  rollout, onboarding, routes, discovery, registrations' `COVERED` status, web's PATCH and add forms, SQL).
- **Seeding** (`SourceSeeder`): a journal that passes either of today's CORE or BROAD topic rules is `FOLLOWED`, else
  `CANDIDATE` as now; it sets no level. The `garrulus.seed.*` thresholds stay.
- **The paid OpenAlex TEI route** (today CORE only) runs for level `TAXONOMIC`.
- **Measurement job:** `CATEGORISE_SOURCES` keeps the taxonomic focus (taxgroups, codes) and the disciplines, and now
  writes the level and figures of every followed journal with at least 20 indexed works, unless pinned. `SAMPLE_SOURCE`
  writes the level of the sampled journal from the new sample when that journal has fewer than 20 indexed works (always
  for a candidate), unless pinned.
- **Sampling followed journals:** the nightly `SampleScheduler` also samples followed journals with fewer than 20
  indexed works and no sample of the last 365 days (newly seeded ones especially), within the same per-night cap,
  after registered candidates and before the other candidates (our call; it uses the same routes and budget rules).
- **After the deploy:** `CATEGORISE_SOURCES` is queued once by hand, so index-based levels appear at once; sample-based
  ones follow the re-samples. Empty level filters for a day or two are acceptable (the site is not advertised yet).
- **Public API and web** (no backward compatibility needed: the site has not been advertised): the `tier` and
  `journalType` parameters of `/api/works`, `/api/sources`, the feeds and follows are replaced by a repeatable `level`
  filter and facet; journal items and details carry `level` (null for none) instead of `tier` and `journalType`.
  The filter matches **exact levels** (decided 2026-12-13): `level=SPECIES` gives journals measured `SPECIES` only, and
  repeated values are an OR (`level=TAXONOMIC&level=SPECIES`). `level=none` selects journals with level `NONE` or none
  measured; the facet counts them as `''`, as the taxgroup facet does. Without a level filter every listed work is
  shown, whatever its journal's level.
  Existing follows that filter on `tier` or `journalType` lose that filter in the migration (the keys are removed from
  the subscription's filter JSON; no notice to users). A follow's `level` filter is evaluated against the journal's
  level when the hit is matched, as `tier` is today.
- **TEI:** a journal without a level, or whose level drops below `TAXONOMIC`, gets no paid TEI from then on; works
  already resolved are not resolved again. OpenAPI, README and the
  Protocols page are updated.
- **Frontend**: the works filter sidebar, the follow dialog, the Journals page, the journal page and the About page show
  the level ("Taxonomic", "Species", "Broad") and explain the three rules in one sentence each.
- **Admin pages**: tier shows the follow state; the level is shown with its figures, basis and date, and "Pin level"
  / "Release pin" on the journal page.

## Non-goals

- Prioritising tasks by level (later, when a bottleneck appears).
- Changing how journals are discovered or sampled, or the seeding's topic thresholds.
- Explaining why 57 followed journals with many indexed works got no categorisation figures (seen 2026-12-13, e.g.
  Acta Tropica): the new measurement replaces those figures; if it skips them too, that is investigated then.

## Left to the builder

- Order of the migration steps and how the many `IN ('CORE','BROAD')` sites are found (all of `indexer`, `web`,
  `store` SQL, tests).
- Whether the measurement reads the index in one grouped query or per journal.
- Wording of the About page sentences and admin labels, within the definitions above.
