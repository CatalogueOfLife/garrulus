-- One follow state in place of CORE and BROAD (journal levels, 2026-12-13): source.tier says only whether a journal is
-- followed (harvested), a candidate or excluded. How taxonomic a journal is becomes a measured level later.
ALTER TABLE source DROP CONSTRAINT source_tier_check;
UPDATE source SET tier = 'FOLLOWED' WHERE tier IN ('CORE', 'BROAD');
ALTER TABLE source ADD CONSTRAINT source_tier_check CHECK (tier IN ('FOLLOWED', 'CANDIDATE', 'EXCLUDED'));

UPDATE source_registration SET tier_at_identification = 'FOLLOWED' WHERE tier_at_identification IN ('CORE', 'BROAD');

-- an ADD_SOURCE still queued (or running) at the deploy carries the old tier name: the handler would fail it
UPDATE task SET payload = jsonb_set(payload, '{tier}', '"FOLLOWED"')
 WHERE type = 'ADD_SOURCE' AND state IN ('QUEUED', 'RUNNING') AND payload->>'tier' IN ('CORE', 'BROAD');

-- the tier is no longer a filter of the public API: a follow loses that key
UPDATE subscription SET filters = filters - 'tier';
