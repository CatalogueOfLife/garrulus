-- The measured level (V27) replaces the journal type and the two figures it was derived from (journal levels,
-- 2026-12-13). Follows that filtered on a journal type lose that filter (no notice); follows on a tier were already
-- cleaned by the one follow state.
ALTER TABLE source
  DROP COLUMN journal_type,
  DROP COLUMN name_density,
  DROP COLUMN act_rate;

UPDATE subscription SET filters = filters - 'journalType';
