-- Up/down state of the external services the indexer relies on, one row per service id. The indexer keeps the state in
-- memory and writes a row on every transition; web only reads it and sets test_requested_at ("Test now").
CREATE TABLE service_status (
  id text PRIMARY KEY,
  name text NOT NULL,
  url text NOT NULL,
  state text NOT NULL DEFAULT 'UNKNOWN' CHECK (state IN ('UP','DOWN','UNKNOWN')),
  since timestamptz,
  last_ok_at timestamptz,
  last_failure_at timestamptz,
  last_error text,
  next_try timestamptz,             -- while DOWN: when the next request is let through
  hold_seconds integer NOT NULL,
  test_requested_at timestamptz,    -- set by web, cleared by the indexer
  tested_at timestamptz,
  test_result text,
  in_register boolean NOT NULL DEFAULT true);

-- requests refused at once because their service was known to be down
ALTER TABLE http_stats ADD COLUMN fail_fast bigint NOT NULL DEFAULT 0;
