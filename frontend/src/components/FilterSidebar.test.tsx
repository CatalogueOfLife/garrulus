import { screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import userEvent from '@testing-library/user-event';
import { activeFilterCount, FilterSidebar, treeScope } from './FilterSidebar';
import { renderApp } from '../test/render';
import { server, taxGroups, xrHandler } from '../test/server';

const noop = () => {};

describe('FilterSidebar', () => {
  it('facetCountsShowNextToOptions', () => {
    server.use(xrHandler);
    renderApp(
      <FilterSidebar
        filter={{}}
        taxGroups={taxGroups}
        onChange={noop}
        facets={{
          code: [{ value: 'ZOOLOGICAL', count: 12 }, { value: 'BOTANICAL', count: 3 }],
          level: [{ value: 'TAXONOMIC', count: 9 }],
          hasActs: [{ value: 'true', count: 4 }],
        }}
      />,
    );
    expect(screen.getByRole('button', { name: 'Zoological 12' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Botanical 3' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Taxonomic 9' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Has nomenclatural acts 4' })).toBeInTheDocument();
  });

  it('theTaxonTreeFollowsAYearOrAJournalOnly', () => {
    expect(treeScope({})).toEqual({});
    expect(treeScope({ taxon: 'O', hasNames: 'all', offset: '20', yearFrom: '2025', yearTo: '2025' }))
      .toEqual({ yearFrom: '2025', yearTo: '2025' });
    expect(treeScope({ source: '7', mentionedIn: [], language: [] })).toEqual({ source: '7' });
    expect(treeScope({ source: '7', yearFrom: '2025' })).toBeNull();
    expect(treeScope({ taxgroup: 'Insects' })).toBeNull();
    // works without names have no taxa
    expect(treeScope({ hasNames: 'false' })).toBeNull();
    expect(treeScope({ level: ['TAXONOMIC'] })).toBeNull();
    // with acts the tree counts papers with an act on a name of each taxon; it has no count of papers without
    expect(treeScope({ hasActs: 'true', yearFrom: '2025' })).toEqual({ yearFrom: '2025', acts: true });
    expect(treeScope({ hasActs: 'false' })).toBeNull();
    // a collection scopes the tree, but not together with years (the API refuses both)
    expect(treeScope({ collection: 'zobodat', hasNames: 'all' })).toEqual({ collection: 'zobodat' });
    expect(treeScope({ collection: 'zobodat', yearFrom: '2025' })).toBeNull();
  });

  it('theTaxonTreeSetsTheTaxonFilter', async () => {
    server.use(xrHandler);
    const seen: URLSearchParams[] = [];
    server.use(http.get('/api/stats/taxa', ({ request }) => {
      seen.push(new URL(request.url).searchParams);
      return HttpResponse.json({ path: [{ id: 'O', name: 'Araneae', rank: 'order', works: 9 }],
        children: [{ id: 'F1', name: 'Araneidae', rank: 'family', works: 4 }], childrenTotal: 1 });
    }));
    const onChange = vi.fn();
    renderApp(<FilterSidebar filter={{ yearFrom: '2025', yearTo: '2025' }} taxGroups={taxGroups} onChange={onChange} facets={{}} />);
    const tree = await screen.findByRole('list', { name: 'Taxa' });
    expect(seen[0].get('yearFrom')).toBe('2025');
    await userEvent.setup().click(within(tree).getByRole('button', { name: /Araneidae/ }));
    expect(onChange).toHaveBeenCalledWith({ taxon: 'F1', offset: undefined }, { taxonLabel: 'Araneidae' });
  });

  it('otherFiltersHideTheTaxonTree', async () => {
    server.use(xrHandler);
    let asked = false;
    server.use(http.get('/api/stats/taxa', () => {
      asked = true;
      return HttpResponse.json({ path: [], children: [], childrenTotal: 0 });
    }));
    renderApp(<FilterSidebar filter={{ taxgroup: 'Insects' }} taxGroups={taxGroups} onChange={noop} facets={{}} />);
    expect(screen.getByText('The taxon tree shows without filters other than years, a journal or acts.')).toBeInTheDocument();
    await waitFor(() => expect(asked).toBe(false));
  });

  it('namesComeRightAfterTheTaxonField', () => {
    server.use(xrHandler);
    renderApp(<FilterSidebar filter={{}} taxGroups={taxGroups} onChange={noop} facets={{}} />);
    const headings = screen.getAllByRole('heading', { level: 3 }).map((h) => h.textContent);
    expect(headings.slice(0, 3)).toEqual(['Taxon', 'Names', 'Taxonomic group']);
  });

  it('namesAreOnByDefaultAndToggleApartFromActs', async () => {
    server.use(xrHandler);
    const onChange = vi.fn();
    const facets = { hasNames: [{ value: 'true', count: 1200 }], hasActs: [{ value: 'true', count: 40 }, { value: 'false', count: 1160 }] };
    const { unmount } = renderApp(<FilterSidebar filter={{}} taxGroups={taxGroups} onChange={onChange} facets={facets} />);
    const names = within(screen.getByRole('list', { name: 'Names' }));
    const named = names.getByRole('button', { name: /Has scientific names\s*1,200/ });
    expect(named).toHaveAttribute('aria-current', 'true');
    expect(names.getByRole('button', { name: /Has nomenclatural acts\s*40/ })).not.toHaveAttribute('aria-current');
    await userEvent.click(named);
    expect(onChange).toHaveBeenLastCalledWith({ hasNames: 'all', offset: undefined });
    await userEvent.click(names.getByRole('button', { name: /Has nomenclatural acts/ }));
    expect(onChange).toHaveBeenLastCalledWith({ hasActs: 'true', offset: undefined });
    unmount();

    renderApp(<FilterSidebar filter={{ hasNames: 'all', hasActs: 'true' }} taxGroups={taxGroups} onChange={onChange} facets={facets} />);
    const all = within(screen.getByRole('list', { name: 'Names' }));
    expect(all.getByRole('button', { name: /Has scientific names/ })).not.toHaveAttribute('aria-current');
    expect(all.getByRole('button', { name: /Has nomenclatural acts/ })).toHaveAttribute('aria-current', 'true');
    await userEvent.click(all.getByRole('button', { name: /Has scientific names/ }));
    expect(onChange).toHaveBeenLastCalledWith({ hasNames: undefined, offset: undefined });
    await userEvent.click(all.getByRole('button', { name: /Has nomenclatural acts/ }));
    expect(onChange).toHaveBeenLastCalledWith({ hasActs: undefined, offset: undefined });
  });

  it('countsSwitchingNamesOffAsAFilter', () => {
    expect(activeFilterCount({})).toBe(0);
    expect(activeFilterCount({ hasNames: 'true' })).toBe(0);
    expect(activeFilterCount({ hasNames: 'all' })).toBe(1);
    expect(activeFilterCount({ hasNames: 'false', hasActs: 'true' })).toBe(2);
  });

  it('taxgroupOptionsShowIcons', () => {
    server.use(xrHandler);
    const { container } = renderApp(
      <FilterSidebar filter={{}} taxGroups={[...taxGroups].reverse()} onChange={noop} facets={{ taxgroup: [{ value: 'Insects', count: 5 }] }} />,
    );
    // the icon is decoration next to the visible label: the row is named once
    const insects = screen.getByRole('button', { name: 'Insects 5' });
    expect(insects.querySelector('img')).toHaveAttribute('src', 'https://icons.example/insects.svg');
    expect(insects.querySelector('img')).toHaveAttribute('alt', '');
    expect(screen.getByRole('button', { name: 'Animals' })).toBeInTheDocument();
    expect(container.querySelectorAll('img:not([alt=""])')).toHaveLength(0);
    // hierarchical: the parent comes before its child whatever the input order
    const rows = screen.getAllByRole('button', { name: /^(Animals|Insects)/ }).map((b) => b.textContent);
    expect(rows.findIndex((t) => t?.startsWith('Animals'))).toBeLessThan(rows.findIndex((t) => t?.startsWith('Insects')));
  });

  it('disciplineIsChosenByName', async () => {
    server.use(xrHandler);
    const onChange = vi.fn();
    renderApp(<FilterSidebar filter={{ subfield: '1109' }} taxGroups={taxGroups} onChange={onChange} facets={{}} />);
    const select = screen.getByLabelText('Discipline') as HTMLSelectElement;
    expect(select.value).toBe('1109');
    expect(await screen.findByRole('option', { name: 'Insect Science' })).toHaveAttribute('title', '1109');
    await userEvent.selectOptions(select, 'Ecology');
    expect(onChange).toHaveBeenCalledWith({ subfield: '2303', offset: undefined });
    await userEvent.selectOptions(select, 'Any');
    expect(onChange).toHaveBeenLastCalledWith({ subfield: undefined, offset: undefined });
  });

  it('languageFacetNames', async () => {
    server.use(xrHandler);
    const seen: object[] = [];
    renderApp(
      <FilterSidebar filter={{}} taxGroups={taxGroups} onChange={(p) => seen.push(p)}
        facets={{ language: [{ value: 'de', count: 5 }, { value: 'zh', count: 2 }, { value: '', count: 7 }] }} />,
    );
    expect(screen.getByRole('button', { name: 'German 5' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Chinese 2' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Undecided 7' }));
    await userEvent.click(screen.getByRole('button', { name: 'German 5' }));
    expect(seen).toEqual([{ language: ['none'], offset: undefined }, { language: ['de'], offset: undefined }]);
  });

  it('unknownTaxgroupIsTheLastGroupAndSelectsNone', async () => {
    server.use(xrHandler);
    const seen: object[] = [];
    renderApp(
      <FilterSidebar filter={{}} taxGroups={taxGroups} onChange={(p) => seen.push(p)}
        facets={{ taxgroup: [{ value: 'Insects', count: 5 }, { value: '', count: 7 }] }} />,
    );
    const rows = within(screen.getByRole('list', { name: 'Taxonomic group' })).getAllByRole('button').map((b) => b.textContent);
    expect(rows.at(-1)).toBe('Unknown7');
    await userEvent.click(screen.getByRole('button', { name: 'Unknown 7' }));
    expect(seen).toEqual([{ taxgroup: 'none', offset: undefined }]);
  });

  it('mentionedInIsAFacetWithCounts', async () => {
    server.use(xrHandler);
    const changes: object[] = [];
    renderApp(<FilterSidebar filter={{ taxgroup: 'Insects', mentionedIn: ['TITLE'] }} taxGroups={taxGroups}
      facets={{ mentionedIn: [{ value: 'TITLE', count: 3 }, { value: 'ABSTRACT', count: 8 }, { value: 'BODY', count: 0 }] }}
      onChange={(p) => changes.push(p)} />);
    const facet = screen.getByRole('list', { name: 'Mentioned in' });
    expect(within(facet).queryByRole('checkbox')).toBeNull();
    expect(within(facet).getByRole('button', { name: 'Title 3' })).toHaveAttribute('aria-current', 'true');
    expect(within(facet).getByRole('button', { name: 'Full text 0' })).toBeInTheDocument();
    await userEvent.click(within(facet).getByRole('button', { name: 'Abstract 8' }));
    // a second click on the current part clears it
    await userEvent.click(within(facet).getByRole('button', { name: 'Title 3' }));
    expect(changes).toEqual([{ mentionedIn: ['ABSTRACT'], offset: undefined }, { mentionedIn: undefined, offset: undefined }]);
  });
});
