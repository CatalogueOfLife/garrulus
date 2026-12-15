-- Homonym census (read-only; Markus runs it on production, the standby is fine: one statement, no temp tables).
-- Genus uninomials with at least 10 works outside references, of which at least 80 % hold no multi-word name of the
-- genus and at most 5 % have an italic or publisher-tagged mention of it. Set-based: three passes over work_name and
-- one index-driven pass over the candidates' mentions. `SET work_mem = '256MB';` in the session speeds up the hashes.
WITH gw AS MATERIALIZED (   -- genus uninomials per work, outside references
  SELECT ns.id, ns.name, wn.work_id, wn.main_subject
  FROM name_string ns JOIN work_name wn ON wn.name_string_id = ns.id
  WHERE ns.kind = 'UNINOMIAL' AND ns.rank = 'GENUS' AND NOT wn.only_reference),
sp AS MATERIALIZED (        -- (work, first word) of every multi-word name outside references
  SELECT DISTINCT o.work_id, split_part(os.name, ' ', 1) AS genus
  FROM work_name o JOIN name_string os ON os.id = o.name_string_id
  WHERE NOT o.only_reference AND os.name LIKE '% %'),
c AS MATERIALIZED (         -- candidates: >= 10 works, >= 80 % of them without a species of the genus
  SELECT gw.id, gw.name, count(*) AS works, count(*) FILTER (WHERE gw.main_subject) AS main,
         avg((sp.work_id IS NULL)::int) AS no_species_share
  FROM gw LEFT JOIN sp ON sp.work_id = gw.work_id AND sp.genus = gw.name
  GROUP BY gw.id, gw.name
  HAVING count(*) >= 10 AND avg((sp.work_id IS NULL)::int) >= 0.8),
mk AS MATERIALIZED (        -- works where a candidate has an italic or tagged mention outside references
  SELECT m.name_string_id AS id, count(DISTINCT m.work_id) AS marked_works
  FROM mention m JOIN c ON c.id = m.name_string_id
  WHERE m.block_type <> 'REFERENCE' AND m.evidence->'generators' ?| array['ITALIC','TAXON_MARKUP']
  GROUP BY m.name_string_id)
SELECT c.id, c.name, c.works, c.main, round(c.no_species_share, 2) AS no_species_share,
       round(coalesce(mk.marked_works, 0)::numeric / c.works, 2) AS marked_share
FROM c LEFT JOIN mk USING (id)
WHERE coalesce(mk.marked_works, 0) <= 0.05 * c.works
ORDER BY c.works DESC, c.name LIMIT 300;
