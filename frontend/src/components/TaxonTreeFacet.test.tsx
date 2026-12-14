import userEvent from '@testing-library/user-event';
import { screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { TaxonTreeFacet } from './TaxonTreeFacet';
import { server } from '../test/server';
import { renderApp } from '../test/render';

const t = (id: string | null, name: string, rank: string | null, works: number | null) => ({ id, name, rank, works });

describe('TaxonTreeFacet', () => {
  it('showsThePathToTheFocusAndItsChildrenWithCounts', async () => {
    const seen: URLSearchParams[] = [];
    server.use(http.get('/api/stats/taxa', ({ request }) => {
      seen.push(new URL(request.url).searchParams);
      return HttpResponse.json({ rootId: 'O',
        path: [t('O', 'Araneae', 'order', 9), t('F1', 'Araneidae', 'family', 4)],
        children: [t('G1', 'Araneus', 'genus', 3), t('G2', 'Argiope', 'genus', 1)],
        childrenTotal: 2,
      });
    }));
    const picked: (string | undefined)[] = [];
    renderApp(<TaxonTreeFacet source="7" focus="F1" onFocus={(id) => picked.push(id)} />);
    const tree = await screen.findByRole('list', { name: 'Taxa' });
    expect(seen[0].get('source')).toBe('7');
    expect(seen[0].get('taxon')).toBe('F1');
    // the path: the root is a button, the focus is current; its count stands at the right
    expect(within(tree).getByText('Araneidae').closest('[aria-current]')).toHaveAttribute('aria-current', 'true');
    expect(within(tree).getByText('4')).toBeInTheDocument();
    const user = userEvent.setup();
    await user.click(within(tree).getByRole('button', { name: /Araneus\s*3/ }));
    expect(picked).toEqual(['G1']);
    // the root clears the focus
    await user.click(within(tree).getByRole('button', { name: 'Araneae' }));
    expect(picked).toEqual(['G1', undefined]);
  });

  it('withActsCountsOnlyPapersWithAnActOnANameOfEachTaxon', async () => {
    const seen: URLSearchParams[] = [];
    server.use(http.get('/api/stats/taxa', ({ request }) => {
      seen.push(new URL(request.url).searchParams);
      return HttpResponse.json({ rootId: 'O', path: [t('O', 'Araneae', 'order', 2)], children: [], childrenTotal: 0 });
    }));
    renderApp(<TaxonTreeFacet acts onFocus={() => {}} />);
    await screen.findByRole('list', { name: 'Taxa' });
    expect(seen[0].get('hasActs')).toBe('true');
  });

  it('aFocusAboveTheRootGoesToTheTaxonClickedNotToTheRoot', async () => {
    server.use(http.get('/api/stats/taxa', () => HttpResponse.json({ rootId: 'O',
      path: [t('K', 'Animalia', 'kingdom', 9), t('P', 'Arthropoda', 'phylum', 9)], children: [t('C', 'Arachnida', 'class', 9)],
      childrenTotal: 1 })));
    const picked: (string | undefined)[] = [];
    renderApp(<TaxonTreeFacet focus="P" onFocus={(id) => picked.push(id)} />);
    const tree = await screen.findByRole('list', { name: 'Taxa' });
    await userEvent.setup().click(within(tree).getByRole('button', { name: 'Animalia' }));
    expect(picked).toEqual(['K']);
  });

  it('aTaxonOnThePathBelowTheRootBecomesTheFocus', async () => {
    server.use(http.get('/api/stats/taxa', () => HttpResponse.json({ rootId: null,
      path: [t(null, 'All', null, null), t('K', 'Animalia', 'kingdom', 5), t('P', 'Arthropoda', 'phylum', 5)],
      children: [], childrenTotal: 0 })));
    const picked: (string | undefined)[] = [];
    renderApp(<TaxonTreeFacet focus="P" onFocus={(id) => picked.push(id)} />);
    const tree = await screen.findByRole('list', { name: 'Taxa' });
    const user = userEvent.setup();
    await user.click(within(tree).getByRole('button', { name: 'Animalia' }));
    await user.click(within(tree).getByRole('button', { name: 'All taxa' }));
    expect(picked).toEqual(['K', undefined]);
  });

  it('showsAllChildrenOnRequest', async () => {
    const seen: URLSearchParams[] = [];
    server.use(http.get('/api/stats/taxa', ({ request }) => {
      const q = new URL(request.url).searchParams;
      seen.push(q);
      const n = q.get('all') === 'true' ? 25 : 20;
      return HttpResponse.json({ path: [t('F2', 'Salticidae', 'family', 30)],
        children: Array.from({ length: n }, (_, i) => t(`G${i}`, `Genus${i}`, 'genus', 1)), childrenTotal: 25 });
    }));
    renderApp(<TaxonTreeFacet onFocus={() => {}} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Show all 25' }));
    await waitFor(() => expect(screen.getByText('Genus24')).toBeInTheDocument());
    expect(seen.at(-1)!.get('all')).toBe('true');
  });

  it('anUnknownFocusOffersAllTaxa', async () => {
    server.use(http.get('/api/stats/taxa', () => HttpResponse.json({ error: 'unknown taxon X' }, { status: 404 })));
    const picked: (string | undefined)[] = [];
    renderApp(<TaxonTreeFacet focus="X" onFocus={(id) => picked.push(id)} />);
    // a synonym or an unplaced taxon still lists papers: the tree only says it has no place for it
    expect(await screen.findByText('This taxon has no place in the tree (a synonym or not placed).')).toBeInTheDocument();
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Show all taxa' }));
    expect(picked).toEqual([undefined]);
  });

  it('showsNothingWithoutTaxa', async () => {
    let asked = false;
    server.use(http.get('/api/stats/taxa', () => {
      asked = true;
      return HttpResponse.json({ path: [], children: [], childrenTotal: 0 });
    }));
    renderApp(<TaxonTreeFacet onFocus={() => {}} />);
    await waitFor(() => expect(asked).toBe(true));
    expect(screen.queryByRole('list', { name: 'Taxa' })).toBeNull();
  });
});
