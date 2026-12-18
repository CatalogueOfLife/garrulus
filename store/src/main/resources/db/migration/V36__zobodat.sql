-- ZOBODAT (docs/archive/specs/2026-12-18-zobodat-route-design.md, docs/adr/0017-zobodat.md): the notice kind of the
-- Anubis exchange, the origin of a journal made from a series, the series index of the ZOBODAT_SERIES job, and the
-- sampling back-off of a journal that cannot be measured yet (its ZOBODAT route waits for verification or the switch).

-- CHALLENGE_UNSOLVED: a consented host's bot challenge (garrulus.http.challenge-hosts) that Garrulus could not answer.
ALTER TABLE admin_notice DROP CONSTRAINT admin_notice_kind_check;
ALTER TABLE admin_notice ADD CONSTRAINT admin_notice_kind_check CHECK (kind IN ('LAYER_FAILING','LAYER_RECOVERED',
  'LAYER_STILL_FAILING','ROUTE_RESTART_CAP','REGISTRATIONS_WAITING','PDF_STORE_FULL',
  'HTML_ADAPTER_BROKEN','HTML_ADAPTER_QUIET','SEARCH_DISK_LOW','SEARCH_SCALE_TEST',
  'LICENCE_PAGE_CHANGED','LICENCE_PAGE_UNREACHABLE','CHALLENGE_UNSOLVED'));

-- ZOBODAT_SERIES: a journal created from a ZOBODAT series has origin ZOBODAT
ALTER TABLE source DROP CONSTRAINT source_origin_check;
ALTER TABLE source ADD CONSTRAINT source_origin_check CHECK (origin IN ('SEED_TOPIC','SEED_LIST','DISCOVERED','MANUAL',
  'DOAJ','PKP_BEACON','PLAZI','COL_REFERENCES','BLR','REGISTERED','FEED','ZOBODAT'));

-- The publication series of zobodat.at (series index and series pages, read weekly by ZOBODAT_SERIES). A series that
-- disappears from the index keeps its row (last_seen stops). source_id is the journal the series is mapped to (a journal
-- merge moves it to the survivor; deleting a journal detaches it). volumes is the list read from the series page, newest
-- first, [{"id","label","year","title"}]; newest_year and oldest_year are the years seen (further pages are read only
-- while the page's last volume is not before garrulus.first-year, so oldest_year is not the series' first year).
-- read_at: when the series page was last read (null: only listed in the index so far). outcome: how the journal was
-- found: ISSN, SERIES (mapped before), TITLE, NEW (created), NO_VOLUMES (no journal), GONE (the page answered 404).
-- error: why the last attempt to read the page failed (the run went on), cleared by the next good read.
-- cease_proposed: the newest volume is before garrulus.first-year (the admin list proposes CEASE for an ACTIVE journal).
-- admin_set: an admin moved or detached the series (PUT /api/admin/sources/{id}/zobodat-series): ZOBODAT_SERIES never maps it again,
-- a detached one (source_id null) is not read at all, until the admin resets it.
CREATE TABLE zobodat_series (
  series_id integer PRIMARY KEY,
  title text NOT NULL,
  issns text[] NOT NULL DEFAULT '{}',
  homepage text,
  volumes jsonb NOT NULL DEFAULT '[]',
  newest_year smallint,
  oldest_year smallint,
  source_id bigint REFERENCES source ON DELETE SET NULL,
  outcome text CHECK (outcome IN ('ISSN','SERIES','TITLE','NEW','NO_VOLUMES','GONE')),
  cease_proposed boolean NOT NULL DEFAULT false,
  first_seen timestamptz NOT NULL DEFAULT now(),
  last_seen timestamptz NOT NULL DEFAULT now(),
  read_at timestamptz,
  last_changed timestamptz NOT NULL DEFAULT now(),
  error text,
  admin_set boolean NOT NULL DEFAULT false
);
CREATE INDEX zobodat_series_source_idx ON zobodat_series (source_id);

-- Sampling: a journal that could not be measured (an unverified or switched-off HTML route of its own, no PDF text to be
-- had) gets no sample row and is not due again before sample_unmeasured_until (14 days on); a stored sample clears it.
ALTER TABLE source ADD COLUMN sample_unmeasured_until timestamptz;
