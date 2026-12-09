import type { ReactNode } from 'react';
import { Alert, Loader } from '@mantine/core';
import { ApiError } from '../../api';
import { NOT_ADMIN } from './AdminLayout';
import classes from './admin.module.css';

/** Loading, error (403 reads as "not an admin") or the content. */
export function QueryState({ query, children }: {
  query: { isPending: boolean; isError: boolean; error: unknown };
  children: ReactNode;
}) {
  if (query.isError) {
    const e = query.error;
    return <Alert color="red">{e instanceof ApiError && e.status === 403 ? NOT_ADMIN : (e as Error).message}</Alert>;
  }
  if (query.isPending) return <Loader size="sm" />;
  return <>{children}</>;
}

export const errMessage = (e: unknown) =>
  e instanceof ApiError && e.status === 403 ? NOT_ADMIN : e instanceof ApiError && e.status === 409 ? 'Already exists.'
    : e instanceof ApiError && e.status === 400 ? 'The server refused this input.' : (e as Error).message;

/** A link only for http(s) URLs; the URL is always shown as text next to it. */
export function SafeUrl({ value }: { value: unknown }) {
  const s = String(value ?? '');
  let ok = false;
  try { const u = new URL(s); ok = u.protocol === 'http:' || u.protocol === 'https:'; } catch { /* not a URL */ }
  return ok ? <><span>{s}</span> (<a href={s} rel="noopener noreferrer nofollow" target="_blank">open</a>)</> : <span>{s}</span>;
}

/** The layers an admin may add a route of, and what a route's config holds per layer (the example the config field shows). */
export const ROUTE_LAYERS = ['OAI', 'MAGTECH', 'EUROPEPMC', 'FEED', 'ZENODO', 'DATACITE', 'JSTAGE'];
export const CONFIG_EXAMPLE: Record<string, string> = {
  OAI: '{"base":"https://…/oai","set":"…","prefix":"oai_dc"}',
  MAGTECH: '{"site":"https://…","issn":"…"}',
  EUROPEPMC: '{"issns":["…"]}',
  FEED: '{"url":"https://…/feed"}',
  ZENODO: '{"community":"…"}',
  DATACITE: '{"prefix":"10.…"}',
  JSTAGE: '{"cdjournal":"…"}',
};

/** The site's opt-out that stopped a route (a Content-Signal such as search=no), shown beside its status. */
export function OptOut({ value }: { value?: string | null }) {
  return value ? <div><span className={classes.flagRed}>opted out: {value}</span></div> : null;
}

/** What "New journal from this site" hands to the "Add a journal" form (router state of the Journals page). */
export type JournalPrefill =
  | { by: 'issn'; issn: string; title: string }
  | { by: 'site'; title: string; homepage: string; layer?: string; config?: Record<string, unknown> };
