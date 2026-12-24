import { useState, type ReactNode } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Text } from '@mantine/core';
import { ApiError, getTaxonTree, type TaxonCount } from '../api';
import { loadFailed } from '../ui/NotFound';
import { SciName } from '../ui/SciName';
import { Rule } from '../ui/Rule';
import list from '../ui/list.module.css';
import work from '../ui/work.module.css';

const count = (n: number | null) => (n === null ? null : <span className={list.count}>{n.toLocaleString('en')}</span>);

/** A taxon of the tree as the work page draws it: the name in its rank's style, "All" for the shared root. */
function Name({ t }: { t: TaxonCount }) {
  return t.id === null ? <>All taxa</> : <SciName name={t.name} rank={t.rank} />;
}

/**
 * The COL taxa of the works in scope (all works, a year range or one journal; the nightly figures of `/api/stats/taxa`)
 * as a tree to drill into, in the style of a work's name tree. Only the path from the lowest common root to the focus
 * shows, on one line, and the focus's children below it, each with its number of papers. A child opens it, a taxon on
 * the path goes back up to it, the root (or "All") clears the focus (`onFocus(undefined)`). Nothing shows without taxa.
 */
export function TaxonTreeFacet({ focus, source, collection, yearFrom, yearTo, acts = false, onFocus, note, side = false }: {
  focus?: string;
  source?: string;
  /** A collection slug: the journals of the collection (not together with years). */
  collection?: string;
  yearFrom?: string;
  yearTo?: string;
  /** Count only papers with a nomenclatural act on a name under each taxon. */
  acts?: boolean;
  onFocus: (id: string | undefined, label?: string) => void;
  /** A line under the tree, e.g. what the counts cover. */
  note?: ReactNode;
  /** Spaced for a detail page's side column (nothing at all while there is no tree). */
  side?: boolean;
}) {
  // "Show all" belongs to one focus: a new focus starts with the first children again
  const [allOf, setAllOf] = useState<string | null>(null);
  const all = allOf === (focus ?? '');
  const q = useQuery({
    queryKey: ['taxon-tree', focus, source, collection, yearFrom, yearTo, acts, all],
    queryFn: ({ signal }) => getTaxonTree({ taxon: focus, source, collection, yearFrom, yearTo, acts, all }, signal),
    placeholderData: (prev) => prev,
    staleTime: 600_000,
  });
  const head = (
    <>
      <Rule />
      <h3 className={list.facetTitle}>Taxa</h3>
    </>
  );
  const frame = (body: ReactNode) => (side ? <div className={list.sideFacet}>{body}</div> : body);
  if (loadFailed(q)) {
    const missing = q.error instanceof ApiError && q.error.status === 404;
    return frame(
      <section className={list.facet}>
        {head}
        <Text size="sm" c="dimmed">{missing ? 'This taxon has no place in the tree (a synonym or not placed).' : (q.error as Error).message}</Text>
        {focus ? <button type="button" className={work.treeStep} onClick={() => onFocus(undefined)}>Show all taxa</button> : null}
      </section>
    );
  }
  const tree = q.data;
  if (!tree || !tree.path.length) return null;
  const last = tree.path[tree.path.length - 1];
  return frame(
    <section className={list.facet}>
      {head}
      <ul className={work.tree} aria-label="Taxa">
        <li>
          <span className={work.treePath}>
            <span>
              {tree.path.map((t, i) => {
                const isLast = i === tree.path.length - 1;
                return (
                  <span key={t.id ?? 'all'}>
                    {i > 0 ? <span className={work.treeTaxon} aria-hidden> › </span> : null}
                    {isLast
                      ? <span className={work.treeName} aria-current="true"><Name t={t} /></span>
                      : (
                        <button type="button" className={`${work.treeStep} ${work.treeTaxon}`}
                          onClick={() => (t.id === null || t.id === tree.rootId ? onFocus(undefined) : onFocus(t.id, t.name))}>
                          <Name t={t} />
                        </button>
                      )}
                  </span>
                );
              })}
            </span>
            {count(last.works)}
          </span>
          {tree.children.length ? (
            <ul className={work.tree}>
              {tree.children.map((c) => (
                <li key={c.id}>
                  <button type="button" className={`${list.row} ${work.treeChild}`} onClick={() => onFocus(c.id ?? undefined, c.name)}>
                    <span className={list.label}><SciName name={c.name} rank={c.rank} /></span>
                    {count(c.works)}
                  </button>
                </li>
              ))}
              {tree.childrenTotal > tree.children.length ? (
                <li>
                  <button type="button" className={work.treeStep} onClick={() => setAllOf(focus ?? '')}>
                    Show all {tree.childrenTotal.toLocaleString('en')}
                  </button>
                </li>
              ) : null}
            </ul>
          ) : null}
        </li>
      </ul>
      {note ? <Text size="xs" c="dimmed" mt={4}>{note}</Text> : null}
    </section>
  );
}
