-- A work whose names were read from its title alone (no abstract, no full text) was stored as ABSTRACT_ONLY and shown
-- as "Abstract". It gets its own text level, TITLE_ONLY (ResolveContentHandler sets it from now on). The works already
-- stored are reclassified from the abstract columns they hold, the same test as AbstractRoute.hasAbstract: no fetch.
-- names_text_level and pending_text_level of such a work were built from the title too, since it has no abstract now.
ALTER TABLE work DROP CONSTRAINT work_text_level_check,
  DROP CONSTRAINT work_names_text_level_check,
  DROP CONSTRAINT work_pending_text_level_check;

UPDATE work SET text_level = CASE WHEN text_level = 'ABSTRACT_ONLY' THEN 'TITLE_ONLY' ELSE text_level END,
  names_text_level = CASE WHEN names_text_level = 'ABSTRACT_ONLY' THEN 'TITLE_ONLY' ELSE names_text_level END,
  pending_text_level = CASE WHEN pending_text_level = 'ABSTRACT_ONLY' THEN 'TITLE_ONLY' ELSE pending_text_level END
WHERE 'ABSTRACT_ONLY' IN (text_level, names_text_level, pending_text_level)
  AND COALESCE(abstract, '') !~ '\S' AND COALESCE(abstract_jats, '') !~ '\S';

ALTER TABLE work
  ADD CONSTRAINT work_text_level_check CHECK (text_level IN ('FULLTEXT','ABSTRACT_ONLY','TITLE_ONLY','NO_TEXT')),
  ADD CONSTRAINT work_names_text_level_check
    CHECK (names_text_level IN ('FULLTEXT','ABSTRACT_ONLY','TITLE_ONLY','NO_TEXT')),
  ADD CONSTRAINT work_pending_text_level_check
    CHECK (pending_text_level IN ('FULLTEXT','ABSTRACT_ONLY','TITLE_ONLY','NO_TEXT'));
