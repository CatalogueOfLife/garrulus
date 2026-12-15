# Follow state and journal levels

ADR-0009 amendment "Following and levels".

- `indexer` follow state and journal levels (2026-12-13, ADR-0009 amendment "Following and levels", spec
  `docs/archive/specs/2026-12-13-journal-levels-design.md`; V26 to V28). **Two separate things.** `source.tier` is only the
  follow state, `FOLLOWED`, `CANDIDATE` or `EXCLUDED` (V26 rewrote `CORE`/`BROAD` to `FOLLOWED`, also
  `source_registration.tier_at_identification`, and removed the `tier` key from every follow's filters): it is the only thing
  that decides harvesting, so every check that read `CORE`/`BROAD` reads `= 'FOLLOWED'`. `source.level` describes a journal and is measured, never set by the follow state: `TAXONOMIC`,
  `SPECIES`, `BROAD`, `NONE` or null (never measured). Rules, the first met wins: `TAXONOMIC` acts in at least 5% of works
  (`garrulus.levels.taxonomic-act-share`, 0.05); `SPECIES` at least 1.0 species-level name per work (`species-names`);
  `BROAD` at least 0.1 names of any rank but OTU per work (`broad-names`; genera and families count, so a fossil journal is
  BROAD; 2026-12-14, was 0.2 species-level names); else `NONE`. Thresholds compare as floats (1 act in 20 works meets 0.05, and a figure
  read back from the column gives the same level). `LevelProperties` is the one reader of `garrulus.levels.*`
  (env `GARRULUS_LEVELS_*`, five rows in the README; `min-works` 20, `min-articles` 5); `web` reads `min-articles` and
  `taxonomic-act-share` (same defaults) for the calibration. They replace `garrulus.admin.proposals.candidate-*`.
  - Figures: species-level names count when `BINOMIAL`, `TRINOMIAL` or `ABBREVIATED` (`name_string.kind`, the `NameKind` name;
    uninomials, `INFRAGENERIC` and `OTU` do not), names of any rank when not `OTU` (V30 `source.names_per_work`, the sample's
    `names_per_article`), both once per work (distinct name string in the index, distinct text in a sample), and only in
    the title or abstract outside the references (`work_name.in_title OR in_abstract`, not `only_reference`); an act counts when a
    mention with an act type stands in a `TITLE` or `ABSTRACT` block (not `work.has_acts`, which also counts the body). So the
    index and a sample measure the same thing. Stored on `source`: `level`, `level_set_by` (`MEASURED` default, `ADMIN`),
    `level_measured_at`, `species_per_work`, `names_per_work`, `act_share`, `level_works` (works or articles counted), `level_basis` (`INDEX` or
    `SAMPLE`); `source_sample.species_per_article`. V28 dropped `journal_type`, `name_density`, `act_rate` and the
    `TAXONOMIC_ACT_RATE` rule (a journal is no longer TAXONOMIC because its tier was CORE).
  - Writers (`SourceMapper.writeLevel`, the level `CASE` runs only while `level_set_by = 'MEASURED'`; a pinned journal still gets
    its figures): `CATEGORISE_SOURCES` (nightly after `REBUILD_STATS`; keeps taxgroups, codes and disciplines) writes
    `INDEX` levels for every followed journal with at least `min-works` `INDEXED` works of the last 3 years (`levelBase`;
    CEASED ones too); `SAMPLE_SOURCE` writes a `SAMPLE` level from a new sample of at least `min-articles` articles (act share =
    share of articles with an act) for any candidate and for a followed journal with fewer than `min-works` such works; a smaller
    sample leaves the level, and a sample of a 20-work journal never overwrites its index level. After the index levels,
    `CATEGORISE_SOURCES` also works out every `SAMPLE`-based level again from that journal's newest usable sample (at least
    `min-articles` articles, both figures; `sampleLevelBase`), so a threshold change reaches them the next night without
    sampling again. Not measured: `level` stays as it
    was (null for a journal never measured). Leaving or never entering FOLLOWED keeps the level (a candidate's is its proposal,
    an excluded one's history); a pin stays whatever the follow state.
  - Pinning (admin): PATCH `{"level":"TAXONOMIC|SPECIES|BROAD|NONE"}` (any case; sets `level_set_by` ADMIN) and
    `{"releaseLevel":true}` (back to MEASURED, the level kept until the next measurement); both together is a 400; the journal page
    has "Pin level" and "Release pin".
  - The paid OpenAlex TEI route (`OpenAlexTeiRoute`) runs for a followed journal with `level = 'TAXONOMIC'` (was: tier CORE).
    A journal without a level, or one that falls below TAXONOMIC, gets none from then on; works already resolved are not
    resolved again. The follow check stays because a candidate's level is only a proposal.
  - Public: a repeatable `level` filter and facet on `/api/works`, `/api/sources`, the public feeds and a follow's filters
    (see public-api.md); `tier` and `journalType` are gone there (a follow filter with either key is a 400).
  - Levels need no hand step: the nightly `REBUILD_STATS` (04:30 UTC, not behind the harvest switch) chains
    `CATEGORISE_SOURCES` (index-based levels), and the nightly `SampleScheduler` (behind the harvest switch and
    `GARRULUS_CANDIDATES_SAMPLING_ENABLED`) re-samples journals whose newest sample has no species count, up to
    `sample-per-night` (200; candidates first, then small followed journals; some fall through to OpenAlex, so its daily
    budget applies). To speed it up, only with Markus's go-ahead: `SAMPLE_FOLLOWED {"tier":"FOLLOWED","limit":5000}` and
    `{"tier":"CANDIDATE","limit":5000}` at `BACKGROUND`.
