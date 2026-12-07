import { useState } from 'react';
import { Alert, Button } from '@mantine/core';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { getAdminStatus, listIgnoredLicences, setLicenceIgnored, type UnmappedLicence } from '../../api';
import styles from '../../ui/pages.module.css';
import { usePageTitle } from '../../usePageTitle';
import classes from './admin.module.css';
import { QueryState, errMessage } from './adminUi';

type Nested = Record<string, Record<string, number>>;

/** Outer rows by inner columns; with `link`, every count links to the page it returns. */
function NestedTable({ title, data, link, note }: {
  title: string; data: Nested; link?: (outer: string, inner: string) => string; note?: string;
}) {
  const inner = [...new Set(Object.values(data).flatMap((m) => Object.keys(m)))];
  return (
    <section className={classes.section}>
      <h2>{title}</h2>
      {note && <p className={classes.muted}>{note}</p>}
      <div className={classes.tableWrap}><table className={classes.table}>
        <thead><tr><th />{inner.map((k) => <th key={k} className={classes.num}>{k}</th>)}</tr></thead>
        <tbody>{Object.entries(data).map(([o, m]) => (
          <tr key={o}><th scope="row">{o}</th>{inner.map((k) => (
            <td key={k} className={classes.num}>
              {m[k] === undefined ? '' : link ? <Link to={link(o, k)} className={k === 'DEAD' ? classes.dead : undefined}>{m[k]}</Link> : m[k]}
            </td>))}</tr>))}</tbody>
      </table></div>
    </section>
  );
}

const taskLink = (type: string, state: string) =>
  `/admin/tasks?${new URLSearchParams({ type, state })}`;

/**
 * The licence values the indexer could not map. A value that names no licence to map (a publisher's terms page, a
 * copyright notice) is ignored: still counted, no longer listed here; the ignored ones can be shown and listed again.
 */
function UnmappedLicences({ rows }: { rows: UnmappedLicence[] }) {
  const client = useQueryClient();
  const [showIgnored, setShowIgnored] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const ignored = useQuery({ queryKey: ['admin', 'licences', 'ignored'], queryFn: listIgnoredLicences, enabled: showIgnored });
  const mark = useMutation({
    mutationFn: (v: { l: UnmappedLicence; ignored: boolean }) => setLicenceIgnored(v.l.origin, v.l.value, v.ignored),
    onSuccess: () => {
      setProblem(null);
      client.invalidateQueries({ queryKey: ['admin', 'status'] });
      client.invalidateQueries({ queryKey: ['admin', 'licences'] });
    },
    onError: (e) => setProblem(errMessage(e)),
  });
  const table = (list: UnmappedLicence[], ignore: boolean) => (
    <div className={classes.tableWrap}><table className={classes.table}>
      <thead><tr><th>Origin</th><th>Value</th><th className={classes.num}>Seen</th><th>Last seen</th><th>Example</th><th /></tr></thead>
      <tbody>{list.map((l) => (
        <tr key={`${l.origin} ${l.value}`}><td>{l.origin}</td><td className={classes.mono}>{l.value}</td>
          <td className={classes.num}>{l.seen}</td><td>{l.lastSeen.slice(0, 10)}</td><td>{l.example ?? ''}</td>
          <td><Button size="compact-xs" variant="default" disabled={mark.isPending}
            onClick={() => mark.mutate({ l, ignored: ignore })}>{ignore ? 'Ignore' : 'List again'}</Button></td></tr>))}</tbody>
    </table></div>
  );
  return (
    <section className={classes.section}>
      <h2>Unmapped licences</h2>
      <p className={classes.muted}>Licence values the indexer could not map to a code, most often seen first. A value that
        names an open licence is a mapping to add; ignore one that names no licence (it is still counted).</p>
      {problem && <Alert color="red">{problem}</Alert>}
      {rows.length === 0 ? <p className={classes.muted}>None.</p> : table(rows, true)}
      <div className={classes.actions}>
        <Button size="compact-sm" variant="subtle" onClick={() => setShowIgnored((v) => !v)}>
          {showIgnored ? 'Hide ignored values' : 'Show ignored values'}
        </Button>
      </div>
      {showIgnored && (
        <QueryState query={ignored}>
          {ignored.data && (ignored.data.length === 0 ? <p className={classes.muted}>None ignored.</p> : table(ignored.data, false))}
        </QueryState>
      )}
    </section>
  );
}

const cell = (v: unknown) => (v === null || v === undefined ? '' : typeof v === 'object' ? JSON.stringify(v) : String(v));

function RowsTable({ title, rows }: { title: string; rows: Record<string, unknown>[] }) {
  const cols = [...new Set(rows.flatMap((r) => Object.keys(r)))];
  return (
    <section className={classes.section}>
      <h2>{title}</h2>
      {rows.length === 0 ? <p className={classes.muted}>None.</p> : (
        <div className={classes.tableWrap}><table className={classes.table}>
          <thead><tr>{cols.map((c) => <th key={c}>{c}</th>)}</tr></thead>
          <tbody>{rows.map((r, i) => <tr key={i}>{cols.map((c) => <td key={c}>{cell(r[c])}</td>)}</tr>)}</tbody>
        </table></div>
      )}
    </section>
  );
}

export function AdminStatusPage() {
  usePageTitle('Admin: status');
  const q = useQuery({ queryKey: ['admin', 'status'], queryFn: getAdminStatus, refetchInterval: 5 * 60_000 });
  return (
    <div>
      <h1 className={styles.pageTitle}>Status</h1>
      <QueryState query={q}>
        {q.data && (
          <>
            <NestedTable title="Tasks by type and state" data={q.data.tasks} link={taskLink}
              note="A count opens those tasks with their last errors." />
            <NestedTable title="Works by state and text level" data={q.data.works} />
            <RowsTable title="Sources by tier" rows={[q.data.sources]} />
            <RowsTable title="API usage today" rows={q.data.apiUsage} />
            <RowsTable title="Last runs" rows={q.data.harvestRuns} />
            <RowsTable title="XR releases" rows={q.data.xrReleases} />
            <RowsTable title="Backfill runs" rows={q.data.backfillRuns} />
            <RowsTable title="Finder rollouts" rows={q.data.finderRollouts} />
            <UnmappedLicences rows={q.data.unmappedLicences ?? []} />
          </>
        )}
      </QueryState>
    </div>
  );
}
