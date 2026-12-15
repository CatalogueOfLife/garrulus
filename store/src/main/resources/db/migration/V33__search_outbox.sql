-- Work search moves to Elasticsearch (docs/superpowers/specs, "work search in Elasticsearch"). The database stays the
-- source of truth; these tables carry the changes to the index and the bookkeeping of its builds.
--
-- V34 (after the web deploy that reads the index) drops the old search indexes (work.fts and its GIN index, the work
-- list indexes): until then the SQL search still runs.

-- Every change to what a listed work's search document shows queues the work here, by triggers, so no writer has to
-- remember it. The indexer's SearchSync reads rows after its cursor, indexes the works once each and purges the rows
-- every index has passed.
--
-- A position is (xid, seq), read in that order and only below the xmin of the reader's snapshot: seq alone would skip a
-- row whose transaction commits after one with a higher seq was read. Every row below the bound comes from a finished
-- transaction, so nothing appears below a cursor later; a long writing transaction delays the sync by its length.
-- queued is for the lag the admin page shows (SearchStateMapper.oldestAfter).
CREATE TABLE search_outbox (
  seq bigserial PRIMARY KEY,
  work_id bigint NOT NULL,
  xid xid8 NOT NULL DEFAULT pg_current_xact_id(),
  queued timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX search_outbox_xid_idx ON search_outbox (xid, seq);

-- One row per Elasticsearch index Garrulus built (name = the index, behind the alias): BUILDING while SEARCH_REBUILD
-- fills it from start (an outbox position) on (built_until_id is its progress through the work ids), LIVE when the
-- alias points at it (one per schema_version), RETIRED once replaced, FAILED when its build gave up. cursor is how far
-- its outbox sync has read. The xids are the xid8 values as bigint.
CREATE TABLE search_index (
  name text PRIMARY KEY,
  schema_version int NOT NULL,
  state text NOT NULL CHECK (state IN ('BUILDING', 'LIVE', 'RETIRED', 'FAILED')),
  created timestamptz NOT NULL DEFAULT now(),
  start_xid bigint NOT NULL,
  start_seq bigint NOT NULL,
  cursor_xid bigint NOT NULL,
  cursor_seq bigint NOT NULL,
  built_until_id bigint NOT NULL DEFAULT 0,
  docs bigint NOT NULL DEFAULT 0,
  swapped_at timestamptz,
  synced_at timestamptz,
  last_error text,
  task_key text
);

-- The schema versions web instances read with, as they say themselves: an index of a version no reader uses any more
-- may be retired.
CREATE TABLE search_reader (
  version int PRIMARY KEY,
  seen_at timestamptz NOT NULL
);

-- Works an index refused (a bad document), for the admin page; cleared when the work is written to that index, and
-- deleted with the index. One row per work and index: the live index's sync and a build may refuse the same work.
CREATE TABLE search_failure (
  work_id bigint NOT NULL,
  index_name text NOT NULL,
  error text NOT NULL,
  at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (work_id, index_name)
);

-- SEARCH_REBUILD refuses a build the cluster's disk cannot hold and says so to the admins; SEARCH_SCALE_TEST writes
-- its measurements as a notice.
ALTER TABLE admin_notice DROP CONSTRAINT admin_notice_kind_check;
ALTER TABLE admin_notice ADD CONSTRAINT admin_notice_kind_check CHECK (kind IN ('LAYER_FAILING','LAYER_RECOVERED',
  'LAYER_STILL_FAILING','ROUTE_RESTART_CAP','REGISTRATIONS_WAITING','PDF_STORE_FULL',
  'HTML_ADAPTER_BROKEN','HTML_ADAPTER_QUIET','SEARCH_DISK_LOW','SEARCH_SCALE_TEST'));

-- A work row: queued when it is listed (INDEXED, NOTIFIED) and inserted or deleted, or when its state changes to or
-- from listed, or when a column of the search document changes (what SearchMapper selects: the 15 below). The
-- function inserts the id of the row the trigger gives it.
CREATE FUNCTION search_outbox_work() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO search_outbox (work_id) VALUES (CASE WHEN TG_OP = 'DELETE' THEN OLD.id ELSE NEW.id END);
  RETURN NULL;
END
$$;

CREATE TRIGGER search_outbox_work_insert AFTER INSERT ON work FOR EACH ROW
  WHEN (NEW.state IN ('INDEXED', 'NOTIFIED'))
  EXECUTE FUNCTION search_outbox_work();

CREATE TRIGGER search_outbox_work_delete AFTER DELETE ON work FOR EACH ROW
  WHEN (OLD.state IN ('INDEXED', 'NOTIFIED'))
  EXECUTE FUNCTION search_outbox_work();

CREATE TRIGGER search_outbox_work_update AFTER UPDATE ON work FOR EACH ROW
  WHEN ((OLD.state IN ('INDEXED', 'NOTIFIED') OR NEW.state IN ('INDEXED', 'NOTIFIED'))
    AND ROW((OLD.state IN ('INDEXED', 'NOTIFIED')), OLD.source_id, OLD.title, OLD.title_en, OLD.abstract,
            OLD.abstract_jats, OLD.publication_date, OLD.year, OLD.first_seen_at, OLD.first_indexed_at, OLD.codes,
            OLD.taxgroups, OLD.has_acts, OLD.has_names, OLD.language)
      IS DISTINCT FROM
        ROW((NEW.state IN ('INDEXED', 'NOTIFIED')), NEW.source_id, NEW.title, NEW.title_en, NEW.abstract,
            NEW.abstract_jats, NEW.publication_date, NEW.year, NEW.first_seen_at, NEW.first_indexed_at, NEW.codes,
            NEW.taxgroups, NEW.has_acts, NEW.has_names, NEW.language))
  EXECUTE FUNCTION search_outbox_work();

-- The tables of a work's names, mentions and identifiers: one statement queues each listed work it touched once, however
-- many rows it changed. The row of an UPDATE may also move to another work, so both tables are read.
CREATE FUNCTION search_outbox_new() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO search_outbox (work_id)
  SELECT DISTINCT t.work_id FROM new_rows t JOIN work w ON w.id = t.work_id AND w.state IN ('INDEXED', 'NOTIFIED');
  RETURN NULL;
END
$$;

CREATE FUNCTION search_outbox_old() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO search_outbox (work_id)
  SELECT DISTINCT t.work_id FROM old_rows t JOIN work w ON w.id = t.work_id AND w.state IN ('INDEXED', 'NOTIFIED');
  RETURN NULL;
END
$$;

CREATE FUNCTION search_outbox_both() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO search_outbox (work_id)
  SELECT DISTINCT t.work_id
  FROM (SELECT work_id FROM old_rows UNION SELECT work_id FROM new_rows) t
    JOIN work w ON w.id = t.work_id AND w.state IN ('INDEXED', 'NOTIFIED');
  RETURN NULL;
END
$$;

CREATE TRIGGER search_outbox_insert AFTER INSERT ON work_name
  REFERENCING NEW TABLE AS new_rows FOR EACH STATEMENT EXECUTE FUNCTION search_outbox_new();
CREATE TRIGGER search_outbox_update AFTER UPDATE ON work_name
  REFERENCING OLD TABLE AS old_rows NEW TABLE AS new_rows FOR EACH STATEMENT EXECUTE FUNCTION search_outbox_both();
CREATE TRIGGER search_outbox_delete AFTER DELETE ON work_name
  REFERENCING OLD TABLE AS old_rows FOR EACH STATEMENT EXECUTE FUNCTION search_outbox_old();

CREATE TRIGGER search_outbox_insert AFTER INSERT ON mention
  REFERENCING NEW TABLE AS new_rows FOR EACH STATEMENT EXECUTE FUNCTION search_outbox_new();
CREATE TRIGGER search_outbox_update AFTER UPDATE ON mention
  REFERENCING OLD TABLE AS old_rows NEW TABLE AS new_rows FOR EACH STATEMENT EXECUTE FUNCTION search_outbox_both();
CREATE TRIGGER search_outbox_delete AFTER DELETE ON mention
  REFERENCING OLD TABLE AS old_rows FOR EACH STATEMENT EXECUTE FUNCTION search_outbox_old();

CREATE TRIGGER search_outbox_insert AFTER INSERT ON work_identifier
  REFERENCING NEW TABLE AS new_rows FOR EACH STATEMENT EXECUTE FUNCTION search_outbox_new();
CREATE TRIGGER search_outbox_update AFTER UPDATE ON work_identifier
  REFERENCING OLD TABLE AS old_rows NEW TABLE AS new_rows FOR EACH STATEMENT EXECUTE FUNCTION search_outbox_both();
CREATE TRIGGER search_outbox_delete AFTER DELETE ON work_identifier
  REFERENCING OLD TABLE AS old_rows FOR EACH STATEMENT EXECUTE FUNCTION search_outbox_old();
