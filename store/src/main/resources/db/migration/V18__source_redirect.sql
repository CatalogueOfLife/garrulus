-- Journal merge: a journal merged into another is deleted; its id redirects to the survivor. No FK on from_id (that row
-- is gone); the redirects of a removed target are repointed to the new survivor before it is deleted, so the table holds
-- no chains, and ON DELETE CASCADE only drops the redirects of a survivor that is itself deleted.
CREATE TABLE source_redirect (
  from_id bigint PRIMARY KEY,
  to_id bigint NOT NULL REFERENCES source ON DELETE CASCADE,
  merged_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX source_redirect_to_idx ON source_redirect (to_id);
