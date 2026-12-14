-- The taxon tree (2026-12-14, docs/superpowers/specs/2026-12-14-taxon-tree-design.md), both filled by REBUILD_STATS.
-- Every taxon of the current release's matches with its parent, name and rank; synonyms are no nodes.
CREATE TABLE taxon_node (id text PRIMARY KEY, parent_id text, name text NOT NULL, rank text);
CREATE INDEX taxon_node_parent_idx ON taxon_node (parent_id);

-- Listed works per journal and taxon (itself or any ancestor on work_name.taxon_path, outside the references), all years.
-- No foreign key to source: its checks would hold a lock on every journal row until the long stats transaction ends,
-- stalling admin edits and merges (like taxon_stats, the rows of a removed journal go at the next rebuild).
CREATE TABLE source_taxon_stats (source_id bigint NOT NULL, taxon_id text NOT NULL,
  works integer NOT NULL, PRIMARY KEY (source_id, taxon_id));
