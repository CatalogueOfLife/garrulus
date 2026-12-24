-- What Garrulus stores per work, by publication period: the basis of the storage forecast before a history import
-- (docs/research/2026-12-24-throughput-and-history.md). Reads only. Run it on the VM:
--   psql -h <host> -U garrulus -d garrulus -X -f scripts/storage-forecast.sql
-- The counts read whole tables: some minutes on a full database.
\set ON_ERROR_STOP on
SET default_transaction_read_only = on;
SET statement_timeout = '15min';
\pset footer off

\echo '1. Works, PDF links and stored PDFs by publication period'
WITH w AS (
  SELECT id, state = 'DISCOVERED' AS waiting,
         CASE WHEN year IS NULL THEN 'no year' WHEN year < 2000 THEN 'before 2000'
              ELSE (year / 5 * 5)::text || '-' || (year / 5 * 5 + 4)::text END AS period
  FROM work),
l AS (
  SELECT work_id, bool_or(outcome IN ('OK', 'STORED')) AS got,
         bool_or(outcome IS NULL OR outcome IN ('CAPPED', 'BUSY', 'DOWN')) AS due
  FROM work_pdf_link GROUP BY work_id),
c AS (SELECT DISTINCT work_id FROM content WHERE route NOT IN ('PDF', 'ABSTRACT'))
SELECT w.period, count(*) AS works, count(*) FILTER (WHERE w.waiting) AS content_waiting,
       count(l.work_id) AS with_pdf_link,
       count(*) FILTER (WHERE l.got) AS pdf_stored,
       count(*) FILTER (WHERE l.due AND NOT coalesce(l.got, false) AND c.work_id IS NULL) AS pdf_still_due,
       count(*) FILTER (WHERE NOT l.due AND NOT coalesce(l.got, false) AND c.work_id IS NULL) AS pdf_failed,
       count(c.work_id) AS other_full_text
FROM w LEFT JOIN l ON l.work_id = w.id LEFT JOIN c ON c.work_id = w.id
GROUP BY w.period ORDER BY w.period;

\echo '2. Size of the stored PDFs by publication period (a file several works share counts once)'
WITH f AS (
  SELECT DISTINCT ON (p.sha256) p.bytes, p.store, w.year
  FROM work_pdf p JOIN work w ON w.id = p.work_id ORDER BY p.sha256, w.year)
SELECT CASE WHEN year IS NULL THEN 'no year' WHEN year < 2000 THEN 'before 2000'
            ELSE (year / 5 * 5)::text || '-' || (year / 5 * 5 + 4)::text END AS period,
       store, count(*) AS files, pg_size_pretty(sum(bytes)) AS total,
       round(avg(bytes) / 1e6, 2) AS mean_mb,
       round((percentile_cont(0.5) WITHIN GROUP (ORDER BY bytes) / 1e6)::numeric, 2) AS median_mb,
       round((percentile_cont(0.95) WITHIN GROUP (ORDER BY bytes) / 1e6)::numeric, 2) AS p95_mb
FROM f GROUP BY 1, 2 ORDER BY 1, 2;

\echo '3. The database: its size and its largest tables (indexes included)'
SELECT pg_size_pretty(pg_database_size(current_database())) AS database,
       round(pg_database_size(current_database()) / greatest((SELECT count(*) FROM work), 1)::numeric / 1024, 1) AS kb_per_work;
SELECT relname AS table_name, pg_size_pretty(pg_total_relation_size(oid)) AS total,
       pg_size_pretty(pg_relation_size(oid)) AS rows_only
FROM pg_class WHERE relkind = 'r' AND relnamespace = 'public'::regnamespace
ORDER BY pg_total_relation_size(oid) DESC LIMIT 12;

\echo 'The files on disk, to be run in GARRULUS_BLOBS_DIR:  du -sh pdf-open pdf-closed . ; df -h .'
