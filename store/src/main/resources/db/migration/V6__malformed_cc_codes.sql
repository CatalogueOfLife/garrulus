-- The Crossref and OAI licence mappers took the path segment of a CC URL as it was, so a deposit such as
-- http://creativecommons.org/licenses/bync/4.0/ (about 370 works of the followed journals in 2026) or
-- .../licenses/cc-by-nc/4.0/ was stored as "cc-bync" or "cc-cc-by-nc". LicencePolicy now reads those forms; here the
-- stored codes are rewritten the same way: "by" and the two-letter terms nc, nd, sa, each after a hyphen.
UPDATE work SET license = 'cc-by' || regexp_replace(substr(flat, 3), '(..)', '-\1', 'g')
FROM (SELECT id AS fid, replace(regexp_replace(license, '^cc-(cc-)?', ''), '-', '') AS flat FROM work
      WHERE license ~ '^cc-(cc-)?by' AND license !~ '^cc-by(-(nc|nd|sa))*$') f
WHERE work.id = f.fid AND f.flat ~ '^by((nc|nd|sa))*$';

UPDATE content SET license = 'cc-by' || regexp_replace(substr(flat, 3), '(..)', '-\1', 'g')
FROM (SELECT id AS fid, replace(regexp_replace(license, '^cc-(cc-)?', ''), '-', '') AS flat FROM content
      WHERE license ~ '^cc-(cc-)?by' AND license !~ '^cc-by(-(nc|nd|sa))*$') f
WHERE content.id = f.fid AND f.flat ~ '^by((nc|nd|sa))*$';
