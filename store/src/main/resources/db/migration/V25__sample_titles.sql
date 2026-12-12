-- The titles of a sample's articles, so that an admin judges a candidate (or spots the articles of another journal
-- behind its ISSN) without fetching them again: [{"title","names","act"}], up to 20, newest first, titles only.
ALTER TABLE source_sample ADD COLUMN titles jsonb NOT NULL DEFAULT '[]';
