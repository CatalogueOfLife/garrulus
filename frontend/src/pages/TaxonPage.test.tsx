import { screen, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { Route, Routes } from 'react-router-dom';
import { TaxonPage, relevantVerbatim } from './TaxonPage';
import { server, work, emptyPage, xrHandler } from '../test/server';
import { renderApp } from '../test/render';

describe('TaxonPage', () => {
  it('taxonPageShowsYearsRecentWorksAndNewNames', async () => {
    const seen: string[] = [];
    server.use(
      xrHandler,
      http.get('https://api.checklistbank.org/dataset/316691/taxon/T1', () => HttpResponse.json({
        id: 'T1', label: 'Carabus Linnaeus, 1758', status: 'accepted', parentId: 'F', name: { scientificName: 'Carabus', rank: 'genus' },
      })),
      http.get('https://api.checklistbank.org/dataset/316691/taxon/T1/classification', () => HttpResponse.json([
        { id: 'A', name: 'Animalia', rank: 'kingdom' }, { id: 'F', name: 'Carabidae', rank: 'family' },
      ])),
      http.get('/api/taxa/T1/stats', () => HttpResponse.json({ taxonId: 'T1', total: 6, mainSubjectTotal: 3, years: [
        { year: 2025, works: 2, mainSubjectWorks: 1 }, { year: 2026, works: 4, mainSubjectWorks: 2 }] })),
      http.get('/api/works', ({ request }) => {
        const q = new URL(request.url).searchParams;
        seen.push(q.toString());
        expect(q.get('taxon')).toBe('T1');
        if (q.get('hasActs') === 'true') return HttpResponse.json({ ...emptyPage, total: 1, results: [{ ...work(2, 'A new species of Carabus'), hasActs: true }] });
        return HttpResponse.json({ ...emptyPage, total: 12, results: [work(1, 'Carabid revision'), work(3, 'Second paper')] });
      }),
      http.get('/api/works/1', () => HttpResponse.json({ id: 1, authors: [], retained: false, hasActs: false, codes: [], taxgroups: [], names: [],
        contexts: [{ localId: 'c', verbatim: 'Coleoptera: Carabidae', ranks: [{ rank: 'ORDER', name: 'Coleoptera' }, { rank: 'FAMILY', name: 'Carabidae' }], scope: 'DOCUMENT', blockId: 'b' }], text: null })),
      http.get('/api/works/3', () => HttpResponse.json({ id: 3, authors: [], retained: false, hasActs: false, codes: [], taxgroups: [], names: [],
        contexts: [{ localId: 'c', verbatim: 'Coleoptera: Carabidae', ranks: [{ rank: 'ORDER', name: 'Coleoptera' }, { rank: 'FAMILY', name: 'Carabidae' }], scope: 'DOCUMENT', blockId: 'b' },
                   { localId: 'd', verbatim: 'Insecta; Coleoptera', ranks: [{ rank: 'CLASS', name: 'Insecta' }, { rank: 'ORDER', name: 'Coleoptera' }], scope: 'DOCUMENT', blockId: 'b' },
                   { localId: 'e', verbatim: 'Genus Carabus', ranks: [{ rank: 'GENUS', name: 'Carabus' }], scope: 'SECTION', blockId: 'b' }], text: null })),
    );
    renderApp(<Routes><Route path="/taxon/:id" element={<TaxonPage />} /></Routes>, '/taxon/T1');
    expect(await screen.findByRole('heading', { name: 'Carabus' })).toBeInTheDocument();
    expect(screen.getByText('genus')).toBeInTheDocument();
    expect(screen.getByRole('heading', { level: 1 }).querySelector('i')).not.toBeNull();
    expect(screen.getByRole('link', { name: 'Atom feed' })).toHaveAttribute('href', '/feeds/taxon/T1.atom');
    expect(screen.getByRole('link', { name: 'col:T1' })).toHaveAttribute('href', 'https://www.catalogueoflife.org/data/taxon/T1');
    expect(await screen.findByText('6')).toBeInTheDocument();
    expect(await screen.findByText('Carabidae')).toBeInTheDocument();
    expect(await screen.findAllByTestId('year-bar')).toHaveLength(2);
    const recent = screen.getByRole('region', { name: 'Recent papers (main subject)' });
    expect(await within(recent).findByText('Carabid revision')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /All 12 papers/ })).toHaveAttribute('href', '/?taxon=T1&mainSubjectOnly=true');
    const names = screen.getByRole('region', { name: 'New names (main subject)' });
    expect(await within(names).findByText('A new species of Carabus')).toBeInTheDocument();
    const verb = screen.getByRole('region', { name: 'Verbatim classifications used' });
    // kept: a context naming the taxon itself or one of its ancestors (Animalia, Carabidae)
    expect(await within(verb).findByText('Genus Carabus')).toBeInTheDocument();
    expect(within(verb).getAllByText('Coleoptera: Carabidae')).toHaveLength(1); // de-duplicated
    // dropped: Insecta and Coleoptera are not in the CLB classification of this taxon
    expect(within(verb).queryByText('Insecta; Coleoptera')).not.toBeInTheDocument();
    expect(document.title).toBe('Garrulus — Carabus');
  });

  it('relevantVerbatimKeepsContextsNamingTheTaxonOrAnAncestor', () => {
    const ctx = (verbatim: string, ...names: string[]) => ({
      localId: verbatim, verbatim, ranks: names.map((name) => ({ rank: 'FAMILY', name })), scope: 'DOCUMENT', blockId: 'b',
    });
    const contexts = [ctx('A: B', 'A', 'B'), ctx('C', 'C'), ctx('a: b', 'carabidae '), ctx('A: B', 'A', 'B'), ctx('none')];
    expect(relevantVerbatim(contexts, ['Carabidae', 'B', undefined])).toEqual(['A: B', 'a: b']);
    expect(relevantVerbatim(contexts, [undefined])).toEqual([]);
  });

  it('unknownTaxonShowsTheNotFoundState', async () => {
    server.use(
      xrHandler,
      http.get('https://api.checklistbank.org/dataset/316691/taxon/T404', () => HttpResponse.json({ message: 'nope' }, { status: 404 })),
      http.get('https://api.checklistbank.org/dataset/316691/taxon/T404/classification', () => HttpResponse.json({ message: 'nope' }, { status: 404 })),
      http.get('https://api.checklistbank.org/dataset/316691/nameusage/T404', () => HttpResponse.json({ message: 'nope' }, { status: 404 })),
      http.get('/api/taxa/T404/stats', () => HttpResponse.json({ taxonId: 'T404', total: 0, mainSubjectTotal: 0, years: [] })),
      http.get('/api/works', () => HttpResponse.json(emptyPage)),
    );
    renderApp(<Routes><Route path="/taxon/:id" element={<TaxonPage />} /></Routes>, '/taxon/T404');
    expect(await screen.findByRole('heading', { level: 1, name: 'Taxon not found' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Go to the search' })).toHaveAttribute('href', '/');
  });

  it('aSynonymLinksItsAcceptedTaxon', async () => {
    server.use(
      xrHandler,
      http.get('https://api.checklistbank.org/dataset/316691/taxon/S1', () => HttpResponse.json({ message: 'nope' }, { status: 404 })),
      http.get('https://api.checklistbank.org/dataset/316691/taxon/S1/classification', () => HttpResponse.json({ message: 'nope' }, { status: 404 })),
      http.get('https://api.checklistbank.org/dataset/316691/nameusage/S1', () => HttpResponse.json({
        id: 'S1', status: 'ambiguous synonym', parentId: 'T1', name: { scientificName: 'Carabus nemorosus', rank: 'species' },
        accepted: { id: 'T1', status: 'accepted', name: { scientificName: 'Carabus nemoralis', rank: 'species' } },
      })),
      http.get('/api/taxa/S1/stats', () => HttpResponse.json({ taxonId: 'S1', total: 0, mainSubjectTotal: 0, years: [] })),
      http.get('/api/works', () => HttpResponse.json(emptyPage)),
    );
    renderApp(<Routes><Route path="/taxon/:id" element={<TaxonPage />} /></Routes>, '/taxon/S1');
    expect(await screen.findByRole('heading', { level: 1, name: 'Carabus nemorosus' })).toBeInTheDocument();
    expect(screen.getByText('ambiguous synonym')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Carabus nemoralis' })).toHaveAttribute('href', '/taxon/T1');
    expect(screen.queryByText(/not in the current Catalogue of Life release/)).toBeNull();
  });

  it('showsThePapersWhenChecklistBankIsDown', async () => {
    server.use(
      xrHandler,
      http.get('https://api.checklistbank.org/dataset/316691/taxon/T1', () => new HttpResponse(null, { status: 503 })),
      http.get('https://api.checklistbank.org/dataset/316691/taxon/T1/classification', () => new HttpResponse(null, { status: 503 })),
      http.get('/api/taxa/T1/stats', () => HttpResponse.json({ taxonId: 'T1', total: 6, mainSubjectTotal: 3, years: [] })),
      http.get('/api/works', ({ request }) => HttpResponse.json(new URL(request.url).searchParams.get('hasActs')
        ? emptyPage : { ...emptyPage, total: 1, results: [work(1, 'Carabid revision')] })),
      http.get('/api/works/1', () => HttpResponse.json({ id: 1, contexts: [] })),
    );
    renderApp(<Routes><Route path="/taxon/:id" element={<TaxonPage />} /></Routes>, '/taxon/T1');
    expect(await screen.findByRole('heading', { level: 1, name: 'Taxon T1' })).toBeInTheDocument();
    expect(screen.getByText(/could not be loaded from the Catalogue of Life/)).toBeInTheDocument();
    expect(await screen.findByText('Carabid revision')).toBeInTheDocument();
  });

  it('languageBreakdownAndMentionedIn', async () => {
    const seen: URLSearchParams[] = [];
    server.use(
      xrHandler,
      http.get('https://api.checklistbank.org/dataset/316691/taxon/T1', () => HttpResponse.json({
        id: 'T1', label: 'Carabus', status: 'accepted', name: { scientificName: 'Carabus', rank: 'genus' } })),
      http.get('https://api.checklistbank.org/dataset/316691/taxon/T1/classification', () => HttpResponse.json([])),
      http.get('/api/taxa/T1/stats', () => HttpResponse.json({ taxonId: 'T1', total: 6, mainSubjectTotal: 3, years: [],
        languages: [{ language: 'de', year: 2025, works: 4 }, { language: 'en', year: 2025, works: 2 }] })),
      http.get('/api/works', ({ request }) => {
        const q = new URL(request.url).searchParams;
        seen.push(q);
        return HttpResponse.json(q.getAll('facet').includes('mentionedIn')
          ? { ...emptyPage, facets: { mentionedIn: [{ value: 'TITLE', count: 2 }, { value: 'ABSTRACT', count: 5 }, { value: 'BODY', count: 1 }] } }
          : emptyPage);
      }),
    );
    renderApp(<Routes><Route path="/taxon/:id" element={<TaxonPage />} /></Routes>, '/taxon/T1?mentionedIn=TITLE');
    const langs = await screen.findByRole('region', { name: 'Languages' });
    expect(within(langs).getByRole('rowheader', { name: 'German' })).toBeInTheDocument();
    const facet = screen.getByRole('list', { name: 'Mentioned in' });
    expect(await within(facet).findByRole('button', { name: 'Title 2' })).toHaveAttribute('aria-current', 'true');
    expect(within(facet).getByRole('button', { name: 'Abstract 5' })).toBeInTheDocument();
    expect(await screen.findByRole('link', { name: 'Atom feed' })).toHaveAttribute('href', '/feeds/taxon/T1.atom?mentionedIn=TITLE');
    // the lists (limit 10) filter by the part; no separate count queries: the recent list (main subjects) asks for the facet
    expect(seen.every((q) => q.get('limit') === '10' && q.getAll('mentionedIn').join() === 'TITLE')).toBe(true);
    const withFacet = seen.filter((q) => q.getAll('facet').includes('mentionedIn'));
    expect(withFacet.length).toBeGreaterThan(0);
    expect(withFacet.every((q) => q.get('taxon') === 'T1' && q.get('mainSubjectOnly') === 'true' && !q.has('hasActs'))).toBe(true);
  });
});
