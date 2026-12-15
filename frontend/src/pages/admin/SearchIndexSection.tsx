import { useState } from 'react';
import { Alert } from '@mantine/core';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getAdminSearch, rebuildSearch, type AdminSearch } from '../../api';
import { ConfirmButton } from '../../components/ConfirmButton';
import classes from './admin.module.css';
import { QueryState, errMessage } from './adminUi';
import { bytesText, seconds } from './adminTables';
import { timeText } from './ServicesSection';

const POLL_MS = 30_000;

const count = (n: number) => n.toLocaleString('en');

/** What the sync is behind by: rows after the live index's cursor, and the age of the oldest. */
export function lagText(o: AdminSearch['outbox']): string {
  if (o.rows === 0) return 'in sync (no rows waiting)';
  return `${count(o.rows)} ${o.rows === 1 ? 'row' : 'rows'} waiting, the oldest ${seconds(o.oldestSeconds)} old`;
}

/**
 * The Elasticsearch work index: the live one (works, size, when it was swapped in and last synced, the sync lag), a
 * build in progress, the documents Elasticsearch refused, and every data node's disk. What comes from Elasticsearch
 * is left out with a notice when it cannot be read; the parts from Postgres are always there. "Rebuild search index"
 * queues `SEARCH_REBUILD` after a confirmation that names the consequence.
 */
export function SearchIndexSection({ pollMs = POLL_MS }: { pollMs?: number }) {
  const client = useQueryClient();
  const [queued, setQueued] = useState<number | null>(null);
  const [problem, setProblem] = useState<string | null>(null);
  const q = useQuery({ queryKey: ['admin', 'search'], queryFn: getAdminSearch, refetchInterval: pollMs });
  const rebuild = useMutation({
    mutationFn: rebuildSearch,
    onSuccess: (r) => { setProblem(null); setQueued(r.id); client.invalidateQueries({ queryKey: ['admin', 'search'] }); },
    onError: (e) => { setQueued(null); setProblem(errMessage(e)); },
  });
  const now = new Date();
  const body = (d: AdminSearch) => {
    const l = d.live;
    const b = d.building;
    return (
      <>
        {d.esError && <Alert color="red">{d.esError}. Sizes, works and node disks are not shown.</Alert>}
        <div className={classes.tableWrap}><table className={classes.table}>
          <tbody>
            <tr><th scope="row">Alias</th><td className={classes.mono}>{d.alias}</td></tr>
            {l ? (
              <>
                <tr><th scope="row">Live index</th><td className={classes.mono}>{l.name}</td></tr>
                <tr><th scope="row">Works</th><td>{l.docs == null ? '' : count(l.docs)}</td></tr>
                <tr><th scope="row">Size</th><td>{l.primaryBytes == null || l.totalBytes == null ? ''
                  : `${bytesText(l.primaryBytes)} primary, ${bytesText(l.totalBytes)} with replicas`}</td></tr>
                <tr><th scope="row">Created</th><td>{timeText(l.created, now)}</td></tr>
                <tr><th scope="row">Swapped in</th><td>{timeText(l.swappedAt, now)}</td></tr>
                <tr><th scope="row">Last synced</th><td>{timeText(l.syncedAt, now)}</td></tr>
                <tr><th scope="row">Cursor</th><td className={classes.mono}>{l.cursor.xid}:{l.cursor.seq}</td></tr>
                {l.lastError && <tr><th scope="row">Last sync error</th><td className={`${classes.mono} ${classes.down}`}>{l.lastError}</td></tr>}
              </>
            ) : <tr><th scope="row">Live index</th><td className={classes.muted}>none yet</td></tr>}
            <tr><th scope="row">Sync lag</th><td className={d.outbox.rows > 0 ? undefined : classes.muted}>{lagText(d.outbox)}</td></tr>
          </tbody>
        </table></div>
        {b && (
          <p>Building <span className={classes.mono}>{b.name}</span>: works up to id {count(b.builtUntilId)} of {count(b.maxListedId)} written
            ({b.maxListedId > 0 ? Math.min(100, Math.floor((b.builtUntilId / b.maxListedId) * 100)) : 0}%), {count(b.docs)} documents,
            started {timeText(b.created, now)}.</p>
        )}
        <h3>Node disks</h3>
        {d.nodes == null ? <p className={classes.muted}>Not available.</p>
          : d.nodes.length === 0 ? <p className={classes.muted}>No data nodes report shards yet.</p> : (
            <div className={classes.tableWrap}><table className={classes.table}>
              <thead><tr><th>Node</th><th className={classes.num}>Total</th><th className={classes.num}>Used</th>
                <th className={classes.num}>Free</th><th className={classes.num}>Used %</th></tr></thead>
              <tbody>{d.nodes.map((n) => (
                <tr key={n.node} data-testid="node-row">
                  <th scope="row">{n.node}</th>
                  <td className={classes.num}>{bytesText(n.totalBytes)}</td>
                  <td className={classes.num}>{bytesText(n.usedBytes)}</td>
                  <td className={classes.num}>{bytesText(n.availBytes)}</td>
                  <td className={classes.num}>{n.totalBytes > 0 ? `${Math.round((n.usedBytes / n.totalBytes) * 100)}%` : ''}</td>
                </tr>))}</tbody>
            </table></div>
          )}
        <h3>Refused documents</h3>
        {d.failures.length === 0 ? <p className={classes.muted}>None.</p> : (
          <div className={classes.tableWrap}><table className={classes.table}>
            <thead><tr><th className={classes.num}>Work</th><th>Index</th><th>Error</th><th>When</th></tr></thead>
            <tbody>{d.failures.map((f) => (
              <tr key={`${f.index}:${f.workId}`}>
                <td className={classes.num}>{f.workId}</td>
                <td className={classes.mono}>{f.index}</td>
                <td className={classes.mono}>{f.error}</td>
                <td>{timeText(f.at, now)}</td>
              </tr>))}</tbody>
          </table></div>
        )}
      </>
    );
  };
  return (
    <section className={classes.section}>
      <h2>Search index</h2>
      <p className={classes.muted}>The Elasticsearch index behind the work search, refreshed every 30 seconds.</p>
      <div className={classes.actions}>
        <ConfirmButton variant="default" size="xs" loading={rebuild.isPending}
          question="While the new index builds, the live one drops to one copy; search stays up. Rebuild now?"
          confirmLabel="Rebuild" onConfirm={() => rebuild.mutate()}>Rebuild search index</ConfirmButton>
        {queued != null && <span className={classes.muted} aria-live="polite">Rebuild queued (task {queued}).</span>}
      </div>
      {problem && <Alert color="red">{problem}</Alert>}
      <QueryState query={q}>{q.data && body(q.data)}</QueryState>
    </section>
  );
}
