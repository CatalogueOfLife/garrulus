-- Licence values the indexer met and could not map to a licence code (work.license and content.license hold codes):
-- one row per origin (CROSSREF, OAI, JATS, PMC) and value, counted, with the first record that carried it, so an
-- admin sees which strings to map next. Values are trimmed, whitespace collapsed and cut to 300 characters; copyright
-- statements are counted as one value. At most 2000 values per origin are kept (more only add to known ones).
CREATE TABLE licence_unmapped (
  origin text NOT NULL,
  value text NOT NULL,
  seen bigint NOT NULL,
  first_seen timestamptz NOT NULL DEFAULT now(),
  last_seen timestamptz NOT NULL DEFAULT now(),
  example text,
  PRIMARY KEY (origin, value)
);
