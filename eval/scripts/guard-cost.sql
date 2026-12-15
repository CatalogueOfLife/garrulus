-- Cost of the genus guard on production (read-only; Markus runs it, the standby is fine: one statement, no temp tables).
-- Genus uninomials that are main subjects today and that the guard would demote, judged from stored data: no multi-word
-- name of the genus in the work outside references, and no mention of the genus outside references that has an act, a
-- qualifier ("sp.", "spp.") or is italic or publisher-tagged. The guard's fourth support, a rank word naming the genus, is stored only after the rollout,
-- so `demoted` is an upper bound. Returns up to 50 random demoted rows; every row repeats the two totals.
-- `SET work_mem = '256MB';` in the session speeds up the hashes.
WITH gm AS MATERIALIZED (      -- genus uninomials that are main subjects
  SELECT wn.work_id, ns.id AS name_id, ns.name
  FROM work_name wn JOIN name_string ns ON ns.id = wn.name_string_id
  WHERE wn.main_subject AND ns.kind = 'UNINOMIAL' AND ns.rank = 'GENUS'),
sp AS MATERIALIZED (           -- (work, first word) of every multi-word name outside references
  SELECT DISTINCT o.work_id, split_part(os.name, ' ', 1) AS genus
  FROM work_name o JOIN name_string os ON os.id = o.name_string_id
  WHERE NOT o.only_reference AND os.name LIKE '% %'),
unsup AS MATERIALIZED (        -- main-subject genera without such a name in the work
  SELECT gm.work_id, gm.name_id, gm.name
  FROM gm LEFT JOIN sp ON sp.work_id = gm.work_id AND sp.genus = gm.name
  WHERE sp.work_id IS NULL),
mk AS MATERIALIZED (           -- of those, the ones a mention supports (act, qualifier, italics, publisher markup)
  SELECT DISTINCT m.work_id, m.name_string_id AS name_id
  FROM mention m JOIN unsup u ON u.work_id = m.work_id AND u.name_id = m.name_string_id
  WHERE m.block_type <> 'REFERENCE'
    AND (m.act_type IS NOT NULL OR nullif(btrim(m.qualifier), '') IS NOT NULL
         OR m.evidence->'generators' ?| array['ITALIC','TAXON_MARKUP'])),
demoted AS MATERIALIZED (
  SELECT u.work_id, u.name
  FROM unsup u LEFT JOIN mk ON mk.work_id = u.work_id AND mk.name_id = u.name_id
  WHERE mk.work_id IS NULL)
SELECT (SELECT count(*) FROM gm) AS genus_main, (SELECT count(*) FROM demoted) AS demoted, d.work_id, d.name
FROM (SELECT work_id, name FROM demoted ORDER BY random() LIMIT 50) d;
