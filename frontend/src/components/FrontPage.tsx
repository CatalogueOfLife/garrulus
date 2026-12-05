import type { ReactNode } from 'react';
import { useQuery } from '@tanstack/react-query';
import { searchWorks, type WorkFilter, type WorkSummary } from '../api';
import { FrontItem } from '../ui/FrontItem';
import classes from '../ui/frontPage.module.css';

/**
 * The taxonomic groups offered as chips on design Newspaper's front page (the mockup's five, so the chips and the search
 * field share one row), in this order, each when it has works. A group chosen elsewhere (the sidebar) is added at the
 * end; the full list stays in "All filters".
 */
export const FRONT_GROUPS = ['Animals', 'Insects', 'Plants', 'Fungi', 'Prokaryotes'];

/** The keys a front page may carry: anything else (a query, a code, a year, ...) shows the list with its sidebar. */
const FRONT_KEYS = new Set(['taxgroup', 'hasActs', 'offset', 'limit']);

/** Whether design Newspaper shows this search as the newspaper front page. */
export function isFrontPageFilter(filter: WorkFilter): boolean {
  return Object.entries(filter).every(([k, v]) => FRONT_KEYS.has(k) || v === undefined || v === '' || (Array.isArray(v) && v.length === 0));
}

/**
 * The chips: the front groups with their number of works (counted without the chosen group, so every chip keeps its
 * count while one is chosen), "New names only" and "All filters".
 */
export function FrontChips({ filter, onChange, filtersOpen, onToggleFilters }: {
  filter: WorkFilter;
  onChange: (patch: WorkFilter) => void;
  filtersOpen: boolean;
  onToggleFilters: () => void;
}) {
  const base: WorkFilter = { hasActs: filter.hasActs, limit: '1' };
  const counts = useQuery({
    queryKey: ['front-chips', base],
    queryFn: () => searchWorks(base, ['taxgroup']),
    staleTime: 600_000,
  });
  const byGroup = new Map((counts.data?.facets.taxgroup ?? []).map((f) => [f.value, f.count]));
  const groups = FRONT_GROUPS.filter((g) => (byGroup.get(g) ?? 0) > 0 || g === filter.taxgroup);
  if (filter.taxgroup && !groups.includes(filter.taxgroup)) groups.push(filter.taxgroup);
  const newOnly = filter.hasActs === 'true';
  return (
    <ul className={classes.chips} aria-label="Front page filters">
      {groups.map((g) => {
        const on = filter.taxgroup === g;
        const n = byGroup.get(g);
        return (
          <li key={g}>
            <button type="button" className={classes.chip} aria-pressed={on}
              onClick={() => onChange({ taxgroup: on ? undefined : g, offset: undefined })}>
              {g}{n !== undefined ? ` ${n.toLocaleString('en')}` : ''}
            </button>
          </li>
        );
      })}
      <li>
        <button type="button" className={classes.chip} aria-pressed={newOnly}
          onClick={() => onChange({ hasActs: newOnly ? undefined : 'true', offset: undefined })}>
          New names only
        </button>
      </li>
      <li>
        <button type="button" className={classes.chip} aria-expanded={filtersOpen} aria-controls="search-filters"
          onClick={onToggleFilters}>
          All filters
        </button>
      </li>
    </ul>
  );
}

/** The works as newspaper columns: the first three in the lead row, the rest in three columns below. */
export function FrontGrid({ works, pager }: { works: WorkSummary[]; pager?: ReactNode }) {
  const [first, ...rest] = works;
  const lead = rest.slice(0, 2);
  const below = rest.slice(2);
  return (
    <>
      <ul className={classes.lead}>
        {first ? <li><FrontItem work={first} size="lead" /></li> : null}
        {lead.map((w) => <li key={w.id}><FrontItem work={w} size="second" /></li>)}
      </ul>
      {below.length ? (
        <ul className={classes.grid}>
          {below.map((w) => <li key={w.id}><FrontItem work={w} /></li>)}
        </ul>
      ) : null}
      {pager ? <div className={classes.pager}>{pager}</div> : null}
    </>
  );
}
