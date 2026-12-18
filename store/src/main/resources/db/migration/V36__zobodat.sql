-- ZOBODAT (docs/superpowers/specs/2026-12-18-zobodat-route-design.md). The series tables of the series index job are
-- added to this file by their own task; it starts with the notice kind of the Anubis exchange.

-- CHALLENGE_UNSOLVED: a consented host's bot challenge (garrulus.http.challenge-hosts) that Garrulus could not answer.
ALTER TABLE admin_notice DROP CONSTRAINT admin_notice_kind_check;
ALTER TABLE admin_notice ADD CONSTRAINT admin_notice_kind_check CHECK (kind IN ('LAYER_FAILING','LAYER_RECOVERED',
  'LAYER_STILL_FAILING','ROUTE_RESTART_CAP','REGISTRATIONS_WAITING','PDF_STORE_FULL',
  'HTML_ADAPTER_BROKEN','HTML_ADAPTER_QUIET','SEARCH_DISK_LOW','SEARCH_SCALE_TEST',
  'LICENCE_PAGE_CHANGED','LICENCE_PAGE_UNREACHABLE','CHALLENGE_UNSOLVED'));
