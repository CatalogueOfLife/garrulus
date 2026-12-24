import { screen, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { Route, Routes } from 'react-router-dom';
import { NamePage } from './NamePage';
import { server, work, emptyPage } from '../test/server';
import { renderApp } from '../test/render';

const worksHandler = http.get('/api/works', ({ request }) => {
  expect(new URL(request.url).searchParams.get('name')).toBe('5');
  return HttpResponse.json({ ...emptyPage, total: 1, results: [work(1, 'Carabid revision')] });
});

function renderName(id: string) {
  renderApp(<Routes><Route path="/name/:id" element={<NamePage />} /></Routes>, `/name/${id}`);
}

describe('NamePage', () => {
  it('namePageShowsMatchTimelineAndFirstAppearance', async () => {
    server.use(
      http.get('/api/names/5', () => HttpResponse.json({
        id: 5, name: 'Carabus nemoralis', kind: 'BINOMIAL', rank: 'SPECIES',
        match: { usageId: 'S1', usageName: 'Carabus nemoralis', rank: 'species', status: 'synonym', acceptedId: 'S2',
          classification: [{ id: 'A', name: 'Animalia', rank: 'kingdom' }, { id: 'F', name: 'Carabidae', rank: 'family' }] },
        timeline: [{ year: 2024, works: 1 }, { year: 2026, works: 3 }],
        firstAppearance: { workId: 9, title: 'The first paper', publicationDate: '2024-03-01' },
      })),
      worksHandler,
    );
    renderName('5');
    expect(await screen.findByRole('heading', { name: 'Carabus nemoralis' })).toBeInTheDocument();
    // rank and kind come in upper case from the API; no all-caps labels
    expect(screen.getByText('species')).toBeInTheDocument();
    expect(screen.getByText('binomial')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Atom feed' })).toHaveAttribute('href', '/feeds/name/5.atom');
    expect(screen.getByRole('heading', { level: 1 }).querySelector('i')).not.toBeNull();
    const match = screen.getByRole('region', { name: 'Match in COL' });
    // a synonym has no taxon page: only the accepted taxon is a link
    expect(within(match).getByText('Carabus nemoralis')).toBeInTheDocument();
    expect(within(match).queryByRole('link', { name: 'Carabus nemoralis' })).toBeNull();
    expect(within(match).getByRole('link', { name: /accepted/i })).toHaveAttribute('href', '/taxon/S2');
    expect(within(match).getByRole('link', { name: 'Carabidae' })).toHaveAttribute('href', '/taxon/F');
    expect(await screen.findAllByTestId('year-bar')).toHaveLength(3); // 2025 gap filled
    const first = screen.getByRole('region', { name: 'First appearance' });
    expect(within(first).getByRole('link', { name: 'The first paper' })).toHaveAttribute('href', '/work/9');
    expect(within(first).getByText(/1 Mar 2024/)).toBeInTheDocument();
    const works = screen.getByRole('region', { name: 'Papers naming this name' });
    expect(await within(works).findByText('Carabid revision')).toBeInTheDocument();
    expect(document.title).toBe('Garrulus — Carabus nemoralis');
    // a link inside a sentence is underlined, not only on hover
    expect(screen.getByRole('link', { name: 'What is this?' })).toHaveAttribute('data-underline', 'always');
  });

  it('showsRanksAndStatusesAsWords', async () => {
    server.use(
      http.get('/api/names/5', () => HttpResponse.json({
        id: 5, name: 'Abies sect. Abies', kind: 'SCIENTIFIC', rank: 'SECTION_BOTANY',
        match: { usageId: 'S1', usageName: 'Abies sect. Abies', rank: 'section_botany', status: 'provisionally_accepted', classification: [] },
        timeline: [], firstAppearance: null,
      })),
      worksHandler,
    );
    renderName('5');
    expect(await screen.findByText('section botany')).toBeInTheDocument();
    const match = screen.getByRole('region', { name: 'Match in COL' });
    expect(within(match).getByText('(section botany)', { exact: false })).toBeInTheDocument();
    expect(within(match).getByText(/provisionally accepted/)).toBeInTheDocument();
    expect(document.body.textContent).not.toMatch(/_/);
  });

  it('mentionedInFacetCountsPerPart', async () => {
    const seen: URLSearchParams[] = [];
    server.use(
      http.get('/api/names/5', () => HttpResponse.json({ id: 5, name: 'Foo bar', kind: 'SCIENTIFIC', match: null, timeline: [], firstAppearance: null })),
      http.get('/api/works', ({ request }) => {
        const q = new URL(request.url).searchParams;
        seen.push(q);
        return HttpResponse.json({ ...emptyPage, total: 4,
          facets: { mentionedIn: [{ value: 'TITLE', count: 1 }, { value: 'ABSTRACT', count: 4 }, { value: 'BODY', count: 0 }] } });
      }),
    );
    renderApp(<Routes><Route path="/name/:id" element={<NamePage />} /></Routes>, '/name/5?mentionedIn=ABSTRACT');
    const facet = await screen.findByRole('list', { name: 'Mentioned in' });
    expect(await within(facet).findByRole('button', { name: 'Abstract 4' })).toHaveAttribute('aria-current', 'true');
    // one request: the list, filtered by the part, carries the facet
    expect(seen).toHaveLength(1);
    expect(seen[0].get('name')).toBe('5');
    expect(seen[0].getAll('mentionedIn')).toEqual(['ABSTRACT']);
    expect(seen[0].getAll('facet')).toEqual(['mentionedIn']);
    // the search page lists named works only unless told otherwise: its count must match this one
    expect(screen.getByRole('link', { name: 'All 4 papers' })).toHaveAttribute('href', '/?name=5&hasNames=all&mentionedIn=ABSTRACT');
  });

  it('unmatchedNameSaysSo', async () => {
    server.use(
      http.get('/api/names/5', () => HttpResponse.json({ id: 5, name: 'Foo bar', kind: 'SCIENTIFIC', match: null, timeline: [], firstAppearance: null })),
      worksHandler,
    );
    renderName('5');
    expect(await screen.findByText(/not matched to the Catalogue of Life/i)).toBeInTheDocument();
  });

  it('unknownNameIsFriendly', async () => {
    server.use(http.get('/api/names/5', () => HttpResponse.json({ error: 'nope' }, { status: 404 })), worksHandler);
    renderName('5');
    expect(await screen.findByRole('heading', { level: 1, name: 'Name not found' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Go to the search' })).toHaveAttribute('href', '/');
  });

  it('otherErrorsStayAnAlert', async () => {
    server.use(http.get('/api/names/5', () => HttpResponse.json({ error: 'database down' }, { status: 500 })), worksHandler);
    renderName('5');
    expect(await screen.findByText('database down')).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Name not found' })).toBeNull();
  });
});
