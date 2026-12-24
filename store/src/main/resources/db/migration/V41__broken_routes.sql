-- V41: BROKEN routes are verified again by themselves, and the admins are told (docs/harvest.md, "Broken routes").

-- ROUTES_BROKEN: the routes of one host that became BROKEN on one day.
ALTER TABLE admin_notice DROP CONSTRAINT admin_notice_kind_check;
ALTER TABLE admin_notice ADD CONSTRAINT admin_notice_kind_check CHECK (kind IN ('LAYER_FAILING','LAYER_RECOVERED',
  'LAYER_STILL_FAILING','ROUTE_RESTART_CAP','REGISTRATIONS_WAITING','PDF_STORE_FULL',
  'HTML_ADAPTER_BROKEN','HTML_ADAPTER_QUIET','SEARCH_DISK_LOW','SEARCH_SCALE_TEST',
  'LICENCE_PAGE_CHANGED','LICENCE_PAGE_UNREACHABLE','CHALLENGE_UNSOLVED','ROUTES_BROKEN'));

-- broken_at: when the route became BROKEN (null while it is not). broken_checks: how often it was verified again by
-- itself since it last harvested; the interval grows with it, also when a route passes and breaks again.
ALTER TABLE source_route ADD COLUMN broken_at timestamptz;
ALTER TABLE source_route ADD COLUMN broken_checks smallint NOT NULL DEFAULT 0;
-- when the routes broke that are BROKEN today is not known: at the earliest when they were created
UPDATE source_route SET broken_at = created WHERE status = 'BROKEN';
