-- V39: PDF_PENDING's index covers every outcome it asks again (the drop of work.fts, docs/search.md, moves on).
--
-- PDF_PENDING looks for the PDF candidates never tried (work_pdf_link_untried_idx), those DOWN, CAPPED or BUSY for a day
-- and, with garrulus.zobodat.enabled, those left EXCLUDED_HOST. The index of V21 knew only DOWN and CAPPED; since BUSY
-- was added the planner could not use it any more and read the whole table, twice for every page of 500 works.
--
-- CONCURRENTLY, outside a transaction, as in V37. A build that fails leaves an INVALID index, which IF NOT EXISTS would
-- keep: drop it (DROP INDEX CONCURRENTLY work_pdf_link_again_idx) and run the migration again.
CREATE INDEX CONCURRENTLY IF NOT EXISTS work_pdf_link_again_idx ON work_pdf_link (last_try)
  WHERE outcome IN ('DOWN', 'CAPPED', 'BUSY', 'EXCLUDED_HOST');
DROP INDEX CONCURRENTLY IF EXISTS work_pdf_link_retry_idx;
