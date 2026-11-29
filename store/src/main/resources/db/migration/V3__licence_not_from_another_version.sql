-- OpenAlex gave some closed articles the licence of another copy: their best open-access location is a Plazi treatment
-- or a Zenodo deposit (a submitted version, often public domain), and the harvest took that location's licence for
-- the article. OpenAlexWorks now takes it only from a published version. Here the stored rows of that pattern lose the
-- licence (best_oa_url on plazi.org or Zenodo while the work's own DOI is not a Zenodo one), and an OpenAlex TEI that
-- was kept on the strength of it (same licence as the work) is no longer retained, so web stops serving its text.
-- A later harvest of the work sets the licence again from its published version, if it has one.
WITH affected AS (
  SELECT id, license FROM work
  WHERE license IS NOT NULL
    AND best_oa_url ~* '(plazi\.org/|zenodo\.org/|doi\.org/10\.5281/zenodo)'
    AND (doi IS NULL OR doi NOT LIKE '10.5281/%')
), unkept AS (
  UPDATE content c SET retained = false
  FROM affected a
  WHERE c.work_id = a.id AND c.route = 'OPENALEX_TEI' AND c.retained AND c.license IS NOT DISTINCT FROM a.license
)
UPDATE work w SET license = NULL FROM affected a WHERE w.id = a.id;
