-- V46: the tasks that wait for a service held down (V45). Empty on a normal day.
--
-- CONCURRENTLY, outside a transaction, as in V37. A build that fails leaves an INVALID index, which IF NOT EXISTS would
-- keep: drop it (DROP INDEX CONCURRENTLY task_waits_for_idx) and run the migration again.
CREATE INDEX CONCURRENTLY IF NOT EXISTS task_waits_for_idx ON task (waits_for) WHERE waits_for IS NOT NULL;
