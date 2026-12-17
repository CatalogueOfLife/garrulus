-- Licence values per work and licence pages managed by admins
-- (docs/superpowers/specs/2026-12-17-licence-values-and-pages-design.md, docs/content.md).

-- Every distinct raw licence value a layer delivered (trimmed, whitespace collapsed, at most 300 characters). code is
-- the interpretation last applied to the works carrying it (null: maps to nothing); page_key is set for a URL whose
-- page is or was a licence page, so a page's values are found without scanning all.
CREATE TABLE licence_value (
  id serial PRIMARY KEY,
  value text NOT NULL UNIQUE,
  code text,
  page_key text,
  interpreted_at timestamptz
);
CREATE INDEX licence_value_page_idx ON licence_value (page_key) WHERE page_key IS NOT NULL;

-- The raw licence values of a work, per layer and in the layer's order; replaced as a whole on each harvest of the
-- layer. work.license stays the interpreted licence and is recomputed from these when an interpretation changes.
CREATE TABLE work_licence (
  work_id bigint NOT NULL REFERENCES work ON DELETE CASCADE,
  layer text NOT NULL,
  ord smallint NOT NULL,
  value_id int NOT NULL REFERENCES licence_value,
  seen timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (work_id, layer, ord)
);
CREATE INDEX work_licence_value_idx ON work_licence (value_id, work_id);

-- LICENCE_APPLY deletes a withdrawn row's blobs only when no kept row references them (ContentMapper.retainedRefs).
CREATE INDEX content_raw_retained_idx ON content (raw_sha256) WHERE retained;
CREATE INDEX content_doc_retained_idx ON content (doc_sha256) WHERE retained;

-- A journal policy page deposited as the licence URL, mapped to a code by an admin. policy_text and policy_hash are
-- the extracted policy as last confirmed (hash null: no baseline yet, the first check stores one); the monthly check
-- suspends a page whose policy changed (its works count as closed until an admin confirms it).
CREATE TABLE licence_page (
  page_key text PRIMARY KEY,
  code text NOT NULL,
  state text NOT NULL DEFAULT 'ACTIVE' CHECK (state IN ('ACTIVE','SUSPENDED')),
  read_url text NOT NULL,
  selector text,
  policy_text text NOT NULL,
  policy_hash text,
  note text,
  confirmed_by text,
  confirmed_at timestamptz,
  created timestamptz NOT NULL DEFAULT now(),
  last_check_at timestamptz,
  last_check_outcome text CHECK (last_check_outcome IN ('SAME','CHANGED','NO_POLICY','UNREACHABLE','BASELINE')),
  last_check_text text,
  last_check_hash text,
  unreachable_since timestamptz,
  suspended_at timestamptz
);

-- What happened to a licence page, by whom: the history git gave licence-pages.tsv. Kept when a page is removed.
CREATE TABLE licence_page_event (
  id bigserial PRIMARY KEY,
  page_key text NOT NULL,
  at timestamptz NOT NULL DEFAULT now(),
  actor text NOT NULL,
  action text NOT NULL CHECK (action IN ('CREATED','CONFIRMED','RECODED','REMOVED','SUSPENDED','BASELINE')),
  old_code text,
  new_code text,
  policy_hash text,
  note text
);
CREATE INDEX licence_page_event_page_idx ON licence_page_event (page_key, at);

-- "Read this page" from the admin UI: the indexer fetches it and extracts the policy (LICENCE_PAGE_READ).
CREATE TABLE licence_page_read (
  id bigserial PRIMARY KEY,
  url text NOT NULL,
  selector text,
  state text NOT NULL DEFAULT 'QUEUED' CHECK (state IN ('QUEUED','RUNNING','DONE','FAILED')),
  reason text,
  final_url text,
  policy_text text,
  policy_hash text,
  requested_by text,
  created timestamptz NOT NULL DEFAULT now(),
  finished timestamptz
);

-- The pages of licence-pages.tsv, read by hand on 2026-12-08 and 2026-12-17; no baseline hash yet.
INSERT INTO licence_page (page_key, code, read_url, policy_text, confirmed_by, confirmed_at, created) VALUES
  ('resar.elpub.ru/jour/about/editorialpolicies', 'cc-by', 'https://resar.elpub.ru/jour/about/editorialPolicies#openAccessPolicy', 'moved from licence-pages.tsv, checked 2026-12-08', 'licence-pages.tsv', '2026-12-08', '2026-12-08'),
  ('www.meatjournal.ru/jour/about/editorialpolicies', 'cc-by', 'https://www.meatjournal.ru/jour/about/editorialPolicies#openAccessPolicy', 'moved from licence-pages.tsv, checked 2026-12-08', 'licence-pages.tsv', '2026-12-08', '2026-12-08'),
  ('vr.vniro.ru/jour/about/editorialpolicies', 'cc-by', 'https://vr.vniro.ru/jour/about/editorialPolicies#openAccessPolicy', 'moved from licence-pages.tsv, checked 2026-12-08', 'licence-pages.tsv', '2026-12-08', '2026-12-08'),
  ('fisheriesjournal.elpub.ru/jour/about/editorialpolicies', 'boai', 'https://fisheriesjournal.elpub.ru/jour/about/editorialPolicies#openAccessPolicy', 'moved from licence-pages.tsv, checked 2026-12-08', 'licence-pages.tsv', '2026-12-08', '2026-12-08'),
  ('journal.gsmu.by/jour/about/editorialpolicies', 'boai', 'https://journal.gsmu.by/jour/about/editorialPolicies#openAccessPolicy', 'moved from licence-pages.tsv, checked 2026-12-08', 'licence-pages.tsv', '2026-12-08', '2026-12-08'),
  ('journal.klgtu.ru/jour/about/editorialpolicies', 'boai', 'https://journal.klgtu.ru/jour/about/editorialPolicies#openAccessPolicy', 'moved from licence-pages.tsv, checked 2026-12-08', 'licence-pages.tsv', '2026-12-08', '2026-12-08'),
  ('trudy.vniro.ru/jour/about/editorialpolicies', 'boai', 'https://trudy.vniro.ru/jour/about/editorialPolicies#openAccessPolicy', 'moved from licence-pages.tsv, checked 2026-12-08', 'licence-pages.tsv', '2026-12-08', '2026-12-08'),
  ('vestvfu.elpub.ru/jour/about/editorialpolicies', 'boai', 'https://vestvfu.elpub.ru/jour/about/editorialPolicies#openAccessPolicy', 'moved from licence-pages.tsv, checked 2026-12-08', 'licence-pages.tsv', '2026-12-08', '2026-12-08'),
  ('www.geoecosreda.ru/jour/about/editorialpolicies', 'boai', 'https://www.geoecosreda.ru/jour/about/editorialPolicies#openAccessPolicy', 'moved from licence-pages.tsv, checked 2026-12-08', 'licence-pages.tsv', '2026-12-08', '2026-12-08'),
  ('elpub.vir.nw.ru/jour/about/editorialpolicies', 'boai', 'https://elpub.vir.nw.ru/jour/about/editorialPolicies#openAccessPolicy', 'moved from licence-pages.tsv, checked 2026-12-08', 'licence-pages.tsv', '2026-12-08', '2026-12-08'),
  ('www.vegetables.su/jour/about/editorialpolicies', 'boai', 'https://www.vegetables.su/jour/about/editorialPolicies#openAccessPolicy', 'moved from licence-pages.tsv, checked 2026-12-08', 'licence-pages.tsv', '2026-12-08', '2026-12-08'),
  ('atr.vsu.edu.ph/open-access', 'cc-by-nc-nd', 'https://atr.vsu.edu.ph/index.php/ATR/open-access', 'moved from licence-pages.tsv, checked 2026-12-17: the deposited page answers 404; the journal''s open access page says CC BY-NC-ND "starting 2024"', 'licence-pages.tsv', '2026-12-17', '2026-12-17'),
  ('www.actbio-vsuet.ru/jour/about/editorialpolicies', 'boai', 'https://www.actbio-vsuet.ru/jour/about/editorialPolicies#openAccessPolicy', 'moved from licence-pages.tsv, checked 2026-12-17', 'licence-pages.tsv', '2026-12-17', '2026-12-17'),
  ('www.arcainnov.ru/jour/about/editorialpolicies', 'boai', 'https://www.arcainnov.ru/jour/about/editorialPolicies#openAccessPolicy', 'moved from licence-pages.tsv, checked 2026-12-17', 'licence-pages.tsv', '2026-12-17', '2026-12-17'),
  ('www.rjhas.ru/jour/about/editorialpolicies', 'boai', 'https://www.rjhas.ru/jour/about/editorialPolicies#openAccessPolicy', 'moved from licence-pages.tsv, checked 2026-12-17', 'licence-pages.tsv', '2026-12-17', '2026-12-17'),
  ('kamniro.elpub.ru/jour/about/editorialpolicies', 'boai', 'https://kamniro.elpub.ru/jour/about/editorialPolicies#openAccessPolicy', 'moved from licence-pages.tsv, checked 2026-12-17', 'licence-pages.tsv', '2026-12-17', '2026-12-17'),
  ('veterinary.arriah.ru/jour/about/editorialpolicies', 'boai', 'https://veterinary.arriah.ru/jour/about/editorialPolicies#openAccessPolicy', 'moved from licence-pages.tsv, checked 2026-12-17; "current version approved October 2024"', 'licence-pages.tsv', '2026-12-17', '2026-12-17'),
  ('biosel.elpub.ru/jour/about/editorialpolicies', 'boai', 'https://biosel.elpub.ru/jour/about/editorialPolicies#openAccessPolicy', 'moved from licence-pages.tsv, checked 2026-12-17', 'licence-pages.tsv', '2026-12-17', '2026-12-17');

INSERT INTO licence_page_event (page_key, at, actor, action, new_code, note)
SELECT page_key, confirmed_at, 'licence-pages.tsv', 'CREATED', code, 'read by hand, see the TSV''s history in git'
FROM licence_page;

-- The pages mapped now are no longer unmapped values (as V11 did).
DELETE FROM licence_unmapped
WHERE lower(regexp_replace(regexp_replace(value, '^[a-z]+://|[?#].*$', '', 'gi'), '/+$', ''))
  IN (SELECT page_key FROM licence_page);

ALTER TABLE admin_notice DROP CONSTRAINT admin_notice_kind_check;
ALTER TABLE admin_notice ADD CONSTRAINT admin_notice_kind_check CHECK (kind IN ('LAYER_FAILING','LAYER_RECOVERED',
  'LAYER_STILL_FAILING','ROUTE_RESTART_CAP','REGISTRATIONS_WAITING','PDF_STORE_FULL',
  'HTML_ADAPTER_BROKEN','HTML_ADAPTER_QUIET','SEARCH_DISK_LOW','SEARCH_SCALE_TEST',
  'LICENCE_PAGE_CHANGED','LICENCE_PAGE_UNREACHABLE'));
