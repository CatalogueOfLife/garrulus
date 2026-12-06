-- The work lists (the front page, journal, taxon and name pages) sort newest first. Some deposits are dated ahead: a
-- placeholder dated 2036, issues dated months before they appear. Sorted by that date they headed the front page until
-- then. A work's list date is its publication date, but never later than the (UTC) day Garrulus first saw it; an
-- undated work has none and stays last. The list still shows the date as deposited.
CREATE FUNCTION work_list_date(published date, first_seen timestamptz) RETURNS date
  LANGUAGE sql IMMUTABLE PARALLEL SAFE AS
  $$ SELECT CASE WHEN published > (first_seen AT TIME ZONE 'UTC')::date THEN (first_seen AT TIME ZONE 'UTC')::date
                 ELSE published END $$;

-- The list's order (SearchMapper.search): the unfiltered list (the front page) reads its first entries instead of
-- sorting every listed work, which took 0.6 s at 270,000 works.
CREATE INDEX work_list_date_idx ON work (work_list_date(publication_date, first_seen_at) DESC NULLS LAST, id DESC)
  WHERE state IN ('INDEXED', 'NOTIFIED');
