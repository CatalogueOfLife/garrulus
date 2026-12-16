import { useEffect, useState } from 'react';
import { Alert, Button, Loader } from '@mantine/core';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link, useNavigate, useParams } from 'react-router-dom';
import {
  ApiError, addAdminPublisherFeed, addAdminRoute, createLookup, getLookup, type FeedBelongs, type Lookup, type LookupFeed, type LookupMatch,
  type LookupResult,
} from '../../api';
import styles from '../../ui/pages.module.css';
import { usePageTitle } from '../../usePageTitle';
import classes from './admin.module.css';
import { QueryState, SafeUrl, errMessage, holderText, type JournalPrefill } from './adminUi';
import { tierLabel } from '../../ui/tierLabel';

export const POLL_MS = 1000;
/** A lookup that runs longer than this (its own deadline is 90 s) is not waited for any more. */
export const GIVE_UP_MS = 3 * 60 * 1000;

const REASONS: Record<string, string> = {
  issn: 'ISSN', 'issn-l': 'ISSN-L', 'homepage-host': 'homepage host', 'homepage-path': 'homepage path',
  'route-url': 'route URL', title: 'title',
};
const reasonText = (m: LookupMatch) => m.reasons.map((r) => (r === 'feed-dois' ? `${m.doiHits} feed DOIs` : REASONS[r] ?? r)).join(' · ');
const tierText = (m: LookupMatch) => [m.tier ? tierLabel(m.tier) : null, m.publicationStatus === 'CEASED' ? 'ceased' : null].filter(Boolean).join(', ');
const pct = (x: number) => `${Math.round(x * 100)}%`;

const belongsText = (b: FeedBelongs | undefined) => (b === 'YES' ? 'belongs ✓' : b === 'NO' ? 'belongs ✗' : 'no evidence');

/** Adds a feed of several journals as a publisher feed: a route of no journal, whatever journals the lookup matched. */
function AddPublisherFeedButton({ url, onAdded, onError }: {
  url: string; onAdded: (id: number) => void; onError: (e: unknown) => void;
}) {
  const [done, setDone] = useState(false);
  const add = useMutation({
    mutationFn: () => addAdminPublisherFeed(url),
    onSuccess: ({ id }) => { setDone(true); onAdded(id); },
    onError,
  });
  return <Button size="xs" loading={add.isPending} disabled={done} onClick={() => add.mutate()}>Add as publisher feed</Button>;
}

/** One line per candidate feed: ★ marks the recommended one. */
function FeedRow({ f, matches, onNote, onError }: {
  f: LookupFeed; matches: LookupMatch[]; onNote: (note: string) => void; onError: (e: unknown) => void;
}) {
  const facts = f.format
    ? `${f.format} · ${f.items} items · DOIs ${pct(f.doiShare)} · abstracts ${pct(f.abstractShare)}${f.newest ? ` · newest ${f.newest}` : ''}`
    : null;
  return (
    <li>
      {f.recommended ? '★ ' : ''}<SafeUrl value={f.url} /> <span className={classes.chip}>{f.origin}</span>
      {facts && <div className={classes.muted}>{facts}</div>}
      {f.multiJournal && <div className={classes.muted}>items of several journals (publisher feed)</div>}
      {f.multiJournal && !f.problem && f.format && (
        <div className={classes.actions}>
          <AddPublisherFeedButton url={f.url} onError={onError}
            onAdded={(id) => onNote(`Publisher feed route ${id} added (pending: the indexer checks it).`)} />
        </div>
      )}
      {matches.length > 0 && !f.problem && (
        <div className={classes.muted}>
          {matches.map((m) => (matches.length > 1 ? `${m.title}: ` : '') + belongsText(f.belongs[String(m.sourceId)])).join(' · ')}
        </div>
      )}
      {f.problem && <div className={classes.flagRed}>{f.problem}</div>}
    </li>
  );
}

/** A route to add to a matched journal; the lookup's own row is never the source of truth, the route endpoint is. */
function AddRouteButton({ sourceId, layer, config, label, disabled, onAdded, onError }: {
  sourceId: number; layer: string; config: Record<string, unknown>; label: string; disabled: boolean;
  onAdded: (id: number) => void; onError: (e: unknown) => void;
}) {
  const [done, setDone] = useState(false);
  const add = useMutation({
    mutationFn: () => addAdminRoute(sourceId, layer, config),
    onSuccess: ({ id }) => { setDone(true); onAdded(id); },
    onError,
  });
  return <Button size="xs" loading={add.isPending} disabled={disabled || done} onClick={() => add.mutate()}>{label}</Button>;
}

function MatchSection({ m, r, onNote, onError }: {
  m: LookupMatch; r: LookupResult; onNote: (note: string) => void; onError: (e: unknown) => void;
}) {
  // a feed that was read, does not belong elsewhere and is no other journal's: "no evidence" is the admin's call; a
  // publisher feed (items of several journals) is never a journal's route, VERIFY_ROUTE would fail it
  const feeds = (r.feeds ?? []).filter((f) => !f.problem && f.format && f.belongs[String(m.sourceId)] !== 'NO');
  return (
    <li>
      <Link to={`/admin/journals/${m.sourceId}`}>{m.title}</Link>{' '}
      {tierText(m) && `(${tierText(m)})`}
      <div className={classes.muted}>{reasonText(m)}</div>
      <div className={classes.muted}>{m.hasFeedRoute ? 'has a feed route' : 'no feed route yet'}</div>
      <div className={classes.actions}>
        {feeds.map((f) => (f.multiJournal
          ? <span key={f.url} className={classes.muted}>{`${f.url}: publisher feed`}</span>
          : <AddRouteButton key={f.url} sourceId={m.sourceId} layer="FEED" config={{ url: f.url }}
            label={f.recommended ? `Add ★ as feed route to ${m.title}` : `Add ${f.url} as feed route to ${m.title}`}
            disabled={m.routeUrls.includes(f.url)}
            onAdded={(id) => onNote(`Route ${id} added to ${m.title} (pending: the indexer checks it).`)} onError={onError} />
        ))}
        {(r.otherRoutes ?? []).map((h) => (
          <AddRouteButton key={`${h.layer}${JSON.stringify(h.config)}`} sourceId={m.sourceId} layer={h.layer} config={h.config}
            label={`Add ${h.layer === 'MAGTECH' ? 'Magtech' : h.layer} route to ${m.title}`} disabled={false}
            onAdded={(id) => onNote(`Route ${id} added to ${m.title} (pending: the indexer checks it).`)} onError={onError} />
        ))}
      </div>
    </li>
  );
}

/** "New journal from this site": the ISSN form when the page has an ISSN no journal holds, else the No-ISSN form. */
export function prefillOf(r: LookupResult): JournalPrefill {
  const page = r.page;
  const title = page?.title ?? '';
  if (page && page.issns.length > 0) return { by: 'issn', issn: page.issns[0], title };
  const feed = (r.feeds ?? []).find((f) => f.recommended);
  return { by: 'site', title, homepage: page?.finalUrl ?? '', ...(feed ? { layer: 'FEED', config: { url: feed.url } } : {}) };
}

function Result({ l }: { l: Lookup }) {
  const navigate = useNavigate();
  const client = useQueryClient();
  const [note, setNote] = useState<string | null>(null);
  const [problem, setProblem] = useState<string | null>(null);
  const r = l.result ?? {};
  const matches = r.matches ?? [];
  const again = useMutation({
    mutationFn: () => createLookup(l.url, true),
    onSuccess: ({ id }) => { client.invalidateQueries({ queryKey: ['admin', 'lookups'] }); navigate(`/admin/lookups/${id}`); },
  });
  const onError = (e: unknown) => setProblem(e instanceof ApiError && e.status === 409 && holderText(e) === null ? 'The journal has this route already.' : errMessage(e));
  const hints = r.otherRoutes ?? [];
  return (
    <div>
      {r.page && (
        <p>
          <SafeUrl value={r.page.finalUrl} /> {r.page.kind} {r.page.title ? `· “${r.page.title}”` : ''}
          {r.page.issns.length > 0 ? ` · ISSN ${r.page.issns.join(', ')}` : ''}
        </p>
      )}
      <section className={classes.section}>
        <h2>Known journals</h2>
        {matches.length === 0 ? <p className={classes.muted}>No known journal.</p> : (
          <ul>{matches.map((m) => <MatchSection key={m.sourceId} m={m} r={r} onNote={(n) => { setProblem(null); setNote(n); }} onError={onError} />)}</ul>
        )}
        {/* a journal is new to Garrulus unless a match holds the page's ISSN: a title or a shared host may name another */}
        {!matches.some((m) => m.reasons.includes('issn') || m.reasons.includes('issn-l')) && (
          <Button size="xs" variant="outline"
            onClick={() => navigate('/admin/journals', { state: { prefill: prefillOf(r) } })}>New journal from this site…</Button>
        )}
      </section>
      <section className={classes.section}>
        <h2>Feeds found</h2>
        {(r.feeds ?? []).length === 0 ? <p className={classes.muted}>No feed found.</p> : (
          <ul>{(r.feeds ?? []).map((f) => <FeedRow key={f.url} f={f} matches={matches} onNote={(n) => { setProblem(null); setNote(n); }} onError={onError} />)}</ul>
        )}
        {hints.length > 0 && (
          <ul className={classes.muted}>
            {hints.map((h) => <li key={`${h.layer}${JSON.stringify(h.config)}`}>Also: {h.layer} <span className={classes.mono}>{JSON.stringify(h.config)}</span></li>)}
          </ul>
        )}
        {(r.notChecked ?? []).length > 0 && (
          <p className={classes.muted}>not checked: time limit — {(r.notChecked ?? []).join(', ')}</p>
        )}
      </section>
      {note && <Alert>{note}</Alert>}
      {problem && <Alert color="red">{problem}</Alert>}
      <div className={classes.actions}>
        <Button size="xs" variant="subtle" loading={again.isPending} onClick={() => again.mutate()}>Look up again</Button>
      </div>
    </div>
  );
}

/** One lookup: polled while the indexer works on it, then its report with the actions. */
export function AdminLookupPage() {
  const { id = '' } = useParams();
  usePageTitle('Admin: site lookup');
  // keyed by the id: a new lookup (also "Look up again") starts its own clock and polls again
  return <LookupView key={id} id={id} />;
}

function LookupView({ id }: { id: string }) {
  const [since] = useState(() => Date.now());
  const [gaveUp, setGaveUp] = useState(false);
  const q = useQuery({
    queryKey: ['admin', 'lookup', id],
    queryFn: () => getLookup(id),
    refetchInterval: (query) => {
      const s = query.state.data?.state;
      return (s === 'QUEUED' || s === 'RUNNING') && !gaveUp ? POLL_MS : false;
    },
    retry: (n, e) => !(e instanceof ApiError && e.status === 404) && n < 2,
  });
  const l = q.data;
  const waiting = l?.state === 'QUEUED' || l?.state === 'RUNNING';
  useEffect(() => {
    if (!waiting) return undefined;
    const t = setTimeout(() => setGaveUp(true), Math.max(0, GIVE_UP_MS - (Date.now() - since)));
    return () => clearTimeout(t);
  }, [waiting, since]);
  const notFound = q.error instanceof ApiError && q.error.status === 404;
  return (
    <div>
      <p><Link to="/admin/journals">← Journals</Link></p>
      <h1 className={styles.pageTitle}>Site lookup</h1>
      {notFound ? <Alert color="red">There is no such lookup (lookups are kept for a week).</Alert> : (
        <QueryState query={q}>
          {l && (
            <>
              <p><SafeUrl value={l.url} /></p>
              {l.state === 'QUEUED' && (gaveUp
                ? <Alert>Still waiting in the queue: the indexer has not started this lookup yet. Reload later.</Alert>
                : <p className={classes.muted}><Loader size="xs" /> Waiting in the queue… the lookup starts when the indexer has a free worker.</p>)}
              {l.state === 'RUNNING' && (gaveUp
                ? <Alert>Still running, reload later. A lookup takes up to 90 seconds.</Alert>
                : <p className={classes.muted}><Loader size="xs" /> Looking up the site… the site's crawl delays apply, so this takes 30 to 90 seconds.</p>)}
              {l.state === 'FAILED' && <Alert color="red">{l.reason ?? 'The lookup failed.'}</Alert>}
              {l.state === 'DONE' && <Result l={l} />}
            </>
          )}
        </QueryState>
      )}
    </div>
  );
}
