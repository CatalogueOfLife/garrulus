import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { Route, Routes } from 'react-router-dom';
import { CollectionPage } from './CollectionPage';
import { server, meBody } from '../test/server';
import { renderApp } from '../test/render';

const collection = {
  slug: 'zobodat', kind: 'CURATED', domain: null, title: 'ZOBODAT', description: 'Austrian natural history journals.',
  homepage: 'https://www.zobodat.at/', journals: 2, journalIds: [7, 8],
};
const item = (id: number, title: string) => ({ id, title, level: 'TAXONOMIC', subfields: [], taxgroups: [], codes: [], worksPerYear: 40 });

function renderCollection(slug = 'zobodat') {
  return renderApp(<Routes><Route path="/collection/:slug" element={<CollectionPage />} /></Routes>, `/collection/${slug}`);
}

describe('CollectionPage', () => {
  it('showsTheCollectionWithItsActionsAndJournals', async () => {
    const seen: URLSearchParams[] = [];
    const tree: URLSearchParams[] = [];
    server.use(
      http.get('/api/stats/taxa', ({ request }) => {
        tree.push(new URL(request.url).searchParams);
        return HttpResponse.json({ rootId: null, path: [], children: [], childrenTotal: 0 });
      }),
      http.get('/api/collections/zobodat', () => HttpResponse.json(collection)),
      http.get('/api/sources', ({ request }) => {
        seen.push(new URL(request.url).searchParams);
        return HttpResponse.json({ total: 2, limit: 50, offset: 0, results: [item(7, 'Linzer biologische Beitraege'), item(8, 'Stapfia')] });
      }),
    );
    renderCollection();
    expect(await screen.findByRole('heading', { name: 'ZOBODAT' })).toBeInTheDocument();
    expect(screen.getByText('Austrian natural history journals.')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /zobodat\.at/ })).toHaveAttribute('href', 'https://www.zobodat.at/');
    expect(screen.getByRole('link', { name: 'Show papers' })).toHaveAttribute('href', '/?collection=zobodat');
    expect(screen.getByRole('link', { name: 'Atom feed' })).toHaveAttribute('href', '/feeds/collection/zobodat.atom');
    expect(await screen.findByRole('link', { name: 'Follow' })).toBeInTheDocument();
    expect(await screen.findByRole('link', { name: 'Stapfia' })).toHaveAttribute('href', '/source/8');
    expect(seen[0].get('collection')).toBe('zobodat');
    expect(seen[0].has('q')).toBe(false); // no empty parameter is sent
    // the taxon tree over the collection
    await waitFor(() => expect(tree.length).toBeGreaterThan(0));
    expect(tree[0].get('collection')).toBe('zobodat');
    expect(document.title).toBe('Garrulus — ZOBODAT');
  });

  it('keepsThePageOfItsJournalsInTheAddress', async () => {
    const seen: URLSearchParams[] = [];
    server.use(
      http.get('/api/collections/zobodat', () => HttpResponse.json(collection)),
      http.get('/api/sources', ({ request }) => {
        seen.push(new URL(request.url).searchParams);
        return HttpResponse.json({ total: 120, limit: 50, offset: 0, results: [item(7, 'Linzer biologische Beitraege')] });
      }),
    );
    renderApp(<Routes><Route path="/collection/:slug" element={<CollectionPage />} /></Routes>, '/collection/zobodat?page=2');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: '3' }));
    expect(seen[0].get('offset')).toBe('50');
    await waitFor(() => expect(seen.at(-1)!.get('offset')).toBe('100'));
    expect(screen.getByTestId('location')).toHaveTextContent('/collection/zobodat?page=3');
    await user.click(screen.getByRole('button', { name: '1' }));
    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent(/zobodat$/));
  });

  it('followsTheCollectionBySlug', async () => {
    let body: unknown = null;
    server.use(
      http.get('/api/me', () => HttpResponse.json(meBody)),
      http.get('/api/me/subscriptions', () => HttpResponse.json([])),
      http.get('/api/collections/zobodat', () => HttpResponse.json(collection)),
      http.get('/api/sources', () => HttpResponse.json({ total: 0, limit: 50, offset: 0, results: [] })),
      http.post('/api/me/subscriptions', async ({ request }) => {
        body = await request.json();
        return HttpResponse.json({}, { status: 201 });
      }),
    );
    renderCollection();
    const user = (await import('@testing-library/user-event')).default;
    await user.click(await screen.findByRole('button', { name: 'Follow' }));
    const dialog = await screen.findByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(body).toMatchObject({ type: 'COLLECTION', target: 'zobodat', label: 'ZOBODAT' }));
  });

  it('saysSoForAnUnknownCollection', async () => {
    server.use(http.get('/api/collections/nope', () => HttpResponse.json({ error: 'no collection nope' }, { status: 404 })));
    renderCollection('nope');
    expect(await screen.findByText('Collection not found')).toBeInTheDocument();
  });
});
