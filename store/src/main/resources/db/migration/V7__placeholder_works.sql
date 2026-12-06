-- Some publishers mint a DOI before the article is ready and deposit a placeholder: Meat and Muscle Biology
-- ("Title Pending 26137", published 10 years ahead) and the Kansas Agricultural Experiment Station Research Reports
-- ("Title Pending"). They came in as works, were indexed without names, and kept the placeholder for good: a named work's
-- title is frozen and the Crossref harvest only adds an abstract to a known DOI. The harvests now skip such records
-- (TitleText.isPlaceholder, the same pattern as here); the works already stored are deleted (mentions, identifiers,
-- sightings and hits cascade), so the publisher's real deposit comes in as a new work.
DELETE FROM work WHERE title ~* '^\[?title\s+pending(\s*[:#]?\s*[0-9]+)?\]?\.?$';
