import { useState } from 'react';
import { Alert, Button } from '@mantine/core';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import {
  getAdminHttp, getAdminStatus, listIgnoredLicences, setLicenceIgnored, type FeedLead, type HttpStatRow, type PdfStatus, type TaskFlow, type UnmappedLicence,
} from '../../api';
import styles from '../../ui/pages.module.css';
import { usePageTitle } from '../../usePageTitle';
import classes from './admin.module.css';
import { QueryState, errMessage } from './adminUi';
import { ServicesSection } from './ServicesSection';
import { tierLabel } from '../../ui/tierLabel';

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

const PRIORITIES = ['LIVE', 'REPROCESS', 'BACKGROUND', 'BACKFILL'];

/** Seconds as "0.7 s", "12 s", "3.5 min", "2.1 h". */
export function seconds(s: number | null | undefined): string {
  if (s === null || s === undefined) return '';
  if (s < 10) return `${s.toFixed(1)} s`;
  if (s < 120) return `${Math.round(s)} s`;
  if (s < 7200) return `${(s / 60).toFixed(1)} min`;
  return `${(s / 3600).toFixed(1)} h`;
}

const avg = (ms: number, n: number) => (n === 0 ? '' : seconds(ms / n / 1000));
const fmt = (n: number) => n.toLocaleString('en');

/**
 * Per task type: what is due now by priority (each a link to those tasks), what waits for a later time (re-checks,
 * deferrals), what finished in the last hour and day, the median and 90th percentile run time of the last hour, and
 * how long the oldest due task has waited.
 */
function TaskFlowTable({ flow }: { flow: Record<string, TaskFlow> }) {
  const now = Date.now();
  return (
    <section className={classes.section}>
      <h2>Task flow</h2>
      <p className={classes.muted}>Due: QUEUED and runnable now, by priority. Waiting: QUEUED for a later time (re-checks,
        deferrals). Run times are those of the last hour.</p>
      <div className={classes.tableWrap}><table className={classes.table}>
        <thead><tr><th />{PRIORITIES.map((p) => <th key={p} className={classes.num}>Due {p}</th>)}
          <th className={classes.num}>Waiting</th><th className={classes.num}>Done 1 h</th>
          <th className={classes.num}>Done 24 h</th><th className={classes.num}>Median</th>
          <th className={classes.num}>p90</th><th className={classes.num}>Oldest due</th></tr></thead>
        <tbody>{Object.entries(flow).map(([type, f]) => (
          <tr key={type}><th scope="row">{type}</th>
            {PRIORITIES.map((p) => (
              <td key={p} className={classes.num}>{f.due[p] ? <Link to={taskLink(type, 'QUEUED')}>{fmt(f.due[p])}</Link> : ''}</td>))}
            <td className={classes.num}>{f.waiting ? fmt(f.waiting) : ''}</td>
            <td className={classes.num}>{fmt(f.doneLastHour)}</td>
            <td className={classes.num}>{fmt(f.doneLastDay)}</td>
            <td className={classes.num}>{seconds(f.medianSeconds)}</td>
            <td className={classes.num}>{seconds(f.p90Seconds)}</td>
            <td className={classes.num}>{f.oldestDue ? seconds(Math.max(0, (now - Date.parse(f.oldestDue)) / 1000)) : ''}</td>
          </tr>))}</tbody>
      </table></div>
    </section>
  );
}

/** The indexer's outbound HTTP of the last day: hosts by time spent (waiting for their slot plus answering), then steps. */
function OutboundHttp() {
  const q = useQuery({ queryKey: ['admin', 'http'], queryFn: () => getAdminHttp(24), refetchInterval: 5 * 60_000 });
  const hostRow = (h: HttpStatRow) => (
    <tr key={h.key}><th scope="row" className={classes.mono}>{h.key}</th>
      <td className={classes.num}>{fmt(h.calls)}</td><td className={classes.num}>{seconds(h.waitMs / 1000)}</td>
      <td className={classes.num}>{avg(h.waitMs, h.calls)}</td><td className={classes.num}>{seconds(h.maxWaitMs / 1000)}</td>
      <td className={classes.num}>{avg(h.timeMs, h.calls)}</td><td className={classes.num}>{fmt(h.retries)}</td>
      <td className={classes.num}>{fmt(h.clientErrors)}</td><td className={classes.num}>{fmt(h.serverErrors)}</td>
      <td className={classes.num}>{fmt(h.ioErrors)}</td><td className={classes.num}>{fmt(h.failFast)}</td></tr>
  );
  const stepRow = (s: HttpStatRow) => (
    <tr key={s.key}><th scope="row">{s.key}</th><td className={classes.num}>{fmt(s.calls)}</td>
      <td className={classes.num}>{fmt(s.hits)}</td>
      <td className={classes.num}>{s.calls ? `${Math.round((100 * s.hits) / s.calls)}%` : ''}</td>
      <td className={classes.num}>{seconds(s.timeMs / 1000)}</td><td className={classes.num}>{avg(s.timeMs, s.calls)}</td></tr>
  );
  return (
    <section className={classes.section}>
      <h2>Outbound HTTP, last 24 hours</h2>
      <QueryState query={q}>
        {q.data && (q.data.periods === 0 ? <p className={classes.muted}>No summary yet (the indexer writes one every 10 minutes).</p> : (
          <>
            <p className={classes.muted}>{q.data.periods} summaries{q.data.start ? ` since ${q.data.start.slice(0, 16).replace('T', ' ')} UTC` : ''}.
              Wait is the time spent waiting for the host's next slot (its politeness spacing), answer the time on the wire.
              Stopped is the number of requests refused at once because the service was held down.</p>
            <div className={classes.tableWrap}><table className={classes.table}>
              <thead><tr><th>Host</th><th className={classes.num}>Requests</th><th className={classes.num}>Wait</th>
                <th className={classes.num}>Avg wait</th><th className={classes.num}>Max wait</th>
                <th className={classes.num}>Avg answer</th><th className={classes.num}>Retries</th>
                <th className={classes.num}>4xx</th><th className={classes.num}>5xx</th><th className={classes.num}>I/O</th>
                <th className={classes.num}>Stopped</th></tr></thead>
              <tbody>{q.data.hosts.map(hostRow)}</tbody>
            </table></div>
            <div className={classes.tableWrap}><table className={classes.table}>
              <thead><tr><th>Step</th><th className={classes.num}>Calls</th><th className={classes.num}>Hits</th>
                <th className={classes.num}>Hit rate</th><th className={classes.num}>Time</th>
                <th className={classes.num}>Avg</th></tr></thead>
              <tbody>{q.data.steps.map(stepRow)}</tbody>
            </table></div>
          </>
        ))}
      </QueryState>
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

/** The feed layer's lead over Crossref and OpenAlex, as the coverage check measured it on its last day. */
export function feedLeadText(l: FeedLead | null | undefined): string {
  if (!l || l.works === 0 || l.medianHours == null) {
    const only = l && l.onlyFeed > 0 ? `; ${l.onlyFeed} only in feeds` : '';
    return `Feeds: no lead measured yet${only}`;
  }
  const p90 = l.p90Hours == null ? '' : ` (p90 ${Math.round(l.p90Hours)} h)`;
  return `Feeds: first for ${l.works} works in 28 days, median ${Math.round(l.medianHours)} h ahead${p90}; ${l.onlyFeed} only in feeds`;
}

/** A byte count in binary units (1024), one decimal from KB up. */
export function bytesText(n: number): string {
  if (n < 1024) return `${n} B`;
  const units = ['KB', 'MB', 'GB', 'TB', 'PB'];
  let v = n / 1024;
  let u = 0;
  while (v >= 1024 && u < units.length - 1) { v /= 1024; u += 1; }
  return `${v.toFixed(1)} ${units[u]}`;
}

/**
 * The PDF route's trees (files, size), this month's growth, today's downloads (live and backfill caps apart), and the
 * hosts it asked most: tried, ok, refused (robots.txt, search=no) and skipped (TDM reservations, skipped hosts).
 */
function PdfStore({ pdf }: { pdf: PdfStatus }) {
  const used = pdf.usageToday ?? {};
  return (
    <>
      <RowsTable title="PDF store" rows={pdf.stores.map((s) => ({ store: s.store, files: s.files, size: bytesText(s.bytes) }))} />
      <p>PDF downloads today: {used.PDF ?? 0}, backfill {used.PDF_BACKFILL ?? 0} (landing pages {used.PDF_LANDING ?? 0}); added in 30 days: {bytesText(pdf.bytesLast30Days)}</p>
      <RowsTable title="PDF hosts, last 30 days" rows={pdf.hosts} />
    </>
  );
}

export function AdminStatusPage() {
  usePageTitle('Admin: status');
  const q = useQuery({ queryKey: ['admin', 'status'], queryFn: getAdminStatus, refetchInterval: 5 * 60_000 });
  return (
    <div>
      <h1 className={styles.pageTitle}>Status</h1>
      <ServicesSection />
      <QueryState query={q}>
        {q.data && (
          <>
            <NestedTable title="Tasks by type and state" data={q.data.tasks} link={taskLink}
              note="A count opens those tasks with their last errors." />
            {q.data.taskFlow && Object.keys(q.data.taskFlow).length > 0 && <TaskFlowTable flow={q.data.taskFlow} />}
            <OutboundHttp />
            <section className={classes.section}>
              <h2>Feed lead</h2>
              <p>{feedLeadText(q.data.feedLead)}</p>
            </section>
            {q.data.pdf && <PdfStore pdf={q.data.pdf} />}
            <NestedTable title="Works by state and text level" data={q.data.works} />
            <RowsTable title="Sources by tier" rows={[Object.fromEntries(Object.entries(q.data.sources).map(([k, v]) => [tierLabel(k), v]))]} />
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
