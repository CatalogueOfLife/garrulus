-- V40: indexes for journal merges, the harvest runs and the admin counts.
--
-- work_sighting_source_idx: a journal merge moves the sightings of the folded journal (UPDATE ... WHERE source_id) and
-- LINK_WORK asks whether a journal has BLR sightings; both read the table without it, the merge while it holds its locks.
-- harvest_run: read per adapter (the last window) and newest first (admin status), so far through the primary key only.
-- task_error_idx: the admin error groups read only the tasks that have an error, not a whole backlog. DONE is left out:
-- its errors are not grouped.
-- work_state_text_level_idx: the work counts by state and text level come from the index alone. It starts with the
-- state, so it replaces work_state_idx.
--
-- CONCURRENTLY, outside a transaction, as in V37. A build that fails leaves an INVALID index, which IF NOT EXISTS would
-- keep: drop it (DROP INDEX CONCURRENTLY <name>) and run the migration again.
CREATE INDEX CONCURRENTLY IF NOT EXISTS work_sighting_source_idx ON work_sighting (source_id, layer);
CREATE INDEX CONCURRENTLY IF NOT EXISTS harvest_run_adapter_window_idx ON harvest_run (adapter, window_to);
CREATE INDEX CONCURRENTLY IF NOT EXISTS harvest_run_started_idx ON harvest_run (started);
CREATE INDEX CONCURRENTLY IF NOT EXISTS task_error_idx ON task (type, state) WHERE last_error IS NOT NULL AND state <> 'DONE';
CREATE INDEX CONCURRENTLY IF NOT EXISTS work_state_text_level_idx ON work (state, text_level);
DROP INDEX CONCURRENTLY IF EXISTS work_state_idx;
