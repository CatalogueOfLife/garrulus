import { useEffect, useState } from 'react';
import { Alert, Button, Pagination, Skeleton, TextInput, UnstyledButton } from '@mantine/core';
import { useQuery } from '@tanstack/react-query';
import { Link, useSearchParams } from 'react-router-dom';
import { ApiError, filterFromParams, filterToParams, getClbTaxon, getTaxGroups, getXr, listSources, searchWorks, TAXGROUP_NONE, withNamedDefault, type FacetName, type WorkFilter } from '../api';
import { withMentionedIn } from '../components/MentionedInFilter';
import { FilterChips } from '../components/FilterChips';
import { FollowActions } from '../components/FollowActions';
import { FilterSidebar, activeFilterCount } from '../components/FilterSidebar';
import { FrontChips, FrontGrid, isFrontPageFilter } from '../components/FrontPage';
import { NameHits } from '../components/NameHits';
import { WorkList } from '../components/WorkList';
import { HeadRow } from '../ui/HeadRow';
import { loadFailed } from '../ui/NotFound';
import { PageHeader } from '../ui/PageHeader';
import { SideColumn } from '../ui/SideColumn';
import frame from '../ui/frame.module.css';
import classes from '../ui/list.module.css';
import { useDesign } from '../design';
import front from '../ui/frontPage.module.css';
import { usePageTitle } from '../usePageTitle';

const FACETS: FacetName[] = ['code', 'taxgroup', 'level', 'hasActs', 'hasNames', 'language', 'mentionedIn'];
const PAGE_SIZE = 20;
/** The last work the API pages to: an offset of at most 10,000. */
const REACHABLE = 10_000 + PAGE_SIZE;

const SearchGlyph = () => (
  <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" aria-hidden="true" focusable="false">
    <circle cx="10" cy="10" r="7" />
    <path d="M15.5 15.5 21 21" />
  </svg>
);

export function SearchPage() {
  usePageTitle('Search');
  const [params, setParams] = useSearchParams();
  const [filtersOpen, setFiltersOpen] = useState(false);
  const filter = filterFromParams(params);
  const givenLabel = params.get('taxonLabel') ?? undefined;
  // named works unless the address says otherwise (hasNames=all: every work)
  const apiFilter: WorkFilter = withNamedDefault({ ...filter, limit: String(PAGE_SIZE) });
  // the field follows the URL (back, forward, links) but is not remounted, so it keeps the focus after Enter
  const [text, setText] = useState(filter.q ?? '');
  useEffect(() => setText(filter.q ?? ''), [filter.q]);

  const works = useQuery({
    queryKey: ['works', apiFilter],
    queryFn: ({ signal }) => searchWorks(apiFilter, FACETS, signal),
    placeholderData: (prev) => prev,
  });
  const groups = useQuery({ queryKey: ['taxgroups'], queryFn: getTaxGroups, staleTime: Infinity });
  // a taxon picked here comes with its label in the address, one from another page's link is looked up
  const xr = useQuery({ queryKey: ['xr'], queryFn: getXr, staleTime: Infinity });
  const taxon = useQuery({
    queryKey: ['clb-taxon', xr.data?.key, filter.taxon],
    queryFn: () => getClbTaxon(xr.data!.key, filter.taxon!),
    enabled: !!filter.taxon && !givenLabel && xr.data !== undefined,
    staleTime: 600_000,
    retry: false,
  });
  const taxonLabel = givenLabel ?? taxon.data?.name.scientificName;
  const sources = useQuery({ queryKey: ['sources-total'], queryFn: () => listSources({ limit: 1 }), staleTime: 3600_000 });
  // design Newspaper: the newspaper front page while the search has no query and no filter but a chip's
  const [design] = useDesign();
  const newspaper = design === 'newspaper';
  const frontPage = newspaper && isFrontPageFilter(filter);
  // the masthead's number of works: all listed works, whatever the filter
  const allWorks = useQuery({
    queryKey: ['works-total'],
    queryFn: () => searchWorks({ limit: '1' }),
    staleTime: 600_000,
    enabled: newspaper,
  });

  const update = (patch: WorkFilter, extra?: { taxonLabel?: string | null }) => {
    // text typed but not sent yet goes with the next choice, which then starts at the first page
    const q = text.trim() || undefined;
    const next = filterToParams({ ...filter, ...patch, ...(q !== filter.q && !('q' in patch) ? { q, offset: undefined } : {}) });
    next.delete('limit');
    const label = extra && 'taxonLabel' in extra ? extra.taxonLabel : givenLabel;
    if (label && next.get('taxon')) next.set('taxonLabel', label);
    setParams(next);
  };

  // a Follow is offered when a taxgroup (not the unknown group: no feed or follow has it) or a taxon is the only filter ("has nomenclatural acts" makes it a follow of new names)
  const alone = (key: 'taxgroup' | 'taxon') => Object.entries(filter).every(([k, v]) => !v || k === key || k === 'offset' || k === 'mentionedIn' || k === 'language'
    || k === 'hasNames' || (k === 'hasActs' && v === 'true') || (key === 'taxon' && k === 'mainSubjectOnly'));
  const groupOnly = alone('taxgroup') && filter.taxgroup !== TAXGROUP_NONE ? filter.taxgroup : undefined;
  const taxonOnly = alone('taxon') ? filter.taxon : undefined;
  const newNamesOnly = filter.hasActs === 'true';
  const activeFilters = activeFilterCount(filter);
  const offset = Number(filter.offset ?? 0);
  const page = Math.floor(offset / PAGE_SIZE) + 1;
  const data = works.data;
  const total = sources.data?.total;
  const lede = total === undefined
    ? 'Garrulus reads journals of biodiversity science every day and lists the scientific names it finds, placed in the Catalogue of Life.'
    : `Garrulus reads ${total.toLocaleString('en')} journals of biodiversity science every day and lists the scientific names it finds, placed in the Catalogue of Life.`;

  const search = (
    <form role="search" onSubmit={(e) => { e.preventDefault(); update({ q: text.trim() || undefined, offset: undefined }); }}>
      <TextInput
        aria-label="Search text"
        placeholder="Search titles and abstracts"
        radius="xl"
        value={text}
        onChange={(e) => setText(e.currentTarget.value)}
        rightSectionPointerEvents="all"
        rightSection={<UnstyledButton type="submit" aria-label="Search" className={classes.searchButton}><SearchGlyph /></UnstyledButton>}
      />
    </form>
  );

  const pager = data && data.total > PAGE_SIZE ? (
    <Pagination
      total={Math.ceil(Math.min(data.total, REACHABLE) / PAGE_SIZE)}
      value={page}
      onChange={(p) => update({ offset: p > 1 ? String((p - 1) * PAGE_SIZE) : undefined })}
    />
  ) : null;

  const followed = groupOnly ? { type: 'TAXGROUP', target: groupOnly, label: groupOnly } as const
    : taxonOnly ? { type: 'TAXON', target: taxonOnly, label: taxonLabel ?? taxonOnly } as const : undefined;
  const followActions = followed && !filter.language?.length
    ? <FollowActions {...followed} newNamesOnly={newNamesOnly}
        feed={withMentionedIn(`/feeds/${followed.type.toLowerCase()}/${encodeURIComponent(followed.target)}.atom`, filter.mentionedIn, newNamesOnly)} mentionedIn={filter.mentionedIn} />
    : undefined;

  const headRow = (
    // the first row: the result count, and the Follow of a lone taxonomic group where every page has its actions
    <HeadRow compact actions={followActions}>
      {/* a status: a screen reader hears what a filter or a search left */}
      <p className={classes.count14} role="status">
        {data ? `${data.total.toLocaleString('en')} ${data.total === 1 ? 'work' : 'works'}` : '\u00a0'}
      </p>
      <FilterChips filter={filter} taxonLabel={taxonLabel} taxonRank={taxon.data?.name.rank} onChange={update} />
      {followed && filter.language?.length ? <p className={classes.count14}>Feeds and follows do not filter by language.</p> : null}
    </HeadRow>
  );

  const results = loadFailed(works) ? (
    <Alert color="red" title="Search failed">
      {works.error instanceof ApiError ? works.error.message : 'The search is unavailable. Try again later.'}
    </Alert>
  ) : !data ? (
    <Skeleton height={120} />
  ) : data.results.length === 0 ? (
    <p>No works match these filters. Remove a filter or widen the year range to see more.</p>
  ) : null;

  // the front page is the first page only: older works continue as the list, from the second page
  const olderParams = filterToParams({ ...filter, offset: String(PAGE_SIZE) });
  olderParams.delete('limit');
  const older = data && data.total > PAGE_SIZE ? <Link to={`/?${olderParams}`}>Older works →</Link> : null;

  if (frontPage) {
    return (
      <>
        <PageHeader variant="big" journals={total} works={allWorks.data?.total} />
        <main className={frame.main}>
          <div className={front.toolbar}>
            <FrontChips filter={filter} onChange={update} filtersOpen={filtersOpen} onToggleFilters={() => setFiltersOpen((o) => !o)} />
            {/* the key keeps the field, and its focus, when a search leaves the front page for the list */}
            <div key="search" className={front.search}>{search}</div>
          </div>
          {filtersOpen ? (
            <div id="search-filters" className={front.filters}>
              <FilterSidebar filter={filter} taxonLabel={taxonLabel} facets={data?.facets ?? {}} taxGroups={groups.data ?? []} onChange={update} />
            </div>
          ) : null}
          {/* the bar holds the total; the count row speaks once a chip filters */}
          {filter.taxgroup || filter.hasActs ? headRow : null}
          <div id="results" tabIndex={-1} role="region" aria-label="Results" className={classes.results} aria-busy={works.isPlaceholderData}>
            <h2 className={classes.srOnly}>Results</h2>
            {results ?? <FrontGrid works={data!.results} taxGroups={groups.data ?? []} footer={older} />}
          </div>
        </main>
      </>
    );
  }

  return (
    <>
      {newspaper
        ? <PageHeader variant="big" journals={total} works={allWorks.data?.total} />
        : <PageHeader variant="big" searchSlot={search} intro={lede} />}
      <main className={frame.main}>
        {newspaper ? (
          <div className={front.toolbar}>
            <div key="search" className={`${front.search} ${front.searchSide}`}>{search}</div>
          </div>
        ) : null}
        {/* the filters come first in the DOM (above the list on narrow screens): keyboard users can jump past them */}
        <a href="#results" className={classes.skip} onClick={(e) => {
          e.preventDefault();
          document.getElementById('results')?.focus();
        }}>
          Skip to results
        </a>
        {headRow}
        <div className={classes.page}>
          <div className={classes.sideWrap}>
            <SideColumn>
              {/* below 1024 px the facet groups fold away behind the pill */}
              <Button variant="default" radius="xl" size="xs" className={classes.filtersToggle}
                aria-expanded={filtersOpen} aria-controls="search-filters" onClick={() => setFiltersOpen((o) => !o)}>
                {activeFilters ? `Filters (${activeFilters})` : 'Filters'}
              </Button>
              <div id="search-filters" className={classes.filtersWrap} data-open={filtersOpen}>
                <FilterSidebar
                  filter={filter}
                  taxonLabel={taxonLabel}
                  facets={data?.facets ?? {}}
                  taxGroups={groups.data ?? []}
                  onChange={update}
                />
                {/* narrow screens: the panel is several screens long, with the works under it */}
                <div className={classes.showWorks}>
                  <Button radius="xl" fullWidth onClick={() => {
                    setFiltersOpen(false);
                    const el = document.getElementById('results');
                    el?.focus({ preventScroll: true });
                    el?.scrollIntoView();
                  }}>
                    {data && !works.isPlaceholderData ? `Show ${data.total.toLocaleString('en')} ${data.total === 1 ? 'work' : 'works'}` : 'Show the works'}
                  </Button>
                </div>
              </div>
            </SideColumn>
          </div>
          <div id="results" tabIndex={-1} role="region" aria-label="Results" className={`${classes.mainCol} ${classes.results}`} aria-busy={works.isPlaceholderData}>
            {/* the outline's level 2 between the wordmark (h1) and the work titles (h3) */}
            <h2 className={classes.srOnly}>Results</h2>
            {filter.q && !offset ? <NameHits q={filter.q} /> : null}
            {results ?? (
              <>
                <WorkList works={data!.results} />
                {pager ? <div className={classes.pager}>{pager}</div> : null}
                {data!.total > REACHABLE ? (
                  <p className={classes.count14}>The pages end after the first {REACHABLE.toLocaleString('en')} works. A filter or a range of years leads to the others.</p>
                ) : null}
              </>
            )}
          </div>
        </div>
      </main>
    </>
  );
}
