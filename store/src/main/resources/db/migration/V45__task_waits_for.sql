-- V45: the service a QUEUED task waits for (its id in service_status) while that service is held down; else NULL.
--
-- A task that met a service held down came back right after each hold (10 minutes) to find it still down. On garrulus.app
-- the waiting MATCH_NAMES tasks, 39,000 in the end, did so for one and a half days (2026-12-23/24), each taking a worker
-- from the tasks that could run. Most of them now stay away until the service is up again (TaskDispatcher), which finds
-- them by this column. The index follows in V46: it is built CONCURRENTLY, which Flyway does not mix with other statements.
ALTER TABLE task ADD COLUMN waits_for text;
