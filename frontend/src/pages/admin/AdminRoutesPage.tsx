import { useState } from 'react';
import { Alert, Button, Group, NativeSelect, TextInput } from '@mantine/core';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link, useSearchParams } from 'react-router-dom';
import {
  addAdminPublisherFeed, listAdminRoutes, type AdminRouteFilter, type AdminRouteListItem,
} from '../../api';
import styles from '../../ui/pages.module.css';
import { usePageTitle } from '../../usePageTitle';
import classes from './admin.module.css';
import { OptOut, QueryState, ROUTE_LAYERS, SafeUrl, errMessage } from './adminUi';
import { RouteActions } from './RouteActions';
import { tierLabel } from '../../ui/tierLabel';

const PAGE = 50;
const STATUSES = ['PENDING', 'VERIFIED', 'ACTIVE', 'PAUSED', 'BROKEN'];
const when = (s?: string | null) => (s ? s.slice(0, 10) : '–');

function filterOf(p: URLSearchParams): AdminRouteFilter {
  return { layer: p.get('layer') || undefined, status: p.get('status') || undefined, q: p.get('q') || undefined,
    limit: PAGE, offset: Number(p.get('offset')) || 0 };
}

/** The config in short: where the route reads (base, site or feed url), the set, and any other key. */
function Config({ c }: { c: Record<string, unknown> }) {
  const where = c.base ?? c.site ?? c.url;
  const rest = Object.entries(c).filter(([k, v]) => k !== 'base' && k !== 'site' && k !== 'url' && v !== null && v !== undefined);
  return (
    <>
      {where !== undefined && <div><SafeUrl value={where} /></div>}
      {rest.map(([k, v]) => <div key={k} className={classes.muted}>{k}: {typeof v === 'string' ? v : JSON.stringify(v)}</div>)}
    </>
  );
}

/** One route: its columns, and below them its last error, its actions and what the last action said. */
function RouteRows({ r, onChanged }: { r: AdminRouteListItem; onChanged: () => void }) {
  const [said, setSaid] = useState<{ text: string; failed: boolean } | null>(null);
  const onDone = (note?: string) => { setSaid(note ? { text: note, failed: false } : null); if (!note) onChanged(); };
  const onError = (e: unknown) => setSaid({ text: errMessage(e), failed: true });
  return (
    <tbody>
    <tr className={classes.tight}>
      <td>
        {r.sourceId == null ? <em>publisher feed</em> : (
          <>
            <Link to={`/admin/journals/${r.sourceId}`}>{r.sourceTitle}</Link>
            <div className={classes.muted}>{tierLabel(r.sourceTier ?? "")}{r.sourceActive ? '' : ', inactive'}{r.sourcePublicationStatus === 'CEASED' ? ', ceased' : ''}</div>
          </>
        )}
      </td>
      <td>{r.layer}</td>
      <td>{r.status === 'BROKEN' ? <span className={classes.flagRed}>BROKEN</span> : r.status}<OptOut value={r.optOut} /></td>
      <td>{r.origin}</td>
      <td className={classes.mono}><Config c={r.config} /></td>
      <td>{when(r.lastOk)}</td>
      <td>{when(r.onboardedAt)}{r.backfilledAt ? ` · backfilled ${when(r.backfilledAt)}` : ''}</td>
    </tr>
    <tr className={classes.subRow}>
      <td colSpan={7}>
        {r.lastError && <div className={classes.mono}>Last error: {r.lastError}</div>}
        <div className={classes.actions} style={{ margin: '4px 0' }}>
          <RouteActions sourceId={r.sourceId} route={r} onDone={onDone} onError={onError} />
          {said && <span role={said.failed ? 'alert' : 'status'} className={said.failed ? classes.down : undefined}>{said.text}</span>}
        </div>
      </td>
    </tr>
    </tbody>
  );
}

/** The form that adds a publisher feed: one URL; the indexer checks it and places its items on their journals. */
function AddPublisherFeed({ onAdded, onError }: { onAdded: (note: string) => void; onError: (e: unknown) => void }) {
  const [url, setUrl] = useState('');
  const add = useMutation({
    mutationFn: () => addAdminPublisherFeed(url.trim()),
    onSuccess: ({ id }) => { setUrl(''); onAdded(`Publisher feed ${id} added (pending: the indexer checks it).`); },
    onError,
  });
  return (
    <form className={classes.filters} onSubmit={(e) => { e.preventDefault(); if (url.trim()) add.mutate(); }}>
      <TextInput label="Publisher feed URL" placeholder="https://publisher.example.org/all-journals.rss" value={url} w={420}
        onChange={(e) => setUrl(e.target.value)} />
      <Button type="submit" loading={add.isPending} disabled={!url.trim()}>Add a publisher feed</Button>
    </form>
  );
}

/** The harvest routes of all journals and publisher feeds. A journal's route is added on its page. */
export function AdminRoutesPage() {
  usePageTitle('Admin: routes');
  const client = useQueryClient();
  const [params, setParams] = useSearchParams();
  const f = filterOf(params);
  const [text, setText] = useState(f.q ?? '');
  const [problem, setProblem] = useState<string | null>(null);
  const [note, setNote] = useState<string | null>(null);
  const set = (k: string, v: string | null) => setParams((old) => {
    const n = new URLSearchParams(old);
    if (v) n.set(k, v); else n.delete(k);
    if (k !== 'offset') n.delete('offset');
    return n;
  }, { replace: true });
  const q = useQuery({ queryKey: ['admin', 'routes', f], queryFn: () => listAdminRoutes(f) });
  const onError = (e: unknown) => { setNote(null); setProblem(errMessage(e)); };
  const offset = f.offset ?? 0;
  return (
    <div>
      <h1 className={styles.pageTitle}>Routes</h1>
      <p className={classes.muted}>
        The harvest routes of all journals. Add a route on its journal&apos;s page; a feed of several journals is added here.
      </p>
      <AddPublisherFeed onAdded={(n) => { client.invalidateQueries({ queryKey: ['admin', 'routes'] }); setProblem(null); setNote(n); }}
        onError={onError} />
      <div className={classes.filters}>
        <NativeSelect label="Layer" value={f.layer ?? ''} onChange={(e) => set('layer', e.target.value)}
          data={[{ value: '', label: 'Any' }, ...ROUTE_LAYERS]} />
        <NativeSelect label="Status" value={f.status ?? ''} onChange={(e) => set('status', e.target.value)}
          data={[{ value: '', label: 'Any' }, ...STATUSES]} />
        <TextInput label="Search" placeholder="Journal title, base URL or set" value={text} w={280}
          onChange={(e) => setText(e.target.value)} onBlur={() => set('q', text.trim())}
          onKeyDown={(e) => { if (e.key === 'Enter') set('q', text.trim()); }} />
      </div>
      {problem && <Alert color="red">{problem}</Alert>}
      {note && <Alert>{note}</Alert>}
      <QueryState query={q}>
        {q.data && (
          <>
            <p>{q.data.total} routes</p>
            <div className={classes.tableWrap}>
              <table className={classes.table}>
                <thead><tr><th>Journal</th><th>Layer</th><th>Status</th><th>Origin</th><th>Config</th><th>Last ok</th><th>Onboarded</th></tr></thead>
                {q.data.items.map((r) => (
                  <RouteRows key={r.id} r={r} onChanged={() => client.invalidateQueries({ queryKey: ['admin', 'routes'] })} />
                ))}
              </table>
            </div>
            <Group mt="md">
              <Button disabled={offset === 0} onClick={() => set('offset', String(Math.max(0, offset - PAGE)) || null)}>Previous</Button>
              <Button disabled={offset + PAGE >= q.data.total} onClick={() => set('offset', String(offset + PAGE))}>Next</Button>
            </Group>
          </>
        )}
      </QueryState>
    </div>
  );
}
