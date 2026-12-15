-- Homonym census (read-only; Markus runs it on production).
-- Genus uninomials by works, with the share of their works that hold no species of the genus and no marked mention.
WITH g AS (
  SELECT ns.id, ns.name, wn.work_id, wn.main_subject,
    NOT EXISTS (SELECT 1 FROM work_name o JOIN name_string os ON os.id = o.name_string_id
                WHERE o.work_id = wn.work_id AND NOT o.only_reference AND os.name LIKE ns.name || ' %') AS no_species,
    EXISTS (SELECT 1 FROM mention m WHERE m.work_id = wn.work_id AND m.name_string_id = ns.id
            AND m.evidence->'generators' ?| array['ITALIC','TAXON_MARKUP']) AS marked
  FROM name_string ns JOIN work_name wn ON wn.name_string_id = ns.id
  WHERE ns.kind = 'UNINOMIAL' AND ns.rank = 'GENUS' AND NOT wn.only_reference
    AND ns.id IN (SELECT name_string_id FROM work_name GROUP BY 1 HAVING count(*) >= 10))
SELECT id, name, count(*) AS works, count(*) FILTER (WHERE main_subject) AS main,
  round(avg(no_species::int), 2) AS no_species_share, round(avg(marked::int), 2) AS marked_share
FROM g GROUP BY id, name
HAVING avg(no_species::int) >= 0.8 AND avg(marked::int) <= 0.05
ORDER BY count(*) DESC LIMIT 300;
