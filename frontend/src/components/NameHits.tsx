import type { ReactNode } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { getXr, searchNames, suggestTaxa } from '../api';
import { SciName } from '../ui/SciName';
import classes from '../ui/list.module.css';
import { SuggestionName } from './TaxonPicker';

const MOST = 3;

/** Whether a name belongs to a text search: it starts with the text ("Carab"), or the text with it ("Turdus merula migration"). */
export function nameFits(name: string, q: string): boolean {
  const n = name.replace(/^†/, '').toLowerCase();
  const t = q.trim().replace(/\s+/g, ' ').toLowerCase();
  return n.startsWith(t) || t.startsWith(`${n} `);
}

/** One line: what the links are, then the links. */
const Line = ({ title, items }: { title: string; items: { key: string | number; node: ReactNode }[] }) => (items.length === 0 ? null : (
  <p className={classes.nameLine}>{title}: {items.map((i, n) => <span key={i.key}>{n > 0 && ' · '}{i.node}</span>)}</p>
));

/**
 * The taxa and the names of a text search, above its works: the search reads titles and abstracts, while a name's or
 * taxon's own page has every paper that mentions it. Asked for apart from the works, which never wait for it, and left
 * out when nothing fits or a service fails.
 */
export function NameHits({ q }: { q: string }) {
  const text = q.trim();
  const enabled = text.length >= 3;
  const xr = useQuery({ queryKey: ['xr'], queryFn: getXr, staleTime: Infinity });
  const names = useQuery({ queryKey: ['names', text], queryFn: ({ signal }) => searchNames(text, undefined, signal), enabled, retry: false });
  const taxa = useQuery({
    queryKey: ['suggest', xr.data?.key, text], queryFn: ({ signal }) => suggestTaxa(xr.data!.key, text, signal), enabled: enabled && xr.data !== undefined, retry: false,
  });
  const nameItems = (names.data ?? []).filter((n) => n.works > 0 && nameFits(n.name, text)).slice(0, MOST).map((n) => ({
    key: n.id, node: <><SciName name={n.name} rank={n.rank} kind={n.kind} to={`/name/${n.id}`} /> ({n.works.toLocaleString('en')})</>,
  }));
  const taxonItems = (taxa.data ?? []).filter((t) => /accepted/i.test(t.status ?? '') && nameFits(t.match, text)).slice(0, MOST).map((t) => ({
    key: t.usageId, node: <Link to={`/taxon/${encodeURIComponent(t.usageId)}`}><SuggestionName text={t.match} rank={t.rank} /></Link>,
  }));
  if (!nameItems.length && !taxonItems.length) {
    // a line is held while they are looked up, so that the works below move little when they come
    return names.isLoading || taxa.isLoading ? <p className={classes.nameHits}>Looking for names and taxa…</p> : null;
  }
  return (
    <section aria-label="Names and taxa" className={classes.nameHits}>
      <Line title="Taxa" items={taxonItems} />
      <Line title="Names, with their papers" items={nameItems} />
    </section>
  );
}
