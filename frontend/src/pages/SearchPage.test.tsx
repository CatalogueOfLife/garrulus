import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { SearchPage } from './SearchPage';
import { activeFilterCount } from '../components/FilterSidebar';
import { server, work, emptyPage, taxGroupHandler, xrHandler, sourcesHandler, meBody } from '../test/server';
import { renderApp } from '../test/render';
import { isFrontPageFilter } from '../components/FrontPage';

/** The list's requests: the masthead's total and the front page's chips ask for one work and are answered apart. */
function onWorks(answer: (q: URLSearchParams, request: Request) => Response | Promise<Response>) {
  return http.get('/api/works', ({ request }) => {
    const q = new URL(request.url).searchParams;
    return q.get('limit') === '1' ? HttpResponse.json(emptyPage) : answer(q, request);
  });
}

/** The second page: the list with its sidebar, without any filter (the first page is the front page). */
const LIST = '/?offset=20';

describe('SearchPage: the list', () => {
  it('showsARemovableCollectionChipAndFiltersByIt', async () => {
    const seen: URLSearchParams[] = [];
    server.use(
      xrHandler, taxGroupHandler, sourcesHandler(),
      http.get('/api/collections/zobodat', () => HttpResponse.json({
        slug: 'zobodat', kind: 'CURATED', domain: null, title: 'ZOBODAT', description: null, homepage: null, journals: 2, journalIds: [7],
      })),
      onWorks((q) => {
        seen.push(q);
        return HttpResponse.json({ ...emptyPage, total: 1, results: [work(1, 'Carabid revision')] });
      }),
    );
    renderApp(<SearchPage />, '/?collection=zobodat');
    expect(await screen.findByText('Carabid revision')).toBeInTheDocument();
    expect(seen[0].get('collection')).toBe('zobodat');
    expect(await screen.findByText('Collection: ZOBODAT')).toBeInTheDocument();
    expect(activeFilterCount({ collection: 'zobodat' })).toBe(1);
    await userEvent.click(screen.getByRole('button', { name: 'Remove collection filter' }));
    await waitFor(() => expect(screen.getByTestId('location').textContent).not.toContain('collection'));
    await waitFor(() => expect(screen.queryByText('Collection: ZOBODAT')).toBeNull());
  });

  it('aTextSearchLinksTheNamesAndTaxaItFits', async () => {
    server.use(
      xrHandler,
      taxGroupHandler,
      sourcesHandler(),
      http.get('/api/names', ({ request }) => {
        expect(new URL(request.url).searchParams.get('q')).toBe('carabus');
        return HttpResponse.json([
          { id: 5, name: 'Carabus', kind: 'UNINOMIAL', rank: 'GENUS', works: 1171 },
          { id: 6, name: 'Carabus nullus', kind: 'BINOMIAL', rank: 'SPECIES', works: 0 },
          { id: 7, name: 'Scarabus', kind: 'UNINOMIAL', rank: 'GENUS', works: 3 },
        ]);
      }),
      http.get('https://api.checklistbank.org/dataset/316691/nameusage/suggest', () => HttpResponse.json([
        { match: 'Carabus Linnaeus, 1758', usageId: 'T1', rank: 'genus', status: 'accepted', suggestion: 'Carabus Linnaeus, 1758 (genus in Carabidae)' },
        { match: 'Carabus Smith, 1900', usageId: 'S1', rank: 'genus', status: 'synonym', suggestion: 'Carabus Smith, 1900 (synonym of X)' },
      ])),
      onWorks(() => HttpResponse.json(emptyPage)),
    );
    renderApp(<SearchPage />, '/?q=carabus');
    // also when no title or abstract has the word
    expect(await screen.findByText(/No works match these filters/)).toBeInTheDocument();
    const hits = await screen.findByRole('region', { name: 'Names and taxa' });
    await waitFor(() => expect(within(hits).getAllByRole('link').map((a) => [a.textContent, a.getAttribute('href')])).toEqual([
      ['Carabus Linnaeus, 1758', '/taxon/T1'], ['Carabus', '/name/5']]));
    expect(within(hits).getByText('(1,171)', { exact: false })).toBeInTheDocument();
  });

  it('theWorksDoNotWaitForTheNames', async () => {
    server.use(
      xrHandler,
      taxGroupHandler,
      sourcesHandler(),
      http.get('/api/names', () => new HttpResponse(null, { status: 500 })),
      http.get('https://api.checklistbank.org/dataset/316691/nameusage/suggest', () => new Promise(() => {})),
      onWorks(() => HttpResponse.json({ ...emptyPage, total: 1, results: [work(1, 'Carabid revision')] })),
    );
    renderApp(<SearchPage />, '/?q=carabus');
    expect(await screen.findByText('Carabid revision')).toBeInTheDocument();
    expect(screen.queryByRole('region', { name: 'Names and taxa' })).toBeNull();
  });

  it('aLoneTaxonHasItsFeedAndFollow', async () => {
    server.use(
      xrHandler,
      taxGroupHandler,
      sourcesHandler(),
      onWorks(() => HttpResponse.json({ ...emptyPage, total: 1, results: [work(1, 'Carabid revision')] })),
    );
    renderApp(<SearchPage />, '/?taxon=T1&taxonLabel=Carabus&hasActs=true');
    expect(await screen.findByRole('link', { name: 'Atom feed' })).toHaveAttribute('href', '/feeds/taxon/T1.atom?hasActs=true');
    expect(await screen.findByRole('link', { name: 'Follow' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Remove taxon filter' }));
    await waitFor(() => expect(screen.getByTestId('location').textContent).toBe('/?hasActs=true'));
    expect(screen.queryByRole('link', { name: 'Atom feed' })).toBeNull();
  });

  it('namesTheFiltersOnlyALinkSetsAndRemovesThem', async () => {
    const seen: URLSearchParams[] = [];
    server.use(
      xrHandler,
      taxGroupHandler,
      sourcesHandler(),
      http.get('https://api.checklistbank.org/dataset/316691/taxon/T1', () => HttpResponse.json({ id: 'T1', name: { scientificName: 'Carabus', rank: 'genus' } })),
      http.get('/api/names/5', () => HttpResponse.json({ id: 5, name: 'Carabus auratus', kind: 'BINOMIAL', rank: 'SPECIES', timeline: [] })),
      http.get('/api/sources/7', () => HttpResponse.json({ id: 7, title: 'Zootaxa', codes: [], taxgroups: [], subfields: [], years: [], recentWorks: [] })),
      onWorks((q) => {
        seen.push(q);
        return HttpResponse.json({ ...emptyPage, total: 1, results: [work(1, 'Carabid revision')] });
      }),
    );
    renderApp(<SearchPage />, '/?taxon=T1&mainSubjectOnly=true&name=5&source=7&country=BR&hasSpecies=true&actType=SP_NOV');
    const chips = await screen.findByRole('list', { name: 'Set filters' });
    expect(await within(chips).findByRole('link', { name: 'Carabus' })).toHaveAttribute('href', '/taxon/T1');
    expect(await within(chips).findByRole('link', { name: 'Carabus auratus' })).toHaveAttribute('href', '/name/5');
    expect(await within(chips).findByRole('link', { name: 'Zootaxa' })).toHaveAttribute('href', '/source/7');
    expect(within(chips).getAllByRole('listitem').map((li) => li.textContent)).toEqual(['Taxon: Carabus', 'Name: Carabus auratus',
      'As main subject only', 'Journal: Zootaxa', 'Journals from: Brazil', 'Naming species', 'With act: sp. nov.']);
    expect(screen.getByRole('button', { name: 'Filters (7)' })).toBeInTheDocument();
    // the taxon field of the sidebar shows the name too, not the id
    expect(within(screen.getByRole('group', { name: 'Filters' })).getByText('Carabus')).toBeInTheDocument();
    const user = userEvent.setup();
    await user.click(within(chips).getByRole('button', { name: 'Remove main subject filter' }));
    await waitFor(() => expect(seen.at(-1)!.has('mainSubjectOnly')).toBe(false));
    expect(seen.at(-1)!.get('taxon')).toBe('T1');
    await user.click(within(chips).getByRole('button', { name: 'Remove journal filter' }));
    await waitFor(() => expect(screen.getByTestId('location').textContent).toBe('/?taxon=T1&name=5&country=BR&hasSpecies=true&actType=SP_NOV'));
  });

  it('filtersRoundTripThroughUrl', async () => {
    const seen: string[] = [];
    server.use(
      xrHandler,
      taxGroupHandler,
      sourcesHandler(),
      onWorks((_, request) => {
        seen.push(new URL(request.url).search);
        return HttpResponse.json({ ...emptyPage, total: 1, results: [work(1, 'Carabid revision')] });
      }),
    );
    renderApp(<SearchPage />, '/?code=ZOOLOGICAL&yearFrom=2020&hasActs=true');
    expect(await screen.findByText('Carabid revision')).toBeInTheDocument();
    // the URL state reaches the API under the same names
    const q = new URLSearchParams(seen[0]);
    expect(q.get('code')).toBe('ZOOLOGICAL');
    expect(q.get('yearFrom')).toBe('2020');
    expect(q.get('hasActs')).toBe('true');
    // named works by default
    expect(q.get('hasNames')).toBe('true');
    expect(q.getAll('facet')).toContain('taxgroup');
    expect(q.getAll('facet')).toContain('hasNames');
    // and the sidebar shows it
    expect(screen.getByRole('button', { name: /Zoological/ })).toHaveAttribute('aria-current', 'true');
    expect(screen.getByLabelText('Year from')).toHaveValue('2020');
    expect(screen.getByRole('button', { name: /Has nomenclatural acts/ })).toHaveAttribute('aria-current', 'true');
    // a change goes back to the URL
    await userEvent.click(screen.getByRole('button', { name: /Taxonomic/ }));
    await waitFor(() => expect(screen.getByTestId('location').textContent).toContain('level=TAXONOMIC'));
    expect(screen.getByTestId('location').textContent).toContain('code=ZOOLOGICAL');
  });

  it('sidebarFiltersByLevel', async () => {
    const seen: URLSearchParams[] = [];
    server.use(xrHandler, taxGroupHandler, sourcesHandler(), onWorks((q) => {
      seen.push(q);
      return HttpResponse.json({
        ...emptyPage, total: 1, results: [work(1, 'Carabid revision')],
        facets: { level: [{ value: 'TAXONOMIC', count: 5 }, { value: 'SPECIES', count: 3 }, { value: '', count: 9 }] },
      });
    }));
    renderApp(<SearchPage />, LIST);
    expect(await screen.findByText('Carabid revision')).toBeInTheDocument();
    expect(seen[0].has('level')).toBe(false); // an empty level is a 400, so none is sent
    expect(seen[0].getAll('facet')).toContain('level');
    const levels = within(await screen.findByRole('list', { name: 'Journal level' }));
    // three choices; journals without a level are not one of them
    expect(levels.getAllByRole('button')).toHaveLength(3);
    await userEvent.click(levels.getByRole('button', { name: /Species/ }));
    await userEvent.click(levels.getByRole('button', { name: /Taxonomic/ }));
    await waitFor(() => expect(seen.at(-1)?.getAll('level')).toEqual(['SPECIES', 'TAXONOMIC']));
    expect(seen.at(-1)?.toString()).toContain('level=SPECIES&level=TAXONOMIC');
    expect(screen.getByTestId('location').textContent).toContain('level=SPECIES&level=TAXONOMIC');
    expect(levels.getByRole('button', { name: /Species/ })).toHaveAttribute('aria-current', 'true');
    // a second click clears just that level
    await userEvent.click(levels.getByRole('button', { name: /Species/ }));
    await waitFor(() => expect(seen.at(-1)?.getAll('level')).toEqual(['TAXONOMIC']));
  });

  it('hasNamesAllAsksForEveryWorkAndStaysInTheUrl', async () => {
    const seen: URLSearchParams[] = [];
    server.use(xrHandler, taxGroupHandler, sourcesHandler(), onWorks((q) => {
      seen.push(q);
      return HttpResponse.json({ ...emptyPage, total: 1, results: [work(1, 'Volleyball blocking')] });
    }));
    renderApp(<SearchPage />, '/?hasNames=all&offset=20');
    expect(await screen.findByText('Volleyball blocking')).toBeInTheDocument();
    expect(seen[0].has('hasNames')).toBe(false);
    expect(screen.getByRole('button', { name: /Has scientific names/ })).not.toHaveAttribute('aria-current');
    expect(screen.getByRole('button', { name: /Filters \(1\)/ })).toBeInTheDocument();
    // switching it on again leaves the default address
    await userEvent.click(screen.getByRole('button', { name: /Has scientific names/ }));
    await waitFor(() => expect(screen.getByTestId('location').textContent).not.toContain('hasNames'));
    await waitFor(() => expect(seen.at(-1)?.get('hasNames')).toBe('true'));
  });

  it.each([['the front page', '', false], ['the list', '&offset=20', true]])('a lone taxonomic group puts its feed and Follow in the first row with the count, not in the side column: %s', async (_, more, aside) => {
    server.use(xrHandler, taxGroupHandler, sourcesHandler(), onWorks(() =>
      HttpResponse.json({ ...emptyPage, total: 1234, results: [work(1, 'Carabid revision')] })));
    renderApp(<SearchPage />, `/?taxgroup=Insects${more}`);
    const count = await screen.findByText('1,234 works');
    const feed = screen.getByRole('link', { name: 'Atom feed' });
    expect(feed).toHaveAttribute('href', '/feeds/taxgroup/Insects.atom');
    const row = count.parentElement!.parentElement!;
    expect(row).toContainElement(feed);
    const side = document.querySelector('aside');
    expect(side !== null).toBe(aside);
    if (side) expect(side).not.toContainElement(feed);
  });

  it('emptyResultShowsHint', async () => {
    server.use(xrHandler, taxGroupHandler, sourcesHandler(), onWorks(() => HttpResponse.json(emptyPage)));
    renderApp(<SearchPage />, '/?q=zzz');
    expect(await screen.findByText(/No works match these filters/)).toBeInTheDocument();
  });

  it('apiErrorShowsMessageNotCrash', async () => {
    server.use(
      xrHandler,
      taxGroupHandler,
      sourcesHandler(),
      onWorks(() => HttpResponse.json({ status: 400, error: 'yearFrom must be a number' }, { status: 400 })),
    );
    renderApp(<SearchPage />, '/?yearFrom=abc');
    expect(await screen.findByText('yearFrom must be a number')).toBeInTheDocument();
    expect(screen.getByLabelText('Year from')).toBeInTheDocument();
  });

  it('typingAYearSendsOneRequestWithTheFinalValue', async () => {
    const seen: (string | null)[] = [];
    server.use(
      xrHandler,
      taxGroupHandler,
      sourcesHandler(),
      onWorks((q) => {
        seen.push(q.get('yearFrom'));
        return HttpResponse.json(emptyPage);
      }),
    );
    renderApp(<SearchPage />);
    await screen.findByText(/No works match/);
    expect(seen).toEqual([null]);
    await userEvent.click(screen.getByRole('button', { name: 'All filters' }));
    const input = screen.getByLabelText('Year from');
    await userEvent.type(input, '2020');
    await userEvent.tab();
    await waitFor(() => expect(seen).toEqual([null, '2020']));
    expect(screen.getByTestId('location').textContent).toBe('/?yearFrom=2020');
  });

  it('theTaglineCountsTheJournalsFromTheSourcesTotal', async () => {
    server.use(xrHandler, taxGroupHandler, sourcesHandler(1234), onWorks(() => HttpResponse.json(emptyPage)));
    renderApp(<SearchPage />, LIST);
    expect(await screen.findByText(/read every day from 1,234 journals$/)).toBeInTheDocument();
  });

  it('theTaglineHasNoNumberWhileLoadingOrOnError', async () => {
    server.use(xrHandler, taxGroupHandler, http.get('/api/sources', () => new HttpResponse(null, { status: 500 })),
      onWorks(() => HttpResponse.json(emptyPage)));
    renderApp(<SearchPage />, LIST);
    expect(screen.getByText(/biodiversity science, read every day$/)).toBeInTheDocument();
    await screen.findByText(/No works match/);
    expect(screen.getByText(/biodiversity science, read every day$/)).toBeInTheDocument();
  });

  it('filtersPillTogglesTheSideColumn', async () => {
    server.use(xrHandler, taxGroupHandler, sourcesHandler(), onWorks(() => HttpResponse.json(emptyPage)));
    renderApp(<SearchPage />, LIST);
    const pill = screen.getByRole('button', { name: 'Filters' });
    expect(pill).toHaveAttribute('aria-expanded', 'false');
    await userEvent.click(pill);
    expect(pill).toHaveAttribute('aria-expanded', 'true');
  });

  it('filtersPillCountsTheActiveFiltersAndHidesOnlyTheFacets', async () => {
    server.use(xrHandler, taxGroupHandler, sourcesHandler(1234), onWorks(() => HttpResponse.json(emptyPage)));
    renderApp(<SearchPage />, '/?q=carabus&code=ZOOLOGICAL&yearFrom=2020&yearTo=2022&offset=20');
    // the text search is not a filter, and a year range counts once
    const pill = screen.getByRole('button', { name: 'Filters (2)' });
    const panel = document.getElementById(pill.getAttribute('aria-controls')!)!;
    // the search field stays out of the panel the pill opens and closes; the facet groups are in it
    expect(panel).not.toContainElement(screen.getByRole('textbox', { name: 'Search text' }));
    expect(panel).toContainElement(screen.getByRole('button', { name: /Zoological/ }));
  });

  it('activeFilterCountCountsTheSidebarFilters', () => {
    expect(activeFilterCount({})).toBe(0);
    expect(activeFilterCount({ q: 'x', offset: '20', limit: '20' })).toBe(0);
    expect(activeFilterCount({ taxon: 'T1', taxgroup: 'Insects', code: 'ZOOLOGICAL', level: ['TAXONOMIC'], hasActs: 'true',
      subfield: '1109', oa: 'GOLD', yearFrom: '2000', yearTo: '2010' })).toBe(8);
  });

  it('offersASkipLinkPastTheFiltersAsTheFirstStopAfterTheSearchField', async () => {
    server.use(xrHandler, taxGroupHandler, sourcesHandler(), onWorks(() =>
      HttpResponse.json({ ...emptyPage, total: 1, results: [work(1, 'Carabid revision')] })));
    const user = userEvent.setup();
    renderApp(<SearchPage />, LIST);
    await screen.findByText('Carabid revision');
    const skip = screen.getByRole('link', { name: 'Skip to results' });
    expect(skip).toHaveAttribute('href', '#results');
    const results = document.getElementById('results')!;
    expect(results).toHaveAttribute('tabindex', '-1');
    expect(results).toContainElement(screen.getByRole('link', { name: 'Carabid revision' }));
    // the search field and its button come first; the skip link is next, before the Filters pill and the filters
    screen.getByRole('textbox', { name: 'Search text' }).focus();
    await user.tab();
    expect(screen.getByRole('button', { name: 'Search' })).toHaveFocus();
    await user.tab();
    expect(skip).toHaveFocus();
    await user.keyboard('{Enter}');
    expect(results).toHaveFocus();
    // the first work: its journal line, then its title
    await user.tab();
    expect(within(results).getByRole('link', { name: 'Zootaxa' })).toHaveFocus();
    await user.tab();
    expect(screen.getByRole('link', { name: 'Carabid revision' })).toHaveFocus();
  });

  it('keepsFocusInTheSearchFieldAfterEnter', async () => {
    const seen: string[] = [];
    server.use(xrHandler, taxGroupHandler, sourcesHandler(), onWorks((q) => {
      seen.push(q.get('q') ?? '');
      return HttpResponse.json(emptyPage);
    }));
    renderApp(<SearchPage />, '/?q=carabus');
    const field = screen.getByRole('textbox', { name: 'Search text' });
    expect(field).toHaveValue('carabus');
    await userEvent.clear(field);
    await userEvent.type(field, 'gekko{Enter}');
    await waitFor(() => expect(seen).toContain('gekko'));
    // a keyboard user stays where they were instead of being dropped to the top of the page
    expect(screen.getByRole('textbox', { name: 'Search text' })).toHaveFocus();
    expect(screen.getByRole('textbox', { name: 'Search text' })).toHaveValue('gekko');
  });

  it('aButtonSendsTheSearchAndTypedTextGoesWithTheNextFilter', async () => {
    const seen: string[] = [];
    server.use(xrHandler, taxGroupHandler, sourcesHandler(), onWorks((_, request) => {
      seen.push(new URL(request.url).search);
      return HttpResponse.json({ ...emptyPage, total: 60, results: [work(1, 'Carabid revision')] });
    }));
    renderApp(<SearchPage />, '/?code=ZOOLOGICAL&offset=20');
    const user = userEvent.setup();
    const field = screen.getByRole('textbox', { name: 'Search text' });
    await user.type(field, ' gekko ');
    await user.click(screen.getByRole('button', { name: 'Search' }));
    await waitFor(() => expect(screen.getByTestId('location').textContent).toBe('/?code=ZOOLOGICAL&q=gekko'));
    // typed, not sent, then a filter: the list never disagrees with the field
    await user.type(field, ' tail');
    await user.click(screen.getByRole('button', { name: /^Botanical/ }));
    await waitFor(() => expect(screen.getByTestId('location').textContent).toBe('/?code=BOTANICAL&q=gekko+tail'));
    // another page of what was not asked for yet makes no sense: it starts at the first
    await user.clear(field);
    await user.click(screen.getByRole('button', { name: '2' }));
    await waitFor(() => expect(screen.getByTestId('location').textContent).toBe('/?code=BOTANICAL'));
  });

  it('saysThatTheListIsBeingReplacedAndHowManyWorksItHas', async () => {
    let release = () => {};
    server.use(xrHandler, taxGroupHandler, sourcesHandler(), onWorks(async (q) => {
      const one = q.has('code');
      if (one) await new Promise<void>((r) => { release = r; });
      return HttpResponse.json({ ...emptyPage, total: one ? 1 : 25_000, results: [work(1, 'Carabid revision')] });
    }));
    renderApp(<SearchPage />, LIST);
    const status = await screen.findByText('25,000 works');
    expect(status).toHaveAttribute('role', 'status');
    expect(screen.getByText(/The pages end after the first 10,020 works/)).toBeInTheDocument();
    const results = screen.getByRole('region', { name: 'Results' });
    expect(results).toHaveAttribute('aria-busy', 'false');
    await userEvent.click(screen.getByRole('button', { name: /^Zoological/ }));
    await waitFor(() => expect(results).toHaveAttribute('aria-busy', 'true'));
    release();
    await waitFor(() => expect(status).toHaveTextContent(/^1 work$/));
    expect(results).toHaveAttribute('aria-busy', 'false');
    expect(screen.queryByText(/The pages end/)).toBeNull();
  });

  it('aButtonClosesTheOpenFiltersAndGoesToTheWorks', async () => {
    server.use(xrHandler, taxGroupHandler, sourcesHandler(), onWorks(() =>
      HttpResponse.json({ ...emptyPage, total: 1234, results: [work(1, 'Carabid revision')] })));
    renderApp(<SearchPage />, LIST);
    await screen.findByText('Carabid revision');
    const pill = screen.getByRole('button', { name: 'Filters' });
    await userEvent.click(pill);
    expect(pill).toHaveAttribute('aria-expanded', 'true');
    await userEvent.click(screen.getByRole('button', { name: 'Show 1,234 works' }));
    expect(pill).toHaveAttribute('aria-expanded', 'false');
    expect(screen.getByRole('region', { name: 'Results' })).toHaveFocus();
  });

  it('aNewFilterEndsTheRequestOfTheLastOne', async () => {
    const asked = new Map<string, AbortSignal | null | undefined>();
    server.use(xrHandler, taxGroupHandler, sourcesHandler(), onWorks(async (q) => {
      if (q.get('code') === 'ZOOLOGICAL') await new Promise(() => {}); // a slow search
      return HttpResponse.json({ ...emptyPage, total: 1, results: [work(1, 'Carabid revision')] });
    }));
    const original = globalThis.fetch;
    const fetched = vi.spyOn(globalThis, 'fetch').mockImplementation((url, init) => {
      const code = new URL(String(url), 'http://localhost').searchParams.get('code');
      if (code) asked.set(code, init?.signal);
      return original(url, init);
    });
    try {
      renderApp(<SearchPage />, LIST);
      await screen.findByText('Carabid revision');
      await userEvent.click(screen.getByRole('button', { name: /^Zoological/ }));
      await waitFor(() => expect(asked.has('ZOOLOGICAL')).toBe(true));
      expect(asked.get('ZOOLOGICAL')?.aborted).toBe(false);
      await userEvent.click(screen.getByRole('button', { name: /^Botanical/ }));
      await waitFor(() => expect(asked.has('BOTANICAL')).toBe(true));
      expect(asked.get('ZOOLOGICAL')?.aborted).toBe(true);
    } finally {
      fetched.mockRestore();
    }
  });

  it('mentionedInInUrlAndRequest', async () => {
    const seen: string[] = [];
    server.use(xrHandler, taxGroupHandler, sourcesHandler(), onWorks((_, request) => {
      seen.push(new URL(request.url).search);
      return HttpResponse.json(emptyPage);
    }));
    renderApp(<SearchPage />, '/?mentionedIn=TITLE&mentionedIn=BODY');
    await waitFor(() => expect(seen.length).toBeGreaterThan(0));
    // an old link with several parts still filters by all of them; the facet then shows none as current
    expect(new URLSearchParams(seen[0]).getAll('mentionedIn')).toEqual(['TITLE', 'BODY']);
    expect(new URLSearchParams(seen[0]).getAll('facet')).toContain('mentionedIn');
    const facet = screen.getByRole('list', { name: 'Mentioned in' });
    expect(within(facet).getByRole('button', { name: /^Title/ })).not.toHaveAttribute('aria-current');
    await userEvent.click(within(facet).getByRole('button', { name: /^Abstract/ }));
    await waitFor(() => expect(new URLSearchParams(screen.getByTestId('location').textContent!.split('?')[1]).getAll('mentionedIn'))
      .toEqual(['ABSTRACT']));
  });

  it('languageInRequest', async () => {
    const seen: string[] = [];
    server.use(xrHandler, taxGroupHandler, sourcesHandler(), onWorks((_, request) => {
      seen.push(new URL(request.url).search);
      return HttpResponse.json({ ...emptyPage, facets: { language: [{ value: 'de', count: 3 }, { value: '', count: 1 }] } });
    }));
    renderApp(<SearchPage />, LIST);
    await userEvent.click(await screen.findByRole('button', { name: 'German 3' }));
    await waitFor(() => expect(screen.getByTestId('location').textContent).toContain('language=de'));
    await waitFor(() => expect(seen.some((s) => new URLSearchParams(s).getAll('language').includes('de'))).toBe(true));
    expect(new URLSearchParams(seen[0]).getAll('facet')).toContain('language');
  });

  it('machineTitleLine', async () => {
    server.use(xrHandler, taxGroupHandler, sourcesHandler(), onWorks(() => HttpResponse.json({
      ...emptyPage, total: 2, results: [
        { ...work(1, 'Neue Käferart'), language: 'de', titleLang: 'de', titleEn: 'A new beetle species', titleEnKind: 'MACHINE' },
        { ...work(2, '新种'), language: 'zh', titleLang: 'zh', titleEn: 'A new species', titleEnKind: 'PARALLEL' },
      ],
    })));
    renderApp(<SearchPage />, LIST);
    const first = (await screen.findByText('Neue Käferart')).closest('article') as HTMLElement;
    expect(first.querySelector('h3 a')).toHaveAttribute('lang', 'de');
    expect(within(first).getByText(/Machine translation:/)).toBeInTheDocument();
    expect(within(first).getByText('A new beetle species')).toHaveAttribute('lang', 'en');
    const second = screen.getByText('新种').closest('article') as HTMLElement;
    expect(within(second).getByText(/English title:/)).toBeInTheDocument();
    expect(within(second).queryByText(/Machine translation/)).toBeNull();
  });

  it('languageFilterHidesFeedAndFollow', async () => {
    server.use(xrHandler, taxGroupHandler, sourcesHandler(), onWorks(() =>
      HttpResponse.json({ ...emptyPage, total: 1, results: [work(1, 'Carabid revision')], facets: { language: [{ value: 'de', count: 1 }] } })));
    renderApp(<SearchPage />, '/?taxgroup=Insects&language=de');
    await screen.findByText('Carabid revision');
    expect(screen.queryByRole('link', { name: 'Atom feed' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Follow' })).toBeNull();
    expect(screen.queryByRole('link', { name: 'Follow' })).toBeNull();
    expect(screen.getByText('Feeds and follows do not filter by language.')).toBeInTheDocument();
  });

  it('theUnknownGroupHasNoFeedAndNoFollow', async () => {
    server.use(xrHandler, taxGroupHandler, sourcesHandler(), onWorks(() =>
      HttpResponse.json({ ...emptyPage, total: 1, results: [work(1, 'Carabid revision')] })));
    renderApp(<SearchPage />, '/?taxgroup=none&offset=20');
    await screen.findByText('Carabid revision');
    expect(screen.queryByRole('link', { name: 'Atom feed' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Follow' })).toBeNull();
    expect(screen.queryByRole('link', { name: 'Follow' })).toBeNull();
    expect(screen.getByRole('button', { name: /^Unknown/ })).toHaveAttribute('aria-current', 'true');
  });

  it('taxgroupFeedCarriesMentionedIn', async () => {
    server.use(xrHandler, taxGroupHandler, sourcesHandler(), onWorks(() =>
      HttpResponse.json({ ...emptyPage, total: 1, results: [work(1, 'Carabid revision')] })));
    renderApp(<SearchPage />, '/?taxgroup=Insects&mentionedIn=TITLE');
    expect(await screen.findByRole('link', { name: 'Atom feed' })).toHaveAttribute('href', '/feeds/taxgroup/Insects.atom?mentionedIn=TITLE');
  });

  it('aGroupWithNewNamesOnlyStillOffersItsFeedAndFollow', async () => {
    server.use(xrHandler, taxGroupHandler, sourcesHandler(), onWorks(() =>
      HttpResponse.json({ ...emptyPage, total: 1, results: [work(1, 'Carabid revision')] })));
    renderApp(<SearchPage />, '/?taxgroup=Insects&hasActs=true');
    expect(await screen.findByRole('link', { name: 'Atom feed' })).toHaveAttribute('href', '/feeds/taxgroup/Insects.atom?hasActs=true');
  });

  it('selectedLanguageWithoutBucketStaysListed', async () => {
    server.use(xrHandler, taxGroupHandler, sourcesHandler(), onWorks(() => HttpResponse.json(emptyPage)));
    renderApp(<SearchPage />, '/?language=none');
    const row = await screen.findByRole('button', { name: 'Undecided 0' });
    expect(row).toHaveAttribute('aria-current', 'true');
    await userEvent.click(row);
    await waitFor(() => expect(screen.getByTestId('location').textContent).not.toContain('language='));
  });

  it('languageNoteOnlyWhenATaxgroupFeedWasHidden', async () => {
    server.use(xrHandler, taxGroupHandler, sourcesHandler(), onWorks(() =>
      HttpResponse.json({ ...emptyPage, total: 1, results: [work(1, 'Carabid revision')] })));
    renderApp(<SearchPage />, '/?language=de');
    await screen.findByText('Carabid revision');
    expect(screen.queryByText('Feeds and follows do not filter by language.')).toBeNull();
  });

  it('followFromTheSearchPageCarriesMentionedIn', async () => {
    let body: Record<string, unknown> | null = null;
    document.cookie = 'XSRF-TOKEN=x1; path=/';
    server.use(xrHandler, taxGroupHandler, sourcesHandler(),
      http.get('/api/me', () => HttpResponse.json(meBody)),
      http.get('/api/me/subscriptions', () => HttpResponse.json([])),
      http.post('/api/me/subscriptions', async ({ request }) => {
        body = (await request.json()) as Record<string, unknown>;
        return HttpResponse.json({}, { status: 201 });
      }),
      onWorks(() => HttpResponse.json({ ...emptyPage, total: 1, results: [work(1, 'Carabid revision')] })));
    renderApp(<SearchPage />, '/?taxgroup=Insects&mentionedIn=TITLE');
    await userEvent.click(await screen.findByRole('button', { name: 'Follow' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Save' }));
    await waitFor(() => expect(body).not.toBeNull());
    expect(body).toMatchObject({ mentionedIn: ['TITLE'] });
  });
});

describe('SearchPage: the front page', () => {
  const works = Array.from({ length: 20 }, (_, i) => ({
    ...work(i + 1, `Work ${i + 1}`),
    // new names in works 1, 10 and 16: they take big slots before older works without
    hasActs: i === 0 || i === 9 || i === 15,
    taxgroups: i === 4 ? ['Animals', 'Insects'] : [],
    mainNames: i === 0 ? [{ id: 11, name: 'Hemiphyllodactylus baviensis', rank: 'species', placementMethod: 'MATCH' as const, actTypes: ['SP_NOV'] }] : [],
  }));
  const seen: URLSearchParams[] = [];
  beforeEach(() => {
    seen.length = 0;
    server.use(xrHandler, taxGroupHandler, sourcesHandler(210), http.get('/api/works', ({ request }) => {
      const q = new URL(request.url).searchParams;
      seen.push(q);
      // the chips' counts and the masthead's total ask for one work
      if (q.get('limit') === '1') {
        return HttpResponse.json({ ...emptyPage, total: 47049, results: [works[0]],
          facets: { taxgroup: [{ value: 'Animals', count: 11102 }, { value: 'Insects', count: 4999 }, { value: 'Plants', count: 13589 }] } });
      }
      return HttpResponse.json({ ...emptyPage, total: 3000, results: works });
    }));
  });

  it('theUnfilteredSearchIsTheNewspaperFrontPage', async () => {
    renderApp(<SearchPage />, '/');
    expect(await screen.findByRole('heading', { level: 3, name: 'Work 1' })).toBeInTheDocument();
    // the masthead: tagline with the journals, the total of works
    expect(screen.getByText(/read every day from 210 journals/)).toBeInTheDocument();
    expect(await screen.findByText('47,049 works')).toBeInTheDocument();
    // by news value: the lead row (1-3), the feature (4) with works 10 and 16 under it, five briefs beside, nine below
    const results = screen.getByRole('region', { name: 'Results' });
    const titles = (el: HTMLElement) => within(el).getAllByRole('article').map((a) => within(a).getByRole('heading').textContent);
    const lists = within(results).getAllByRole('list').filter((l) => l.parentElement === results);
    expect(titles(lists[0])).toEqual(['Work 1', 'Work 2', 'Work 3']);
    expect(screen.getByRole('heading', { level: 3, name: 'Work 4' })).toBeInTheDocument();
    const brief = screen.getByRole('region', { name: 'In brief' });
    expect(titles(brief)).toEqual(['Work 5', 'Work 6', 'Work 7', 'Work 8', 'Work 9']);
    expect(titles(screen.getByRole('list', { name: 'More in brief' }))).toEqual(['Work 11', 'Work 12', 'Work 13', 'Work 14', 'Work 15', 'Work 17', 'Work 18', 'Work 19', 'Work 20']);
    expect(screen.getByRole('heading', { level: 3, name: 'Work 10' })).toBeInTheDocument();
    // a brief shows the icon of its most specific group only
    expect(within(brief).getByRole('img', { name: 'Insects' })).toBeInTheDocument();
    expect(document.querySelector('aside')).toBeNull();
    // the journal line and the act marker of the lead story
    const lead = within(lists[0]).getAllByRole('article')[0];
    expect(within(lead).getByRole('link', { name: 'Zootaxa' })).toHaveAttribute('href', '/source/7');
    expect(within(lead).getByText('sp. nov.')).toBeInTheDocument();
    // older works continue as the list
    expect(screen.getByRole('link', { name: 'Older works →' })).toHaveAttribute('href', '/?offset=20');
  });

  it('ignoresTheDesignOfAnOldLink', async () => {
    renderApp(<SearchPage />, '/?design=archive');
    expect(await screen.findByRole('region', { name: 'In brief' })).toBeInTheDocument();
    await userEvent.click(await screen.findByRole('button', { name: 'Animals 11,102' }));
    await waitFor(() => expect(screen.getByTestId('location').textContent).toBe('/?taxgroup=Animals'));
  });

  it('olderWorksAreTheList', async () => {
    renderApp(<SearchPage />, '/?offset=20');
    expect(await screen.findByRole('complementary')).toBeInTheDocument();
    expect(screen.queryByRole('region', { name: 'In brief' })).toBeNull();
  });

  it('chipsCarryTheirCountsAndFilterByGroup', async () => {
    renderApp(<SearchPage />, '/');
    const animals = await screen.findByRole('button', { name: 'Animals 11,102' });
    expect(screen.getByRole('button', { name: 'Plants 13,589' })).toHaveAttribute('aria-pressed', 'false');
    // a group without works has no chip
    expect(screen.queryByRole('button', { name: /^Fungi/ })).toBeNull();
    await userEvent.click(animals);
    await waitFor(() => expect(screen.getByTestId('location').textContent).toBe('/?taxgroup=Animals'));
    expect(await screen.findByRole('button', { name: 'Animals 11,102' })).toHaveAttribute('aria-pressed', 'true');
    // still the front page, and the chips' counts were asked without the chosen group
    expect(screen.getByRole('heading', { level: 3, name: 'Work 1' })).toBeInTheDocument();
    expect(seen.filter((q) => q.get('limit') === '1').every((q) => !q.has('taxgroup'))).toBe(true);
    await userEvent.click(screen.getByRole('button', { name: 'New names only' }));
    await waitFor(() => expect(screen.getByTestId('location').textContent).toContain('hasActs=true'));
  });

  it('theUnknownGroupChipIsNamedAndCounted', async () => {
    server.use(http.get('/api/works', ({ request }) => {
      const q = new URL(request.url).searchParams;
      return HttpResponse.json(q.get('limit') === '1'
        ? { ...emptyPage, total: 47049, results: [works[0]], facets: { taxgroup: [{ value: 'Animals', count: 11102 }, { value: '', count: 812 }] } }
        : { ...emptyPage, total: 812, results: works });
    }));
    renderApp(<SearchPage />, '/?taxgroup=none');
    expect(await screen.findByRole('button', { name: 'Unknown 812' })).toHaveAttribute('aria-pressed', 'true');
  });

  it('allFiltersOpensTheSidebarAndAnotherFilterShowsTheList', async () => {
    renderApp(<SearchPage />, '/');
    await userEvent.click(await screen.findByRole('button', { name: 'All filters' }));
    expect(screen.getByRole('group', { name: 'Filters' })).toBeInTheDocument();
    await userEvent.click(await screen.findByRole('button', { name: /Zoological/ }));
    await waitFor(() => expect(screen.getByTestId('location').textContent).toContain('code=ZOOLOGICAL'));
    // the list with its sidebar
    expect(await screen.findByRole('complementary')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'All filters' })).toBeNull();
  });

  it('keepsTheFocusInTheFieldWhenASearchLeavesTheFrontPage', async () => {
    renderApp(<SearchPage />);
    await screen.findByRole('heading', { level: 3, name: 'Work 1' });
    const field = screen.getByLabelText('Search text');
    await userEvent.type(field, 'gecko{Enter}');
    expect(await screen.findByRole('complementary')).toBeInTheDocument();
    expect(screen.getByLabelText('Search text')).toBe(field);
    expect(field).toHaveFocus();
  });
  it('aQueryShowsTheListWithTheSearchFieldInItsOwnRow', async () => {
    renderApp(<SearchPage />, '/?q=gecko');
    expect(await screen.findByRole('heading', { level: 3, name: 'Work 1' })).toBeInTheDocument();
    expect(screen.getByRole('complementary')).toBeInTheDocument();
    expect(screen.getByLabelText('Search text')).toHaveValue('gecko');
  });
});

describe('isFrontPageFilter', () => {
  it('allowsOnlyTheChipsOnTheFirstPage', () => {
    expect(isFrontPageFilter({})).toBe(true);
    expect(isFrontPageFilter({ taxgroup: 'Animals', hasActs: 'true' })).toBe(true);
    expect(isFrontPageFilter({ offset: '20' })).toBe(false);
    expect(isFrontPageFilter({ q: 'gecko' })).toBe(false);
    expect(isFrontPageFilter({ code: 'ZOOLOGICAL' })).toBe(false);
    expect(isFrontPageFilter({ mentionedIn: ['TITLE'] })).toBe(false);
    expect(isFrontPageFilter({ language: [] })).toBe(true);
  });
});
