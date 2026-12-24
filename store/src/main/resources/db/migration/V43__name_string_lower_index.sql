-- V43: the prefix arm of the name search (NameMapper.xml) reads a range of this index in order and stops after 200 names.
--
-- It was an ILIKE on the trigram index: a prefix of two or three letters has no trigram that narrows anything down, so
-- it read and sorted most of the table (/api/names?q=sp: 5.5 s on garrulus.app, 2026-12-24). Collation "C", so that the
-- range is the prefix whatever the database's collation. The trigram index stays for the similarity arm.
--
-- CONCURRENTLY, outside a transaction, as in V37. A build that fails leaves an INVALID index, which IF NOT EXISTS would
-- keep: drop it (DROP INDEX CONCURRENTLY name_string_lower_idx) and run the migration again.
CREATE INDEX CONCURRENTLY IF NOT EXISTS name_string_lower_idx ON name_string (lower(name) COLLATE "C");
