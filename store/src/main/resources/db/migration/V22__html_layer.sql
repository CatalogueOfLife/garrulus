-- M6e: the HTML layer (per-journal site adapters). A route's own state and the issues it has read.
CREATE TABLE html_route (
  route_id bigint PRIMARY KEY REFERENCES source_route ON DELETE CASCADE,
  listing_count integer,
  last_visit timestamptz,
  last_new_issue timestamptz,
  failed_visits integer NOT NULL DEFAULT 0);

CREATE TABLE html_issue (
  route_id bigint NOT NULL REFERENCES source_route ON DELETE CASCADE,
  issue_key text NOT NULL,
  label text,
  url text NOT NULL,
  first_seen timestamptz NOT NULL DEFAULT now(),
  last_read timestamptz,
  entries jsonb NOT NULL DEFAULT '{}',          -- entry key -> content hash
  unparsed text[] NOT NULL DEFAULT '{}',        -- candidate keys the adapter could not parse
  PRIMARY KEY (route_id, issue_key));

ALTER TABLE admin_notice DROP CONSTRAINT admin_notice_kind_check;
ALTER TABLE admin_notice ADD CONSTRAINT admin_notice_kind_check CHECK (kind IN ('LAYER_FAILING','LAYER_RECOVERED',
  'LAYER_STILL_FAILING','ROUTE_RESTART_CAP','REGISTRATIONS_WAITING','PDF_STORE_FULL',
  'HTML_ADAPTER_BROKEN','HTML_ADAPTER_QUIET'));
