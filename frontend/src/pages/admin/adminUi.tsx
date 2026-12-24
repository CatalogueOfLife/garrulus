import type { ReactNode } from 'react';
import { Alert, Loader } from '@mantine/core';
import { ApiError, type RouteHolder } from '../../api';
import { loadFailed } from '../../ui/NotFound';
import { NOT_ADMIN } from './AdminLayout';
import classes from './admin.module.css';

/**
 * Loading, error (403 reads as "not an admin") or the content. A failed refetch keeps the content, with a line that
 * says how old it is; a 403 or 404 on a refetch replaces it.
 */
export function QueryState({ query, children }: {
  query: { isPending: boolean; isError: boolean; error: unknown; data?: unknown; dataUpdatedAt?: number };
  children: ReactNode;
}) {
  const e = query.error;
  const forbidden = e instanceof ApiError && e.status === 403;
  if (query.isError && (forbidden || loadFailed(query))) {
    return <Alert color="red">{forbidden ? NOT_ADMIN : (e as Error).message}</Alert>;
  }
  if (query.isPending) return <Loader size="sm" />;
  return (
    <>
      {query.isError && (
        <p className={classes.muted} role="status">
          Could not refresh ({(e as Error).message}): shown as of {timeText(new Date(query.dataUpdatedAt ?? 0).toISOString())}.
        </p>
      )}
      {children}
    </>
  );
}

/** A compact local time: the clock for today, "Dec 10 07:41" for other days. */
export function timeText(iso: string | null | undefined, now = new Date()): string {
  if (!iso) return '';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '';
  const clock = d.toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit' });
  if (d.toDateString() === now.toDateString()) return clock;
  return `${d.toLocaleDateString('en', { month: 'short', day: 'numeric' })} ${clock}`;
}

/** What a 409 that names the route holding a feed URL says (`{routeId, sourceId, sourceTitle}`), else null. */
export function holderText(e: unknown): string | null {
  if (!(e instanceof ApiError) || e.status !== 409) return null;
  const h = (e.body ?? {}) as RouteHolder;
  if (h.routeId === undefined) return null;
  return h.sourceId == null ? `This URL is already a publisher feed (route ${h.routeId}).`
    : `This URL is already the feed of ${h.sourceTitle ?? `journal ${h.sourceId}`} (route ${h.routeId}).`;
}

export const errMessage = (e: unknown) =>
  e instanceof ApiError && e.status === 403 ? NOT_ADMIN : holderText(e) ?? (e instanceof ApiError && e.status === 409 ? 'Already exists.'
    : e instanceof ApiError && e.status === 400 ? 'The server refused this input.' : (e as Error).message);

/** A link only for http(s) URLs; the URL is always shown as text next to it. */
export function SafeUrl({ value, asLink = false }: { value: unknown; asLink?: boolean }) {
  const s = String(value ?? '');
  let ok = false;
  try { const u = new URL(s); ok = u.protocol === 'http:' || u.protocol === 'https:'; } catch { /* not a URL */ }
  if (!ok) return <span>{s}</span>;
  // asLink: the address itself is the link, without the "(open)" after it
  return asLink ? <a href={s} rel="noopener noreferrer nofollow" target="_blank">{s}</a>
    : <><span>{s}</span> (<a href={s} rel="noopener noreferrer nofollow" target="_blank">open</a>)</>;
}

/** The layers an admin may add a route of, and what a route's config holds per layer (the example the config field shows). */
export const ROUTE_LAYERS = ['OAI', 'MAGTECH', 'EUROPEPMC', 'FEED', 'ZENODO', 'DATACITE', 'JSTAGE', 'HTML'];
export const CONFIG_EXAMPLE: Record<string, string> = {
  OAI: '{"base":"https://…/oai","set":"…","prefix":"oai_dc"}',
  MAGTECH: '{"site":"https://…","issn":"…"}',
  EUROPEPMC: '{"issns":["…"]}',
  FEED: '{"url":"https://…/feed"}',
  ZENODO: '{"community":"…"}',
  DATACITE: '{"prefix":"10.…"}',
  JSTAGE: '{"cdjournal":"…"}',
  HTML: '{"adapter":"…"}',
};

/** The site's opt-out that stopped a route (a Content-Signal such as search=no), shown beside its status. */
export function OptOut({ value }: { value?: string | null }) {
  return value ? <div><span className={classes.flagRed}>opted out: {value}</span></div> : null;
}

/** What "New journal from this site" hands to the "Add a journal" form (router state of the Journals page). */
export type JournalPrefill =
  | { by: 'issn'; issn: string; title: string }
  | { by: 'site'; title: string; homepage: string; layer?: string; config?: Record<string, unknown> };
