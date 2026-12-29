import { useState, type ReactNode } from 'react';
import { Alert, Button, Tabs } from '@mantine/core';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  getAdminHttp, listIgnoredLicences, listUnmappedLicences, setLicenceIgnored, type AdminStatus, type FeedLead, type HttpStatRow, type PdfStatus, type UnmappedLicence,
} from '../../api';
import styles from '../../ui/pages.module.css';
import { usePageTitle } from '../../usePageTitle';
import classes from './admin.module.css';
import { QueryState, errMessage } from './adminUi';
import { ServicesSection } from './ServicesSection';
import { NestedTable, bytesText, seconds, useTabParam } from './adminTables';
import { LongRunningTasks } from './LongRunningTasks';
import { SearchIndexSection } from './SearchIndexSection';
import { LicencePagesSection } from './LicencePagesSection';
import { NoCounts, StatusAge, useAdminStatus } from './useAdminStatus';
import { tierLabel } from '../../ui/tierLabel';

/**
 * The licence values the indexer could not map. A value that names no licence to map (a publisher's terms page, a
 * copyright notice) is ignored: still counted, no longer listed here; the ignored ones can be shown and listed again.
 */
function UnmappedLicences({ onMap }: { onMap?: (url: string) => void }) {
  const client = useQueryClient();
  const listed = useQuery({ queryKey: ['admin', 'licences', 'listed'], queryFn: listUnmappedLicences });
  const [showIgnored, setShowIgnored] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const ignored = useQuery({ queryKey: ['admin', 'licences', 'ignored'], queryFn: listIgnoredLicences, enabled: showIgnored });
  const mark = useMutation({
    mutationFn: (v: { l: UnmappedLicence; ignored: boolean }) => setLicenceIgnored(v.l.origin, v.l.value, v.ignored),
    onSuccess: () => {
      setProblem(null);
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
          <td><div className={classes.actions}>
            {onMap && /^https?:\/\//i.test(l.value) && (
              <Button size="compact-xs" variant="default" onClick={() => onMap(l.value)}>Map</Button>)}
            <Button size="compact-xs" variant="default" disabled={mark.isPending}
              onClick={() => mark.mutate({ l, ignored: ignore })}>{ignore ? 'Ignore' : 'List again'}</Button>
          </div></td></tr>))}</tbody>
    </table></div>
  );
  return (
    <section className={classes.section}>
      <h2>Unmapped licences</h2>
      <p className={classes.muted}>Licence values the indexer could not map to a code, most often seen first. A value that
        names an open licence is a mapping to add; ignore one that names no licence (it is still counted).</p>
      {problem && <Alert color="red">{problem}</Alert>}
      <QueryState query={listed}>
        {listed.data && (listed.data.length === 0 ? <p className={classes.muted}>None.</p> : table(listed.data, true))}
      </QueryState>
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

/** The Licences tab: the mapped licence pages above the unmapped values; "Map" on an unmapped URL opens the map dialog. */
function LicencesTab() {
  const [mapUrl, setMapUrl] = useState<string | null>(null);
  return (
    <>
      <LicencePagesSection mapUrl={mapUrl} onMapClosed={() => setMapUrl(null)} />
      <UnmappedLicences onMap={setMapUrl} />
    </>
  );
}

const avg = (ms: number, n: number) => (n === 0 ? '' : seconds(ms / n / 1000));
const fmt = (n: number) => n.toLocaleString('en');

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
              Stopped is the number of requests refused at once because the service was held down or the site paused.</p>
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

function RowsTable({ title, rows, note }: { title: string; rows: Record<string, unknown>[]; note?: string }) {
  const cols = [...new Set(rows.flatMap((r) => Object.keys(r)))];
  return (
    <section className={classes.section}>
      <h2>{title}</h2>
      {note && rows.length > 0 && <p className={classes.muted}>{note}</p>}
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

/**
 * The PDF route's trees (files, size), this month's growth, today's downloads (live and backfill caps apart), and the
 * hosts with most PDF links.
 */
const PDF_HOSTS_NOTE = 'Down is the part of tried that met errors, no answer or a paused site. Forbidden: the site’s own '
  + 'rules (robots.txt, search opt-out, text-mining reservation) rule its PDFs out, so they are never asked for. Skipped: '
  + 'left alone for 30 days after five refusals in a row, or excluded by us.';

function PdfStore({ pdf }: { pdf: PdfStatus }) {
  const used = pdf.usageToday ?? {};
  return (
    <>
      <RowsTable title="PDF store" rows={pdf.stores.map((s) => ({ store: s.store, files: s.files, size: bytesText(s.bytes) }))} />
      <p>PDF downloads today: {used.PDF ?? 0}, backfill {used.PDF_BACKFILL ?? 0} (landing pages {used.PDF_LANDING ?? 0}); added in 30 days: {bytesText(pdf.bytesLast30Days)}</p>
      <RowsTable title="PDF hosts, last 30 days" rows={pdf.hosts} note={PDF_HOSTS_NOTE} />
    </>
  );
}

const TABS = ['services', 'harvest', 'http', 'index', 'pdf', 'licences'] as const;

/**
 * The tasks that have run for more than an hour, when there are any, above the indexer's state in tabs, one shown at a time: Services first; harvest runs, API usage and the feed lead; outbound
 * HTTP; the index (works, journals, releases, backfill runs, finder rollouts); the PDF store; unmapped licences. The task
 * counts and the task flow are on the Tasks page.
 */
export function AdminStatusPage() {
  usePageTitle('Admin: status');
  const [tab, setTab] = useTabParam(TABS, 'services');
  // asking for the status has the task and work tables counted: asked only for a tab that shows it
  const current = useAdminStatus(tab === 'harvest' || tab === 'index' || tab === 'pdf');
  const { data } = current.query;
  const status = (body: (d: AdminStatus) => ReactNode) => (
    <QueryState query={current.query}><StatusAge status={current} />{data && body(data)}</QueryState>
  );
  return (
    <div>
      <h1 className={styles.pageTitle}>Status</h1>
      <LongRunningTasks />
      <Tabs value={tab} onChange={setTab} keepMounted={false}>
        <Tabs.List>
          <Tabs.Tab value="services">Services</Tabs.Tab>
          <Tabs.Tab value="harvest">Harvest</Tabs.Tab>
          <Tabs.Tab value="http">Outbound HTTP</Tabs.Tab>
          <Tabs.Tab value="index">Index</Tabs.Tab>
          <Tabs.Tab value="pdf">PDFs</Tabs.Tab>
          <Tabs.Tab value="licences">Licences</Tabs.Tab>
        </Tabs.List>
        <Tabs.Panel value="services"><ServicesSection /></Tabs.Panel>
        <Tabs.Panel value="harvest">{status((d) => (
          <>
            <RowsTable title="Last runs" rows={d.harvestRuns} />
            <RowsTable title="API usage today" rows={d.apiUsage} />
            <section className={classes.section}>
              <h2>Feed lead</h2>
              <p>{feedLeadText(d.feedLead)}</p>
            </section>
            <RowsTable title="Sources by tier" rows={[Object.fromEntries(Object.entries(d.sources).map(([k, v]) => [tierLabel(k), v]))]} />
          </>
        ))}</Tabs.Panel>
        <Tabs.Panel value="http"><OutboundHttp /></Tabs.Panel>
        <Tabs.Panel value="index">
          <SearchIndexSection />
          {status((d) => (
          <>
            {d.works ? <NestedTable title="Works by state and text level" data={d.works} /> : <NoCounts status={d} />}
            <RowsTable title="XR releases" rows={d.xrReleases} />
            <RowsTable title="Backfill runs" rows={d.backfillRuns} />
            <RowsTable title="Finder rollouts" rows={d.finderRollouts} />
          </>
        ))}
        </Tabs.Panel>
        <Tabs.Panel value="pdf">{status((d) => (d.pdf ? <PdfStore pdf={d.pdf} />
          : <NoCounts status={d} />))}</Tabs.Panel>
        <Tabs.Panel value="licences"><LicencesTab /></Tabs.Panel>
      </Tabs>
    </div>
  );
}
