-- History backfills last (2026-12-14, ADR-0007 amendment): priority code 2 becomes BACKGROUND (upkeep) and the history
-- moves to the new lowest code 3 (BACKFILL): the snapshot backfill's runs and files, layer jobs in BACKFILL mode (route
-- backfills, the Crossref history, BLR) and every task of a work of origin BACKFILL (the content, names and match
-- chains those queued). Only queued and running tasks move; a finished task keeps code 2.
UPDATE task SET priority = 3
WHERE priority = 2 AND state IN ('QUEUED', 'RUNNING')
  AND (type IN ('BACKFILL', 'BACKFILL_FILE')
       OR (type LIKE 'HARVEST\_%' AND payload->>'mode' = 'BACKFILL')
       OR (payload ? 'workId' AND jsonb_typeof(payload->'workId') = 'number'
           AND EXISTS (SELECT 1 FROM work w WHERE w.id = (payload->>'workId')::bigint AND w.origin = 'BACKFILL')));
