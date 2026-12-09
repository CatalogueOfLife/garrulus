-- M6d: the journal's homepage (feed autodiscovery), the HTTP validators of a feed route (conditional GET), an opt-out
-- note on a route, and the robots.txt / TDM state of the hosts the crawler reads (ADR-0013).
ALTER TABLE source ADD COLUMN homepage text;
ALTER TABLE source ADD COLUMN homepage_set_by text CHECK (homepage_set_by IN ('ADMIN'));

ALTER TABLE source_route ADD COLUMN http_etag text;
ALTER TABLE source_route ADD COLUMN http_last_modified text;
ALTER TABLE source_route ADD COLUMN opt_out text;

CREATE TABLE crawl_host (
  host_key text PRIMARY KEY,
  robots_status integer,
  robots_body text,
  robots_fetched_at timestamptz,
  content_signal text,
  tdm_reserved_at timestamptz,
  search_refused boolean NOT NULL DEFAULT false,
  modified timestamptz NOT NULL DEFAULT now()
);
