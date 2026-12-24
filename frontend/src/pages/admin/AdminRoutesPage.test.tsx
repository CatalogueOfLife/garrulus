import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { AdminRoutesPage } from './AdminRoutesPage';
import { renderApp } from '../../test/render';
import { server } from '../../test/server';

const item = (id: number, over = {}) => ({
  id, sourceId: 40 + id, sourceTitle: `Journal ${id}`, sourceTier: 'FOLLOWED', sourceActive: true, sourcePublicationStatus: 'ACTIVE',
  layer: 'OAI', config: { base: 'https://epub.jku.at/oai', set: 'obvulilbb', prefix: 'oai_dc' }, status: 'ACTIVE', origin: 'ADMIN',
  lastOk: '2026-12-01T05:00:00Z', created: '2026-11-01T00:00:00Z', ...over,
});

describe('AdminRoutesPage', () => {
  it('listsRoutesWithTheirJournal', async () => {
    const seen: URLSearchParams[] = [];
    server.use(http.get('/api/admin/routes', ({ request }) => {
      seen.push(new URL(request.url).searchParams);
      return HttpResponse.json({ total: 2, items: [item(1), item(2, { status: 'BROKEN', lastError: 'Identify failed', sourceTitle: '<b>Bold</b>' })] });
    }));
    renderApp(<AdminRoutesPage />, '/admin/routes');
    expect(await screen.findByRole('link', { name: 'Journal 1' })).toHaveAttribute('href', '/admin/journals/41');
    expect(screen.getByText('2 routes')).toBeInTheDocument();
    expect(screen.getByText('Last error: Identify failed')).toBeInTheDocument();
    expect(screen.getAllByText('set: obvulilbb')).toHaveLength(2);
    expect(screen.getByRole('link', { name: '<b>Bold</b>' })).toBeInTheDocument(); // journal titles are text
    expect(seen[0].get('limit')).toBe('50');
    expect(seen[0].has('status')).toBe(false);
  });
  it('filtersByStatusAndSearch', async () => {
    const seen: URLSearchParams[] = [];
    server.use(http.get('/api/admin/routes', ({ request }) => {
      seen.push(new URL(request.url).searchParams);
      return HttpResponse.json({ total: 0, items: [] });
    }));
    renderApp(<AdminRoutesPage />, '/admin/routes');
    await waitFor(() => expect(seen).toHaveLength(1));
    const user = userEvent.setup();
    await user.selectOptions(screen.getByLabelText('Status'), 'BROKEN');
    await waitFor(() => expect(seen.at(-1)?.get('status')).toBe('BROKEN'));
    await user.type(screen.getByLabelText('Search'), 'jku{Enter}');
    await waitFor(() => expect(seen.at(-1)?.get('q')).toBe('jku'));
    expect(seen.at(-1)?.get('status')).toBe('BROKEN');
  });
  it('verifyAgainAndPause', async () => {
    server.use(http.get('/api/admin/routes', () => HttpResponse.json({ total: 1, items: [item(1)] })));
    let verified = false; let patched: unknown;
    server.use(http.post('/api/admin/sources/41/routes/1/verify', () => { verified = true; return HttpResponse.json({ id: 9 }, { status: 202 }); }));
    server.use(http.patch('/api/admin/sources/41/routes/1', async ({ request }) => { patched = await request.json(); return HttpResponse.json(item(1, { status: 'PAUSED' })); }));
    renderApp(<AdminRoutesPage />, '/admin/routes');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Verify again' }));
    expect(await screen.findByText('The check of route 1 is queued.')).toBeInTheDocument();
    expect(verified).toBe(true);
    await user.click(screen.getByRole('button', { name: 'Pause' }));
    await waitFor(() => expect(patched).toEqual({ status: 'PAUSED' }));
  });
  it('saysInTheRowWhatAnActionDid', async () => {
    server.use(http.get('/api/admin/routes', () => HttpResponse.json({ total: 2, items: [item(1), item(2)] })));
    server.use(http.post('/api/admin/sources/42/routes/2/verify', () => new HttpResponse(null, { status: 500 })));
    renderApp(<AdminRoutesPage />, '/admin/routes');
    const row = (await screen.findByRole('link', { name: 'Journal 2' })).closest('tbody') as HTMLElement;
    await userEvent.setup().click(within(row).getByRole('button', { name: 'Verify again' }));
    expect(await within(row).findByRole('alert')).toHaveTextContent('Request failed (500)');
    expect(screen.getAllByRole('alert')).toHaveLength(1);
  });
  it('deleteAfterConfirming', async () => {
    let listed = 0; let deleted = 0;
    server.use(http.get('/api/admin/routes', () => { listed++; return HttpResponse.json({ total: 1, items: [item(1)] }); }));
    server.use(http.delete('/api/admin/sources/41/routes/1', () => { deleted++; return new HttpResponse(null, { status: 204 }); }));
    renderApp(<AdminRoutesPage />, '/admin/routes');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Delete' }));
    expect(screen.getByText('Delete route 1? This cannot be undone.')).toBeInTheDocument();
    expect(deleted).toBe(0);
    await user.click(screen.getByRole('button', { name: 'Yes, delete' }));
    await waitFor(() => expect(deleted).toBe(1));
    await waitFor(() => expect(listed).toBeGreaterThan(1));
  });
  it('deleteOfDiscoveredRouteWarns', async () => {
    server.use(http.get('/api/admin/routes', () => HttpResponse.json({ total: 1, items: [item(1, { origin: 'DISCOVERED' })] })));
    renderApp(<AdminRoutesPage />, '/admin/routes');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Delete' }));
    expect(screen.getByText('Delete route 1? It may be added again by seeding or discovery; Pause keeps it out for good.')).toBeInTheDocument();
  });
  it('deletesAPublisherFeedById', async () => {
    server.use(http.get('/api/admin/routes', () => HttpResponse.json({ total: 1, items: [publisher()] })));
    let deleted = false;
    server.use(http.delete('/api/admin/routes/7', () => { deleted = true; return new HttpResponse(null, { status: 204 }); }));
    renderApp(<AdminRoutesPage />, '/admin/routes');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Delete' }));
    await user.click(screen.getByRole('button', { name: 'Yes, delete' }));
    await waitFor(() => expect(deleted).toBe(true));
  });
  it('showsAFeedRouteWithItsUrlAndOptOut', async () => {
    server.use(http.get('/api/admin/routes', () => HttpResponse.json({ total: 1, items: [item(1, {
      layer: 'FEED', status: 'BROKEN', config: { url: 'https://j.example.org/feed' }, optOut: 'search=no',
      lastError: 'j.example.org asks not to be used for search' })] })));
    renderApp(<AdminRoutesPage />, '/admin/routes');
    expect(await screen.findByText('https://j.example.org/feed')).toBeInTheDocument();
    expect(screen.getByText('opted out: search=no')).toBeInTheDocument();
    const user = userEvent.setup();
    const layer = screen.getByLabelText('Layer');
    expect(within(layer).getByRole('option', { name: 'FEED' })).toBeInTheDocument();
    await user.selectOptions(layer, 'FEED');
  });
  const publisher = (over = {}) => item(7, {
    sourceId: null, sourceTitle: null, sourceTier: null, sourceActive: null, sourcePublicationStatus: null,
    layer: 'FEED', status: 'PENDING', config: { url: 'https://pub.example.org/all.rss', scope: 'multi' }, ...over });
  it('showsPublisherFeedRow', async () => {
    server.use(http.get('/api/admin/routes', () => HttpResponse.json({ total: 2, items: [publisher(), item(1)] })));
    let verified = false; let patched: unknown;
    server.use(http.post('/api/admin/routes/7/verify', () => { verified = true; return HttpResponse.json({ id: 9 }, { status: 202 }); }));
    server.use(http.patch('/api/admin/routes/7', async ({ request }) => { patched = await request.json(); return HttpResponse.json(publisher({ status: 'PAUSED' })); }));
    renderApp(<AdminRoutesPage />, '/admin/routes');
    expect(await screen.findByText('publisher feed')).toBeInTheDocument();
    expect(screen.getByText('scope: multi')).toBeInTheDocument();
    expect(screen.queryByText(/inactive/)).toBeNull();
    expect(screen.getAllByRole('link').filter((a) => a.getAttribute('href')?.includes('null'))).toHaveLength(0);
    const row = screen.getByText('publisher feed').closest('tbody') as HTMLElement;
    const user = userEvent.setup();
    await user.click(within(row).getByRole('button', { name: 'Verify again' }));
    expect(await within(row).findByText('The check of route 7 is queued.')).toBeInTheDocument();
    expect(verified).toBe(true);
    await user.click(within(row).getByRole('button', { name: 'Pause' }));
    await waitFor(() => expect(patched).toEqual({ status: 'PAUSED' }));
  });
  it('addsAPublisherFeed', async () => {
    server.use(http.get('/api/admin/routes', () => HttpResponse.json({ total: 0, items: [] })));
    let body: unknown;
    server.use(http.post('/api/admin/routes', async ({ request }) => { body = await request.json(); return HttpResponse.json({ id: 12 }, { status: 202 }); }));
    renderApp(<AdminRoutesPage />, '/admin/routes');
    const user = userEvent.setup();
    await user.type(await screen.findByLabelText('Publisher feed URL'), 'https://pub.example.org/all.rss');
    await user.click(screen.getByRole('button', { name: 'Add a publisher feed' }));
    await waitFor(() => expect(body).toEqual({ layer: 'FEED', config: { url: 'https://pub.example.org/all.rss', scope: 'multi' } }));
    expect(await screen.findByText(/Publisher feed 12 added/)).toBeInTheDocument();
    expect(screen.getByLabelText('Publisher feed URL')).toHaveValue('');
  });
  it('namesTheRouteThatHoldsTheUrl', async () => {
    server.use(http.get('/api/admin/routes', () => HttpResponse.json({ total: 0, items: [] })));
    server.use(http.post('/api/admin/routes', () => HttpResponse.json({ routeId: 5, sourceId: 41, sourceTitle: 'Zootaxa' }, { status: 409 })));
    renderApp(<AdminRoutesPage />, '/admin/routes');
    const user = userEvent.setup();
    await user.type(await screen.findByLabelText('Publisher feed URL'), 'https://pub.example.org/all.rss');
    await user.click(screen.getByRole('button', { name: 'Add a publisher feed' }));
    expect(await screen.findByText(/already the feed of Zootaxa \(route 5\)/)).toBeInTheDocument();
  });
});
