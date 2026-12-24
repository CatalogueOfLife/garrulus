-- V44: the newest hits of a follow, for its private feed (50, read again by every feed reader), "My hits" and the export.
--
-- Only (subscription_id, digest_id) led to the hits of a follow, so each of these read and sorted all of them.
--
-- CONCURRENTLY, outside a transaction, as in V37. A build that fails leaves an INVALID index, which IF NOT EXISTS would
-- keep: drop it (DROP INDEX CONCURRENTLY hit_subscription_created_idx) and run the migration again.
CREATE INDEX CONCURRENTLY IF NOT EXISTS hit_subscription_created_idx ON hit (subscription_id, created DESC, id DESC);
