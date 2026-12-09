-- M6d phase 4: the admin's site lookups (what a journal site offers: feeds, routes, the journal it belongs to), the
-- outcome of the feed autodiscovery per followed journal, and the daily measure of the feed layer's lead over
-- Crossref and OpenAlex (ADR-0013).
CREATE TABLE site_lookup (
  id bigserial PRIMARY KEY,
  url text NOT NULL,
  url_norm text NOT NULL,
  requested_by bigint,
  created timestamptz NOT NULL DEFAULT now(),
  started timestamptz,
  finished timestamptz,
  state text NOT NULL DEFAULT 'QUEUED' CHECK (state IN ('QUEUED','RUNNING','DONE','FAILED')),
  reason text,
  result jsonb
);
CREATE INDEX site_lookup_url_norm_idx ON site_lookup (url_norm, created);

-- the last feed discovery of a followed journal; a fold moves nothing, the loser's row goes with it
CREATE TABLE source_feed_discovery (
  source_id bigint PRIMARY KEY REFERENCES source ON DELETE CASCADE,
  run_at timestamptz NOT NULL,
  outcome text NOT NULL CHECK (outcome IN ('ROUTE_ADDED','NO_FEED','NONE_BELONGS','UNCONFIRMED','REFUSED','NO_HOMEPAGE')),
  candidates jsonb NOT NULL DEFAULT '[]'
);

-- per day: LIVE works of the 28 days up to it that the feed layer saw before Crossref and OpenAlex (hours ahead:
-- median, 90th percentile) and those only the feed saw for 14 days or more
CREATE TABLE feed_lead (
  day date PRIMARY KEY,
  works integer NOT NULL,
  median_hours double precision,
  p90_hours double precision,
  only_feed integer NOT NULL
);
