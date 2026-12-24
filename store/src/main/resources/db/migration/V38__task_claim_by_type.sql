-- V38: the claim index of the task queue starts with the type (the drop of work.fts, docs/search.md, moves on).
--
-- A claim leaves out the types that are at their cap (garrulus.indexer.type-limits). With an index on (priority,
-- run_after, id) alone it still had to read every due task of such a type standing in front of the others: on
-- garrulus.app 244,000 LINK_WORK tasks at BACKGROUND in front of the BACKFILL, 250 ms for every claim. Claims run one
-- after another, so the whole indexer ran 5 tasks a second with most of its workers idle (2026-12-24). TaskMapper.xml now
-- reads the head of the queue per type from this index and merges the heads.
--
-- The old index goes in the same migration: with both, the planner may read the old one for the per-type heads. Between
-- the two statements, and for an indexer or web of the version before, claims are correct with either index, only slower.
--
-- CONCURRENTLY, outside a transaction, as in V37. A build that fails leaves an INVALID index, which IF NOT EXISTS would
-- keep: drop it (DROP INDEX CONCURRENTLY task_claim_type_idx) and run the migration again.
CREATE INDEX CONCURRENTLY IF NOT EXISTS task_claim_type_idx ON task (type, priority, run_after, id) WHERE state = 'QUEUED';
DROP INDEX CONCURRENTLY IF EXISTS task_claim_idx;
