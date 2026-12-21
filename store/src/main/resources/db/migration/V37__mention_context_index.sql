-- V37: index the mentions' classification context (the drop of work.fts, docs/search.md, moves to V38).
--
-- A work analysed again deletes its classification contexts, and the foreign keys (ON DELETE SET NULL) then look up the
-- mentions that point at each deleted context by context_id. Without an index every deleted context read the whole
-- mention table: on garrulus.app one such DELETE ran for 85 minutes (2026-12-21), holding its locks, and V35 waited
-- behind it.
--
-- CONCURRENTLY builds without blocking writes; Flyway runs a migration made only of such statements outside a
-- transaction. Partial: most mentions have no context. IF NOT EXISTS: the indexes may be built by hand before the deploy
-- (the same two statements in psql). A concurrent build that fails leaves an INVALID index, which IF NOT EXISTS would
-- keep: drop it (DROP INDEX CONCURRENTLY <name>) and run the statement again.
CREATE INDEX CONCURRENTLY IF NOT EXISTS mention_context_idx ON mention (context_id) WHERE context_id IS NOT NULL;
CREATE INDEX CONCURRENTLY IF NOT EXISTS mention_pending_context_idx ON mention_pending (context_id) WHERE context_id IS NOT NULL;
