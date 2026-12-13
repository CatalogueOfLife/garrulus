-- Broad on names of any rank (2026-12-14, ADR-0009 amendment): beside the species-level names per work, the distinct
-- names of any kind but OTU (species, genera, families, ...) per work in title or abstract outside the references,
-- or per article of a sample (source_sample.names_per_article); BROAD reads it.
ALTER TABLE source ADD COLUMN names_per_work real;
