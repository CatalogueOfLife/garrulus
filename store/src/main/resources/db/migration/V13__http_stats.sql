-- Where the indexer's outbound time went, one row per limiter key (kind HOST: a host, *.pensoft.net or channel|host) or
-- step (kind STEP: a content route or abstract top-up) and summary period (garrulus.http.stats-interval, 10m), written by
-- HttpStatsLogger and kept 7 days. web shows the last day on the admin Status page (/api/admin/http).
CREATE TABLE http_stats (
  period_start timestamptz NOT NULL,
  period_end timestamptz NOT NULL,
  kind text NOT NULL CHECK (kind IN ('HOST','STEP')),
  key text NOT NULL,
  calls bigint NOT NULL,       -- HOST: requests let through by the limiter; STEP: calls
  hits bigint NOT NULL DEFAULT 0,     -- STEP: calls that found something
  wait_ms bigint NOT NULL DEFAULT 0,  -- HOST: time waited for the host's slot
  max_wait_ms bigint NOT NULL DEFAULT 0,
  time_ms bigint NOT NULL,     -- HOST: time on the wire; STEP: time of the call
  retries bigint NOT NULL DEFAULT 0,
  ok bigint NOT NULL DEFAULT 0, client_errors bigint NOT NULL DEFAULT 0, server_errors bigint NOT NULL DEFAULT 0,
  io_errors bigint NOT NULL DEFAULT 0,
  PRIMARY KEY (period_end, kind, key)
);
