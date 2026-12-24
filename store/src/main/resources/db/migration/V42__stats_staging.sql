-- V42: staging tables of the nightly statistics (REBUILD_STATS).
--
-- The five public tables change together, in one transaction. Computing them in that transaction kept its transaction id
-- open for the whole rebuild, and the work search reads its outbox only below the oldest open one (docs/search.md):
-- nothing new reached the search until the rebuild was through. REBUILD_STATS now computes into these tables first, each
-- in a statement of its own that takes a transaction id only for its last part, the writing, and then publishes the
-- changed rows in one short transaction.
--
-- UNLOGGED: they are empty outside a rebuild and nothing else reads them. A crash of Postgres empties them; the handler
-- counts the rows again before it publishes. A column added to one of the five tables needs its twin here.
CREATE UNLOGGED TABLE taxon_stats_stage (LIKE taxon_stats);
CREATE UNLOGGED TABLE taxon_language_stats_stage (LIKE taxon_language_stats);
CREATE UNLOGGED TABLE language_stats_stage (LIKE language_stats);
CREATE UNLOGGED TABLE taxon_node_stage (LIKE taxon_node);
CREATE UNLOGGED TABLE source_taxon_stats_stage (LIKE source_taxon_stats);
