-- The taxon tree (2026-12-14, docs/superpowers/specs/2026-12-14-taxon-tree-design.md), both filled by REBUILD_STATS.
-- Every taxon of the current release's matches with its parent, name and rank; synonyms are no nodes.
CREATE TABLE taxon_node (id text PRIMARY KEY, parent_id text, name text NOT NULL, rank text);
CREATE INDEX taxon_node_parent_idx ON taxon_node (parent_id);

-- Listed works per journal and taxon (itself or any ancestor on work_name.taxon_path, outside the references), all years.
CREATE TABLE source_taxon_stats (source_id bigint NOT NULL REFERENCES source ON DELETE CASCADE, taxon_id text NOT NULL,
  works integer NOT NULL, PRIMARY KEY (source_id, taxon_id));
