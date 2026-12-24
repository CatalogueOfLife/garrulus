import { screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import userEvent from '@testing-library/user-event';
import { Route, Routes } from 'react-router-dom';
import { SourcePage } from './SourcePage';
import { server, work, taxGroupHandler, emptyPage, signedOut } from '../test/server';
import { renderApp } from '../test/render';

function renderSource() {
  renderApp(<Routes><Route path="/source/:id" element={<SourcePage />} /></Routes>, '/source/7');
}

describe('SourcePage', () => {
  beforeEach(() => server.use(http.get('/api/works', () => HttpResponse.json(emptyPage))));

  it('sourcePageShowsCategorisationAndRecentWorks', async () => {
    server.use(
      taxGroupHandler,
      http.get('/api/sources/7', () => HttpResponse.json({
        id: 7, title: 'Zootaxa', publisher: 'Magnolia Press', level: 'TAXONOMIC',
        primarySubfield: '1109', subfields: ['1109', '1105', '4242'],
        taxgroups: ['Insects', 'Animals'], taxgroupShares: { Animals: 0.12, Insects: 0.62 },
        codes: ['ZOOLOGICAL'], oaModel: 'HYBRID', country: 'NZ', speciesPerWork: 4.2371, actShare: 0.31, worksPerYear: 1500,
        years: [{ year: 2023, works: 1400 }, { year: 2024, works: 1500 }],
        recentWorks: [work(1, 'A recent paper')],
      })),
    );
    renderSource();
    expect(await screen.findByRole('heading', { name: 'Zootaxa' })).toBeInTheDocument();
    expect(screen.getByText(/Magnolia Press/)).toBeInTheDocument();
    // no all-caps labels: API values in sentence case
    expect(screen.queryByText('Core')).toBeNull();
    const groups = screen.getByRole('region', { name: 'Taxonomic groups' });
    expect(await within(groups).findByText('62%')).toBeInTheDocument();
    expect(within(groups).getByText('12%')).toBeInTheDocument();
    // the icon is decoration next to the visible name
    await waitFor(() => expect(groups.querySelector('img[src="https://icons.example/insects.svg"]')).toHaveAttribute('alt', ''));
    expect(within(groups).queryByRole('img')).toBeNull();
    const cat = screen.getByRole('region', { name: 'Categorisation' });
    expect(within(cat).getByText('Zoological')).toBeInTheDocument();
    expect(within(cat).getByText('Taxonomic')).toBeInTheDocument();
    expect(within(cat).getByText('4.2')).toBeInTheDocument();
    // the subfields under a visible label, the primary one said in words, not only set in 500
    expect(within(cat).getByText('Disciplines')).toBeVisible();
    const [insects, eco, other] = within(within(cat).getByRole('list', { name: 'Disciplines' })).getAllByRole('listitem');
    expect(insects).toHaveTextContent(/^Insect Science \(primary\)$/);
    expect(insects).toHaveAttribute('title', '1109');
    expect(eco).toHaveTextContent(/^Ecology, Evolution, Behavior and Systematics$/);
    expect(other).toHaveTextContent(/^4242$/);
    expect(within(cat).getByText('Hybrid')).toBeInTheDocument();
    expect(within(cat).getByText('New Zealand')).toHaveAttribute('title', 'NZ');
    const perYear = screen.getByRole('region', { name: 'Papers per year' });
    expect(within(perYear).getByText('2024')).toBeInTheDocument();
    const recent = screen.getByRole('region', { name: 'Recent papers' });
    expect(within(recent).getByText('A recent paper')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /All papers/ })).toHaveAttribute('href', '/?source=7&hasNames=all');
    expect(document.title).toBe('Garrulus — Zootaxa');
  });

  it('sourcePageShowsLevel', async () => {
    const detail = (over: object) => ({ id: 7, title: 'Zootaxa', subfields: [], taxgroups: [], codes: [], years: [], recentWorks: [], ...over });
    server.use(taxGroupHandler, http.get('/api/sources/7', () => HttpResponse.json(detail({ level: 'SPECIES' }))));
    const first = renderApp(<Routes><Route path="/source/:id" element={<SourcePage />} /></Routes>, '/source/7');
    expect(await screen.findByRole('heading', { name: 'Zootaxa' })).toBeInTheDocument();
    const cat = screen.getByRole('region', { name: 'Categorisation' });
    expect(within(cat).getByText('Level').closest('div,li')).toHaveTextContent(/Level\s*Species/);
    first.unmount();

    server.use(http.get('/api/sources/7', () => HttpResponse.json(detail({ level: null }))));
    renderSource();
    expect(await screen.findByRole('heading', { name: 'Zootaxa' })).toBeInTheDocument();
    expect(within(screen.getByRole('region', { name: 'Categorisation' })).queryByText('Level')).toBeNull();
  });

  it('offers follow and feed for a followed source', async () => {
    const detail = () => ({ id: 7, title: 'Zootaxa', subfields: [], taxgroups: [], codes: [], years: [], recentWorks: [] });
    server.use(taxGroupHandler, http.get('/api/sources/7', () => HttpResponse.json(detail())));
    renderApp(<Routes><Route path="/source/:id" element={<SourcePage />} /></Routes>, '/source/7');
    expect(await screen.findByRole('heading', { name: 'Zootaxa' })).toBeInTheDocument();
    const follow = await screen.findByRole('link', { name: 'Follow' });
    const feed = screen.getByRole('link', { name: 'Atom feed' });
    expect(feed).toHaveAttribute('href', '/feeds/source/7.atom');
    // the page actions sit in the first row with the title, as on every page, not at the top of the side column
    const head = screen.getByRole('heading', { name: 'Zootaxa' }).closest('div')!.parentElement!;
    expect(head).toContainElement(follow);
    expect(head).toContainElement(feed);
    expect(document.querySelector('aside')).not.toContainElement(follow);
  });

  it('adminSeesTheAdminLink', async () => {
    const detail = () => ({ id: 7, title: 'Zootaxa', subfields: [], taxgroups: [], codes: [], years: [], recentWorks: [] });
    server.use(taxGroupHandler, http.get('/api/sources/7', () => HttpResponse.json(detail())),
      http.get('/api/me', () => HttpResponse.json({ id: 1, displayName: 'Admin', admin: true })));
    renderSource();
    expect(await screen.findByRole('link', { name: 'Admin page' })).toHaveAttribute('href', '/admin/journals/7');
  });

  it('othersSeeNoAdminLink', async () => {
    const detail = () => ({ id: 7, title: 'Zootaxa', subfields: [], taxgroups: [], codes: [], years: [], recentWorks: [] });
    server.use(taxGroupHandler, http.get('/api/sources/7', () => HttpResponse.json(detail())),
      http.get('/api/me', () => HttpResponse.json({ id: 2, displayName: 'Reader' })));
    const first = renderApp(<Routes><Route path="/source/:id" element={<SourcePage />} /></Routes>, '/source/7');
    expect(await screen.findByRole('heading', { name: 'Zootaxa' })).toBeInTheDocument();
    expect(await screen.findByRole('button', { name: 'Follow' })).toBeInTheDocument(); // signed in: me has loaded
    expect(screen.queryByRole('link', { name: 'Admin page' })).toBeNull();
    first.unmount();

    server.use(signedOut);
    renderSource();
    expect(await screen.findByRole('heading', { name: 'Zootaxa' })).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Admin page' })).toBeNull();
  });

  it('unknownSourceIsFriendly', async () => {
    server.use(taxGroupHandler, http.get('/api/sources/7', () => HttpResponse.json({ error: 'nope' }, { status: 404 })));
    renderSource();
    expect(await screen.findByRole('heading', { level: 1, name: 'Journal not found' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Go to the search' })).toHaveAttribute('href', '/');
  });

  it('linksTheJournalWebsiteByItsDomain', async () => {
    server.use(taxGroupHandler, http.get('/api/sources/7', () => HttpResponse.json({
      id: 7, title: 'Zootaxa', tier: 'FOLLOWED', homepage: 'https://www.mapress.com/zt/index', subfields: [], taxgroups: [], codes: [], years: [], recentWorks: [],
    })));
    renderSource();
    const link = await screen.findByRole('link', { name: 'Journal website: mapress.com' });
    expect(link).toHaveAttribute('href', 'https://www.mapress.com/zt/index');
    expect(link).toHaveAttribute('target', '_blank');
    expect(link).toHaveAttribute('rel', 'noopener noreferrer nofollow');
    expect(link).toHaveTextContent('mapress.com');
    expect(link).not.toHaveTextContent('/zt');
  });

  it('showsNoWebsiteLinkForANonWebAddress', async () => {
    server.use(taxGroupHandler, http.get('/api/sources/7', () => HttpResponse.json({
      id: 7, title: 'Zootaxa', tier: 'FOLLOWED', homepage: 'javascript:alert(1)', subfields: [], taxgroups: [], codes: [], years: [], recentWorks: [],
    })));
    renderSource();
    expect(await screen.findByRole('heading', { name: 'Zootaxa' })).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: /Journal website/ })).toBeNull();
  });

  it('showsCeasedBadgeAndSuccessor', async () => {
    server.use(taxGroupHandler, http.get('/api/sources/7', () => HttpResponse.json({
      id: 7, title: 'Old Journal', tier: 'FOLLOWED', publicationStatus: 'CEASED', lastIssueYear: 2015,
      continuedBy: { id: 9, title: 'New Journal' }, subfields: [], taxgroups: [], codes: [], years: [], recentWorks: [],
    })));
    renderSource();
    expect(await screen.findByText(/Ceased publication · last issue 2015/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'New Journal' })).toHaveAttribute('href', '/source/9');
  });

  it('saysWhenTheDisciplineVocabularyIsMissing', async () => {
    server.use(taxGroupHandler,
      http.get('/api/vocab/discipline', () => new HttpResponse(null, { status: 500 })),
      http.get('/api/sources/7', () => HttpResponse.json({ id: 7, title: 'Zootaxa', tier: 'FOLLOWED', subfields: ['1109'], taxgroups: [], codes: [], years: [], recentWorks: [] })));
    renderSource();
    expect(await screen.findByText('1109')).toBeInTheDocument();
    expect(await screen.findByText('Discipline names are not available now; codes are shown.')).toBeInTheDocument();
  });

  it('journalIdentifiersAndLanguages', async () => {
    server.use(taxGroupHandler, http.get('/api/sources/7', () => HttpResponse.json({
      id: 7, title: 'Zootaxa', tier: 'FOLLOWED', subfields: [], taxgroups: [], codes: [], years: [], recentWorks: [],
      identifiers: [{ scheme: 'ISSN', label: 'ISSN', value: '1175-5326', url: 'https://portal.issn.org/resource/ISSN/1175-5326' }],
      languages: [{ language: 'en', year: 2025, works: 9 }, { language: 'zh', year: 2025, works: 2 }],
    })));
    renderSource();
    expect(await screen.findByRole('link', { name: 'ISSN 1175-5326' })).toHaveAttribute('href', 'https://portal.issn.org/resource/ISSN/1175-5326');
    const langs = screen.getByRole('region', { name: 'Languages' });
    expect(within(langs).getByRole('rowheader', { name: 'Chinese' })).toBeInTheDocument();
    expect(within(langs).getByRole('rowheader', { name: 'English' })).toBeInTheDocument();
  });

  it('languageTableSetsTheFilter', async () => {
    const seen: URLSearchParams[] = [];
    server.use(taxGroupHandler,
      http.get('/api/sources/7', () => HttpResponse.json({
        id: 7, title: 'Zootaxa', tier: 'FOLLOWED', subfields: [], taxgroups: [], codes: [], years: [], recentWorks: [work(1, 'Recent one')],
        languages: [{ language: 'en', year: 2025, works: 9 }, { language: '', year: 2025, works: 2 }],
      })),
      http.get('/api/works', ({ request }) => {
        seen.push(new URL(request.url).searchParams);
        return HttpResponse.json({ ...emptyPage, total: 1, results: [work(2, 'Filtered one')] });
      }));
    renderSource();
    const langs = await screen.findByRole('region', { name: 'Languages' });
    await userEvent.click(within(langs).getByRole('button', { name: 'Undecided' }));
    expect(await screen.findByText('Filtered one')).toBeInTheDocument();
    expect(seen[seen.length - 1].getAll('language')).toEqual(['none']);
    expect(within(langs).getByRole('button', { name: 'Undecided' })).toHaveAttribute('aria-pressed', 'true');
    // a second click clears it: the journal's own recent papers again
    await userEvent.click(within(langs).getByRole('button', { name: 'Undecided' }));
    expect(await screen.findByText('Recent one')).toBeInTheDocument();
  });

  it('filtersTheJournalListByPartAndLanguage', async () => {
    const seen: URLSearchParams[] = [];
    server.use(
      taxGroupHandler,
      http.get('/api/sources/7', () => HttpResponse.json({
        id: 7, title: 'Zootaxa', tier: 'FOLLOWED', subfields: [], taxgroups: [], codes: [], years: [], recentWorks: [work(1, 'Recent one')] })),
      http.get('/api/works', ({ request }) => {
        const q = new URL(request.url).searchParams;
        seen.push(q);
        return HttpResponse.json({ ...emptyPage, total: 1, results: [work(2, 'Filtered one')],
          facets: { mentionedIn: [{ value: 'TITLE', count: 0 }, { value: 'ABSTRACT', count: 1 }, { value: 'BODY', count: 0 }] } });
      }),
    );
    renderApp(<Routes><Route path="/source/:id" element={<SourcePage />} /></Routes>, '/source/7?mentionedIn=ABSTRACT&language=de');
    expect(await screen.findByText('Filtered one')).toBeInTheDocument();
    expect(screen.queryByText('Recent one')).toBeNull();
    // one request: the list (limit 10) with the language filter, and the facet with it
    expect(seen).toHaveLength(1);
    const q = seen[0];
    expect(q.get('limit')).toBe('10');
    expect(q.get('source')).toBe('7');
    expect(q.getAll('mentionedIn')).toEqual(['ABSTRACT']);
    expect(q.getAll('language')).toEqual(['de']);
    expect(q.getAll('facet')).toEqual(['mentionedIn']);
    const facet = screen.getByRole('list', { name: 'Mentioned in' });
    expect(await within(facet).findByRole('button', { name: 'Abstract 1' })).toHaveAttribute('aria-current', 'true');
    // the selected language has no row in the journal's language table: it can still be cleared there
    expect(screen.getByRole('button', { name: 'Show papers in all languages' })).toBeInTheDocument();
    // feeds and follows do not filter by language: hidden while a language is selected
    expect(screen.queryByRole('link', { name: 'Atom feed' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Follow' })).toBeNull();
    expect(screen.getByText('Feeds and follows do not use these filters.')).toBeInTheDocument();
  });

  it('filtersThePapersByNamesActsSpeciesAndYear', async () => {
    const seen: URLSearchParams[] = [];
    server.use(
      taxGroupHandler,
      http.get('/api/sources/7', () => HttpResponse.json({
        id: 7, title: 'Zootaxa', tier: 'FOLLOWED', subfields: [], taxgroups: [], codes: [],
        years: [{ year: 2024, works: 3 }, { year: 2025, works: 8 }], recentWorks: [work(1, 'Recent one')] })),
      http.get('/api/works', ({ request }) => {
        seen.push(new URL(request.url).searchParams);
        return HttpResponse.json({ ...emptyPage, total: 42, results: [work(2, 'Filtered one')], facets: {} });
      }),
    );
    renderSource();
    expect(await screen.findByText('Recent one')).toBeInTheDocument();
    const user = userEvent.setup();
    const show = screen.getByRole('list', { name: 'Show papers' });
    await user.click(within(show).getByRole('button', { name: 'Naming species' }));
    expect(await screen.findByText('Filtered one')).toBeInTheDocument();
    expect(seen.at(-1)!.get('hasSpecies')).toBe('true');
    await user.click(within(show).getByRole('button', { name: 'With nomenclatural acts' }));
    await user.click(within(show).getByRole('button', { name: 'With scientific names' }));
    await waitFor(() => expect(seen.at(-1)!.get('hasNames')).toBe('true'));
    expect(seen.at(-1)!.get('hasActs')).toBe('true');
    expect(seen.at(-1)!.get('hasSpecies')).toBe('true');
    expect(within(show).getByRole('button', { name: 'Naming species' })).toHaveAttribute('aria-current', 'true');
    // a year bar filters by its year; the address keeps it
    await user.click(screen.getByRole('button', { name: '2025: 8 papers' }));
    await waitFor(() => expect(seen.at(-1)!.get('yearFrom')).toBe('2025'));
    expect(seen.at(-1)!.get('yearTo')).toBe('2025');
    expect(seen.at(-1)!.get('source')).toBe('7');
    expect(screen.getByTestId('location')).toHaveTextContent('year=2025');
    expect(screen.getByText(/42 papers/)).toBeInTheDocument();
    // feeds and follows know none of these filters
    expect(screen.queryByRole('link', { name: 'Atom feed' })).toBeNull();
    expect(screen.getByText('Feeds and follows do not use these filters.')).toBeInTheDocument();
    // the link to all papers carries what the search page knows
    expect(screen.getByRole('link', { name: 'All papers of this journal' }))
      .toHaveAttribute('href', '/?source=7&hasActs=true&hasSpecies=true&yearFrom=2025&yearTo=2025');
    // a second click on the year clears it
    await user.click(screen.getByRole('button', { name: '2025: 8 papers' }));
    await waitFor(() => expect(seen.at(-1)!.has('yearFrom')).toBe(false));
  });

  it('theJournalsTaxonTreeFiltersItsPapers', async () => {
    const works: URLSearchParams[] = [];
    const trees: URLSearchParams[] = [];
    server.use(
      taxGroupHandler,
      http.get('/api/sources/7', () => HttpResponse.json({
        id: 7, title: 'Arachnologische Mitteilungen', tier: 'FOLLOWED', subfields: [], taxgroups: [], codes: [],
        years: [{ year: 2025, works: 8 }], recentWorks: [work(1, 'Recent one')] })),
      http.get('/api/stats/taxa', ({ request }) => {
        const q = new URL(request.url).searchParams;
        trees.push(q);
        return HttpResponse.json(q.get('taxon')
          ? { rootId: 'O', path: [{ id: 'O', name: 'Araneae', rank: 'order', works: 9 }, { id: 'F1', name: 'Araneidae', rank: 'family', works: 4 }],
            children: [], childrenTotal: 0 }
          : { rootId: 'O', path: [{ id: 'O', name: 'Araneae', rank: 'order', works: 9 }],
            children: [{ id: 'F1', name: 'Araneidae', rank: 'family', works: 4 }], childrenTotal: 1 });
      }),
      http.get('/api/works', ({ request }) => {
        works.push(new URL(request.url).searchParams);
        return HttpResponse.json({ ...emptyPage, total: 4, results: [work(2, 'An orb weaver')], facets: {} });
      }),
    );
    renderSource();
    const tree = await screen.findByRole('list', { name: 'Taxa' });
    // the journal's tree over all its years, whatever else is selected
    expect(trees[0].get('source')).toBe('7');
    expect(trees[0].has('yearFrom')).toBe(false);
    expect(screen.getByText('Papers of this journal naming each taxon, all years.')).toBeInTheDocument();
    const user = userEvent.setup();
    await user.click(within(tree).getByRole('button', { name: /Araneidae/ }));
    expect(await screen.findByText('An orb weaver')).toBeInTheDocument();
    expect(works.at(-1)!.get('taxon')).toBe('F1');
    expect(screen.getByTestId('location')).toHaveTextContent('taxon=F1');
    expect(screen.queryByRole('link', { name: 'Atom feed' })).toBeNull();
    expect(screen.getByRole('link', { name: 'All papers of this journal' })).toHaveAttribute('href', '/?source=7&hasNames=all&taxon=F1');
    // the root clears it again
    await user.click(within(screen.getByRole('list', { name: 'Taxa' })).getByRole('button', { name: 'Araneae' }));
    await waitFor(() => expect(screen.getByTestId('location')).not.toHaveTextContent('taxon='));
    expect(trees.every((q) => !q.has('hasActs'))).toBe(true);
    // "With nomenclatural acts" switches the tree to papers with an act on a name of each taxon
    await user.click(screen.getByRole('button', { name: /With nomenclatural acts/ }));
    await waitFor(() => expect(trees.at(-1)!.get('hasActs')).toBe('true'));
    expect(screen.getByText('Papers of this journal with a nomenclatural act on a name of each taxon, all years.'))
      .toBeInTheDocument();
  });

  it('keepsFeedWithoutLanguageFilter', async () => {
    server.use(taxGroupHandler, http.get('/api/sources/7', () => HttpResponse.json({
      id: 7, title: 'Zootaxa', tier: 'FOLLOWED', subfields: [], taxgroups: [], codes: [], years: [], recentWorks: [] })));
    renderApp(<Routes><Route path="/source/:id" element={<SourcePage />} /></Routes>, '/source/7?mentionedIn=ABSTRACT');
    expect(await screen.findByRole('link', { name: 'Atom feed' })).toHaveAttribute('href', '/feeds/source/7.atom?mentionedIn=ABSTRACT');
    expect(screen.queryByText('Feeds and follows do not use these filters.')).toBeNull();
  });

  it('mergedJournalAddressIsReplaced', async () => {
    const survivor = () => HttpResponse.json({
      id: 9, title: 'Survivor', tier: 'FOLLOWED', subfields: [], taxgroups: [], codes: [], years: [], recentWorks: [],
    });
    // the merged id answers the survivor; at the survivor's own address the same body comes back
    server.use(taxGroupHandler, http.get('/api/sources/7', survivor), http.get('/api/sources/9', survivor));
    renderApp(<Routes><Route path="/source/:id" element={<SourcePage />} /></Routes>, '/source/7?mentionedIn=TITLE');
    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent('/source/9'));
    expect(await screen.findByRole('heading', { name: 'Survivor' })).toBeInTheDocument();
    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent('/source/9?mentionedIn=TITLE'));
  });

  it('namesTheCollectionsOfTheJournalOnlyForAMember', async () => {
    const detail = (over: object) => ({ id: 7, title: 'Zootaxa', subfields: [], taxgroups: [], codes: [], years: [], recentWorks: [], ...over });
    server.use(taxGroupHandler, http.get('/api/sources/7', () => HttpResponse.json(detail({
      collections: [{ slug: 'zobodat', title: 'ZOBODAT' }, { slug: 'springer-com', title: 'springer.com' }],
    }))));
    const first = renderApp(<Routes><Route path="/source/:id" element={<SourcePage />} /></Routes>, '/source/7');
    expect(await screen.findByRole('heading', { name: 'Zootaxa' })).toBeInTheDocument();
    expect(screen.getByText(/^Collections:/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'ZOBODAT' })).toHaveAttribute('href', '/collection/zobodat');
    expect(screen.getByRole('link', { name: 'springer.com' })).toHaveAttribute('href', '/collection/springer-com');
    first.unmount();

    server.use(http.get('/api/sources/7', () => HttpResponse.json(detail({ collections: [] }))));
    renderSource();
    expect(await screen.findByRole('heading', { name: 'Zootaxa' })).toBeInTheDocument();
    expect(screen.queryByText(/^Collections:/)).toBeNull();
  });
});

