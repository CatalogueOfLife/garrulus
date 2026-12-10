-- M6d phase 3, the final review's fixes to the PDF route: each origin's W3C TDMRep file (/.well-known/tdmrep.json,
-- read once a day before a PDF or landing page is asked of it), the URL that served a PDF (the TDM sweep also matches
-- its host), and an index for the daily PDF_PENDING, which tries DOWN and CAPPED candidates again after a day.
ALTER TABLE crawl_host ADD COLUMN tdmrep_status integer;
ALTER TABLE crawl_host ADD COLUMN tdmrep_body text;
ALTER TABLE crawl_host ADD COLUMN tdmrep_fetched_at timestamptz;

ALTER TABLE work_pdf ADD COLUMN final_url text;

CREATE INDEX work_pdf_link_retry_idx ON work_pdf_link (last_try) WHERE outcome IN ('DOWN', 'CAPPED');
