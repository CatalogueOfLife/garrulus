-- The level of a followed journal (journal levels, 2026-12-13): how taxonomic it is, measured by the indexer from its
-- indexed works (INDEX) or, for a candidate or a journal with few works, from its newest sample (SAMPLE). An admin may
-- pin a level (level_set_by ADMIN): a measurement then writes the figures but never the level. A journal never
-- measured has no level. The old name_density, act_rate and journal_type columns go with a later migration.
ALTER TABLE source
  ADD COLUMN level text CHECK (level IN ('TAXONOMIC', 'SPECIES', 'BROAD', 'NONE')),
  ADD COLUMN level_set_by text NOT NULL DEFAULT 'MEASURED' CHECK (level_set_by IN ('MEASURED', 'ADMIN')),
  ADD COLUMN level_measured_at timestamptz,
  ADD COLUMN species_per_work real,
  ADD COLUMN act_share real,
  ADD COLUMN level_works integer,
  ADD COLUMN level_basis text CHECK (level_basis IN ('INDEX', 'SAMPLE'));

-- distinct species-level names (binomial, trinomial, abbreviated) per article, the mean over the sample
ALTER TABLE source_sample ADD COLUMN species_per_article real;
