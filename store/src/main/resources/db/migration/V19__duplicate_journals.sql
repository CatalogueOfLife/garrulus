-- Duplicate journals: OpenAlex ids that are aliases of a kept journal, and pairs of journals an admin marked "not
-- duplicates".
--
-- source_openalex_alias: an OpenAlex source id that names the same journal as source_id (OpenAlex lists it as its own
-- source) but is not the journal's own source.openalex_id. An id is never both an alias and a source.openalex_id: the
-- writers look the holder up through SourceMapper.findByOpenalexId (no trigger). Aliases go with their journal (a merge
-- moves them) and are deleted with it.
CREATE TABLE source_openalex_alias (
  openalex_id text PRIMARY KEY,
  source_id bigint NOT NULL REFERENCES source ON DELETE CASCADE,
  added_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX source_openalex_alias_source_idx ON source_openalex_alias (source_id);

-- source_distinct: an unordered pair of journals marked as not duplicates (stored as a < b), so the possible-duplicates
-- list stops offering it.
CREATE TABLE source_distinct (
  a bigint NOT NULL REFERENCES source ON DELETE CASCADE,
  b bigint NOT NULL REFERENCES source ON DELETE CASCADE,
  marked_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (a, b),
  CHECK (a < b)
);
CREATE INDEX source_distinct_b_idx ON source_distinct (b);
