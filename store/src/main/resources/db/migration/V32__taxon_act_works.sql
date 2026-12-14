-- Papers with a nomenclatural act on a name under the taxon (the work's own acts, outside the references), for the taxon
-- tree's "has acts" view. Filled by the nightly REBUILD_STATS; until then every count is 0.
ALTER TABLE taxon_stats ADD COLUMN act_works integer NOT NULL DEFAULT 0;
ALTER TABLE source_taxon_stats ADD COLUMN act_works integer NOT NULL DEFAULT 0;
