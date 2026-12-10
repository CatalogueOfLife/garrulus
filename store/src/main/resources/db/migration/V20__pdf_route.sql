-- M6d phase 3: the PDF content route. Candidate PDF links per work (from every route and layer), the PDFs fetched
-- (open-licence ones kept, the others closed: only the indexer reads them), and what the crawler learned about
-- hosts that refuse PDF fetches.
CREATE TABLE work_pdf_link (
  work_id bigint NOT NULL REFERENCES work ON DELETE CASCADE,
  url text NOT NULL,
  origin text NOT NULL,
  licence text,
  repository boolean NOT NULL DEFAULT false,
  first_seen timestamptz NOT NULL DEFAULT now(),
  last_try timestamptz,
  outcome text,
  PRIMARY KEY (work_id, url)
);
CREATE INDEX work_pdf_link_untried_idx ON work_pdf_link (work_id) WHERE last_try IS NULL;

CREATE TABLE work_pdf (
  work_id bigint NOT NULL REFERENCES work ON DELETE CASCADE,
  sha256 text NOT NULL,
  url text NOT NULL,
  bytes bigint NOT NULL,
  store text NOT NULL CHECK (store IN ('OPEN','CLOSED')),
  licence text,
  fetched_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (work_id, sha256)
);
CREATE INDEX work_pdf_sha256_idx ON work_pdf (sha256);
CREATE INDEX work_pdf_store_fetched_idx ON work_pdf (store, fetched_at);

ALTER TABLE content DROP CONSTRAINT content_route_check;
ALTER TABLE content ADD CONSTRAINT content_route_check CHECK (route IN ('PENSOFT','EUROPEPMC','PMC','OPENALEX_TEI',
  'GROBID_LOCAL','ABSTRACT','OAI_JATS','INSTITUTIONAL','PDF'));

ALTER TABLE admin_notice DROP CONSTRAINT admin_notice_kind_check;
ALTER TABLE admin_notice ADD CONSTRAINT admin_notice_kind_check CHECK (kind IN ('LAYER_FAILING','LAYER_RECOVERED',
  'LAYER_STILL_FAILING','ROUTE_RESTART_CAP','REGISTRATIONS_WAITING','PDF_STORE_FULL'));

ALTER TABLE crawl_host ADD COLUMN pdf_refusals integer NOT NULL DEFAULT 0;
ALTER TABLE crawl_host ADD COLUMN pdf_skip_until timestamptz;

-- SEED (idempotent: the test runs everything from here on again): a best_oa_url that is a PDF becomes a candidate
INSERT INTO work_pdf_link (work_id, url, origin, licence)
SELECT w.id, w.best_oa_url, 'OPENALEX', w.license
FROM work w
WHERE w.best_oa_url ~* '^https?://'
  AND (lower(regexp_replace(w.best_oa_url, '[?#].*$', '')) LIKE '%.pdf'
    OR lower(regexp_replace(w.best_oa_url, '[?#].*$', '')) LIKE '%/download/pdf%'
    OR lower(regexp_replace(w.best_oa_url, '[?#].*$', '')) LIKE '%/pdf/%')
ON CONFLICT (work_id, url) DO NOTHING;
