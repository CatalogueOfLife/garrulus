-- V47: PDF_PENDING's index also covers STORED (the drop of work.fts, docs/search.md, moves on).
--
-- PDFs of the history are downloaded (PDF_FETCH) and read by GROBID (PDF_READ) in tasks of their own. A PDF that was
-- stored and not read for a day (its PDF_READ failed for good) is one more reason to take the work up again, beside the
-- candidates never tried (work_pdf_link_untried_idx) and the outcomes of V39 (DOWN, CAPPED, BUSY, EXCLUDED_HOST).
--
-- CONCURRENTLY, outside a transaction, as in V39. A build that fails leaves an INVALID index, which IF NOT EXISTS would
-- keep: drop it (DROP INDEX CONCURRENTLY work_pdf_link_due_idx) and run the migration again.
CREATE INDEX CONCURRENTLY IF NOT EXISTS work_pdf_link_due_idx ON work_pdf_link (last_try)
  WHERE outcome IN ('DOWN', 'CAPPED', 'BUSY', 'STORED', 'EXCLUDED_HOST');
DROP INDEX CONCURRENTLY IF EXISTS work_pdf_link_again_idx;
