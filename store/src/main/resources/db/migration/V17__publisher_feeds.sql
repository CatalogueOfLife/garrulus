-- M6d phase 6: publisher feeds. A route of the FEED layer with scope "multi" belongs to a publisher, not to one journal:
-- its source_id is null, and each item is placed on its journal (by ISSN, else journal name). Items of journals nobody
-- follows are counted once per item in layer_unmatched_title, a discovery signal (origin FEED).
ALTER TABLE source_route ALTER COLUMN source_id DROP NOT NULL;
-- coalesce: a FEED route without any scope must fail the check, not pass it as NULL
ALTER TABLE source_route ADD CONSTRAINT source_route_publisher_feed
  CHECK (source_id IS NOT NULL OR (layer = 'FEED' AND coalesce(config->>'scope', '') = 'multi'));
-- (source_id, layer, config) is no uniqueness for source-less routes (NULLs differ): one publisher feed per URL
CREATE UNIQUE INDEX source_route_publisher_url ON source_route ((config->>'url')) WHERE source_id IS NULL;

-- a journal found through a feed (discovery origin FEED)
ALTER TABLE source DROP CONSTRAINT source_origin_check;
ALTER TABLE source ADD CONSTRAINT source_origin_check CHECK (origin IN ('SEED_TOPIC','SEED_LIST','DISCOVERED','MANUAL',
  'DOAJ','PKP_BEACON','PLAZI','COL_REFERENCES','BLR','REGISTERED','FEED'));

-- items of journals no source holds: one row per item (its DOI, else its normalised URL), so a feed polled every
-- 3 hours counts each item once
CREATE TABLE layer_unmatched_title (
  layer text NOT NULL,
  item_key text NOT NULL,
  title_key text NOT NULL,
  journal text NOT NULL,
  issn text,
  first_seen timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (layer, item_key)
);
CREATE INDEX layer_unmatched_title_key_idx ON layer_unmatched_title (layer, title_key);
