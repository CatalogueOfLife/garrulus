-- Whether a work has a scientific name to show: a main-subject name that occurs outside the references (the rule of
-- SearchMapper.mainNames). The work lists show only such works by default (the hasNames filter); 39% of the listed
-- works on 2026-12-11 had none. IndexMapper sets it with codes, taxgroups and has_acts.
ALTER TABLE work ADD COLUMN has_names boolean NOT NULL DEFAULT false;

UPDATE work w SET has_names = true
WHERE EXISTS (SELECT 1 FROM work_name wn WHERE wn.work_id = w.id AND wn.main_subject AND NOT wn.only_reference);

-- The default list (named works, newest first) reads its first entries as the unfiltered one reads work_list_date_idx;
-- keep both indexes in step with the ORDER BY of SearchMapper.search.
CREATE INDEX work_list_date_named_idx ON work (work_list_date(publication_date, first_seen_at) DESC NULLS LAST, id DESC)
  WHERE state IN ('INDEXED', 'NOTIFIED') AND has_names;
