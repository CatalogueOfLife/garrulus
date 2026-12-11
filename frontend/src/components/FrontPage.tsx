import type { ReactNode } from 'react';
import { useQuery } from '@tanstack/react-query';
import { searchWorks, TAXGROUP_NONE, TAXGROUP_NONE_LABEL, withNamedDefault, type NameRef, type TaxGroup, type WorkFilter, type WorkSummary } from '../api';
import { BriefItem, FrontItem } from '../ui/FrontItem';
import classes from '../ui/frontPage.module.css';

/**
 * The taxonomic groups offered as chips on design Newspaper's front page (the mockup's five, so the chips and the search
 * field share one row), in this order, each when it has works. A group chosen elsewhere (the sidebar) is added at the
 * end; the full list stays in "All filters".
 */
export const FRONT_GROUPS = ['Animals', 'Insects', 'Plants', 'Fungi', 'Prokaryotes'];

/**
 * The keys a front page may carry: anything else (a query, a code, a year, ...) shows the list with its sidebar, and so
 * does any page after the first (older works).
 */
const FRONT_KEYS = new Set(['taxgroup', 'hasActs', 'hasNames', 'limit']);

/** Whether design Newspaper shows this search as the newspaper front page. */
export function isFrontPageFilter(filter: WorkFilter): boolean {
  return Object.entries(filter).every(([k, v]) => FRONT_KEYS.has(k) || (k === 'offset' && v === '0') || v === undefined || v === '' || (Array.isArray(v) && v.length === 0));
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
  const base: WorkFilter = withNamedDefault({ hasActs: filter.hasActs, hasNames: filter.hasNames, limit: '1' });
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
        const none = g === TAXGROUP_NONE;
        const n = byGroup.get(none ? '' : g);
        return (
          <li key={g}>
            <button type="button" className={classes.chip} aria-pressed={on}
              onClick={() => onChange({ taxgroup: on ? undefined : g, offset: undefined })}>
              {none ? TAXGROUP_NONE_LABEL : g}{n !== undefined ? ` ${n.toLocaleString('en')}` : ''}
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

/** The big slots: the lead row's three, the feature and the two stories beside each other under it. */
const BIG = 6;
/** The briefs in the column beside the feature; the others run in three columns below. */
const RAIL = 5;

export interface FrontLayout {
  lead: WorkSummary[];
  feature?: WorkSummary;
  pair: WorkSummary[];
  rail: WorkSummary[];
  more: WorkSummary[];
}

/** The ranks of a species and below it (lower case, `_` as space); any other known rank is above species. */
const SPECIES_RANKS = new Set([
  'species', 'subspecies', 'infraspecific name', 'infrasubspecific name', 'variety', 'subvariety', 'form', 'subform',
  'forma specialis', 'natio', 'proles', 'morph', 'aberration', 'lusus', 'convariety', 'grex', 'strain', 'pathovar',
  'biovar', 'serovar', 'chemovar', 'morphovar', 'phagovar', 'chemoform', 'cultivar', 'cultivar group',
]);
const UNKNOWN_RANKS = new Set(['', 'unranked', 'other']);
/** A genus (optionally a subgenus in parentheses) followed by a lower-case epithet: a binomial or longer. */
const BINOMIAL = /^[A-Z][a-z-]+(?: \([A-Z][a-z-]+\))? ×?[a-z-]{2,}/;

/**
 * Whether the name is a species or below: by its rank (the COL usage's, else the parsed one), else by its shape. A lone
 * capitalised word ("Multiplex", "Xenium") is the finder's most common false hit; a binomial rarely is.
 */
export function isSpeciesLevel(n: NameRef): boolean {
  if (n.kind?.toUpperCase() === 'OTU') return false;
  for (const r of [n.usageRank, n.rank]) {
    const rank = (r ?? '').trim().toLowerCase().replace(/_/g, ' ');
    if (!UNKNOWN_RANKS.has(rank)) return SPECIES_RANKS.has(rank);
  }
  return BINOMIAL.test(n.name.trim());
}

/** The news value of a work: 2 with new names, 1 with a main name of a species or below, else 0. */
function newsValue(w: WorkSummary): number {
  if (w.hasActs) return 2;
  return w.mainNames.some(isSpeciesLevel) ? 1 : 0;
}

/**
 * Places a page of works (newest first) on the front page by news value: works with new names take the big slots
 * first, then works with a main name of a species or below, then the newest others; the big slots and the briefs each
 * keep the date order, so the lead is the newest of the big six.
 */
export function arrangeFront(works: WorkSummary[]): FrontLayout {
  const chosen = new Set([2, 1, 0].flatMap((v) => works.filter((w) => newsValue(w) === v)).slice(0, BIG));
  const big = works.filter((w) => chosen.has(w));
  const briefs = works.filter((w) => !chosen.has(w));
  return { lead: big.slice(0, 3), feature: big[3], pair: big.slice(4), rail: briefs.slice(0, RAIL), more: briefs.slice(RAIL) };
}

/**
 * The works as a newspaper front page: the lead row of three; the feature with two stories under it beside the
 * "In brief" column; the remaining briefs in three columns; then `footer` (the way to older works).
 */
export function FrontGrid({ works, taxGroups, footer }: { works: WorkSummary[]; taxGroups: TaxGroup[]; footer?: ReactNode }) {
  const { lead, feature, pair, rail, more } = arrangeFront(works);
  return (
    <>
      <ul className={classes.lead}>
        {lead.map((w, i) => <li key={w.id}><FrontItem work={w} size={i === 0 ? 'lead' : 'second'} /></li>)}
      </ul>
      {feature || rail.length ? (
        <div className={classes.band}>
          <div className={classes.bandMain}>
            {feature ? <FrontItem work={feature} size="feature" /> : null}
            {pair.length ? (
              <ul className={classes.pair}>
                {pair.map((w) => <li key={w.id}><FrontItem work={w} /></li>)}
              </ul>
            ) : null}
          </div>
          {rail.length ? (
            <section className={classes.rail} aria-labelledby="in-brief">
              <h3 id="in-brief" className={classes.railHead}>In brief</h3>
              <ul className={classes.briefs}>
                {rail.map((w) => <li key={w.id}><BriefItem work={w} taxGroups={taxGroups} /></li>)}
              </ul>
            </section>
          ) : null}
        </div>
      ) : null}
      {more.length ? (
        <ul className={classes.grid} aria-label="More in brief">
          {more.map((w) => <li key={w.id}><BriefItem work={w} taxGroups={taxGroups} /></li>)}
        </ul>
      ) : null}
      {footer ? <div className={classes.footer}>{footer}</div> : null}
    </>
  );
}
