import { act, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { Link, Route, Routes } from 'react-router-dom';
import type { LookupResult } from '../../api';
import { AdminJournalsPage } from './AdminJournalsPage';
import { AdminLookupPage, GIVE_UP_MS } from './AdminLookupPage';
import { renderApp } from '../../test/render';
import { server } from '../../test/server';

const FEED = 'https://www.example-journal.org/index.php/bex/gateway/plugin/WebFeedGatewayPlugin/rss';
const result = (over = {}) => ({
  page: { finalUrl: 'https://www.example-journal.org/', title: 'Bulletin of Examples', issns: ['1234-5679'], kind: 'OJS' },
  matches: [{ sourceId: 7, title: 'Bulletin of Examples', tier: 'FOLLOWED', publicationStatus: 'ACTIVE',
    reasons: ['issn', 'homepage-host', 'feed-dois'], doiHits: 18, hasFeedRoute: false, routeUrls: [] }],
  feeds: [
    { url: FEED, origin: 'gateway', format: 'RSS 1.0', items: 20, doiShare: 1, abstractShare: 0.95, newest: '2026-12-01',
      belongs: { '7': 'YES' }, multiJournal: false, recommended: true },
    { url: 'https://www.example-journal.org/feed/', origin: 'guess', format: 'RSS 2.0', items: 10, doiShare: 0, abstractShare: 0.5,
      belongs: { '7': 'NO_EVIDENCE' }, multiJournal: false, recommended: false },
    { url: 'https://www.example-journal.org/atom', origin: 'page', format: 'Atom', items: 20, doiShare: 0, abstractShare: 0.9,
      belongs: { '7': 'NO' }, multiJournal: false, recommended: false },
  ],
  otherRoutes: [{ layer: 'OAI', config: { base: 'https://www.example-journal.org/index.php/bex/oai', set: null, prefix: 'oai_dc' } }],
  notChecked: [],
  ...over,
});
const lookup = (state: string, over: Record<string, unknown> = {}) => ({
  id: 3, url: 'https://www.example-journal.org/', state, reason: null, created: '2026-12-09T10:00:00Z', finished: null, result: null, ...over,
});
const page = () => renderApp(
  <Routes>
    <Route path="/admin/lookups/:id" element={<AdminLookupPage />} />
    <Route path="/admin/journals" element={<AdminJournalsPage />} />
  </Routes>, '/admin/lookups/3');

describe('AdminLookupPage', () => {
  beforeEach(() => { server.use(http.get('/api/admin/lookups', () => HttpResponse.json([]))); });
  it('pollsUntilDoneAndShowsMatchesAndFeeds', async () => {
    let calls = 0;
    server.use(http.get('/api/admin/lookups/3', () => {
      calls++;
      return HttpResponse.json(calls < 2 ? lookup('RUNNING') : lookup('DONE', { result: result() }));
    }));
    page();
    expect(await screen.findByText(/looking up/i)).toBeInTheDocument();
    expect(await screen.findByRole('link', { name: 'Bulletin of Examples' }, { timeout: 4000 })).toHaveAttribute('href', '/admin/journals/7');
    expect(calls).toBeGreaterThanOrEqual(2);
    expect(screen.getByText(/OJS/)).toBeInTheDocument();
    expect(screen.getByText(/1234-5679/)).toBeInTheDocument();
    expect(screen.getByText(/18 feed DOIs/)).toBeInTheDocument();
    expect(screen.getByText(/homepage host/)).toBeInTheDocument();
    expect(screen.getByText('no feed route yet')).toBeInTheDocument();
    expect(screen.getByText(/RSS 1\.0 · 20 items · DOIs 100% · abstracts 95%/)).toBeInTheDocument();
    expect(screen.getByText(/belongs ✓/)).toBeInTheDocument();
    expect(screen.getByText(/belongs ✗/)).toBeInTheDocument();
    expect(screen.getByText(/no evidence/)).toBeInTheDocument();
    expect(screen.getByText(/Also: OAI/)).toBeInTheDocument();
  });

  it('addFeedRoutePostsToMatchedJournal', async () => {
    server.use(http.get('/api/admin/lookups/3', () => HttpResponse.json(lookup('DONE', { result: result() }))));
    let body: unknown;
    server.use(http.post('/api/admin/sources/7/routes', async ({ request }) => {
      body = await request.json();
      return HttpResponse.json({ id: 99 }, { status: 202 });
    }));
    page();
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Add ★ as feed route to Bulletin of Examples' }));
    await waitFor(() => expect(body).toEqual({ layer: 'FEED', config: { url: FEED } }));
    expect(await screen.findByText(/route .* added/i)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Add ★ as feed route to Bulletin of Examples' })).toBeDisabled();

    let oai: unknown;
    server.use(http.post('/api/admin/sources/7/routes', async ({ request }) => {
      oai = await request.json();
      return HttpResponse.json({ id: 100 }, { status: 202 });
    }));
    await user.click(screen.getByRole('button', { name: 'Add OAI route to Bulletin of Examples' }));
    await waitFor(() => expect(oai).toEqual({ layer: 'OAI', config: { base: 'https://www.example-journal.org/index.php/bex/oai', set: null, prefix: 'oai_dc' } }));
  });

  it('feedRouteTheJournalHasIsDisabled', async () => {
    const r = result() as unknown as Required<LookupResult>;
    r.matches[0] = { ...r.matches[0], hasFeedRoute: true, routeUrls: [FEED] };
    server.use(http.get('/api/admin/lookups/3', () => HttpResponse.json(lookup('DONE', { result: r }))));
    page();
    expect(await screen.findByRole('button', { name: 'Add ★ as feed route to Bulletin of Examples' })).toBeDisabled();
    expect(screen.getByRole('button', { name: `Add ${r.feeds[1].url} as feed route to Bulletin of Examples` })).toBeEnabled();
  });

  it('newJournalPrefillsNoIssnForm', async () => {
    const r = result({ matches: [], page: { finalUrl: 'https://www.example-journal.org/', title: 'Bulletin of Examples', issns: [], kind: 'OJS' } });
    server.use(http.get('/api/admin/lookups/3', () => HttpResponse.json(lookup('DONE', { result: r }))));
    server.use(http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })));
    page();
    await userEvent.setup().click(await screen.findByRole('button', { name: /New journal from this site/ }));
    expect(await screen.findByRole('heading', { name: 'Add a journal' })).toBeInTheDocument();
    expect(screen.getByLabelText('Title')).toHaveValue('Bulletin of Examples');
    expect(screen.getByLabelText('Homepage')).toHaveValue('https://www.example-journal.org/');
    expect(screen.getByLabelText('Route layer')).toHaveValue('FEED');
    expect(screen.getByLabelText(/Route config/)).toHaveValue(JSON.stringify({ url: FEED }));
  });

  it('newJournalWithAnIssnPrefillsTheIssnForm', async () => {
    const r = result({ matches: [] });
    server.use(http.get('/api/admin/lookups/3', () => HttpResponse.json(lookup('DONE', { result: r }))));
    server.use(http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })));
    page();
    await userEvent.setup().click(await screen.findByRole('button', { name: /New journal from this site/ }));
    expect(await screen.findByLabelText('ISSN')).toHaveValue('1234-5679');
    expect(screen.getByLabelText('Title')).toHaveValue('Bulletin of Examples');
  });

  it('newJournalIsOfferedUnlessAMatchHoldsTheIssn', async () => {
    const r = result() as unknown as Required<LookupResult>;
    // the default match holds the page's ISSN: no new journal
    server.use(http.get('/api/admin/lookups/3', () => HttpResponse.json(lookup('DONE', { result: r }))));
    const { unmount } = page();
    expect(await screen.findByRole('button', { name: 'Add ★ as feed route to Bulletin of Examples' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /New journal from this site/ })).toBeNull();
    unmount();
    // a match by title and route URL only: the page may be another journal's
    r.matches[0] = { ...r.matches[0], reasons: ['route-url', 'title'] };
    server.use(http.get('/api/admin/lookups/3', () => HttpResponse.json(lookup('DONE', { result: r }))));
    page();
    expect(await screen.findByRole('button', { name: /New journal from this site/ })).toBeInTheDocument();
  });

  it('failedLookupShowsReason', async () => {
    server.use(http.get('/api/admin/lookups/3', () => HttpResponse.json(lookup('FAILED', { reason: 'robots.txt disallows this page' }))));
    page();
    expect(await screen.findByText('robots.txt disallows this page')).toBeInTheDocument();
    expect(screen.queryByText(/looking up/i)).toBeNull();
  });

  it('noEvidenceFeedCanBeAddedAndNotCheckedIsListed', async () => {
    const r = result({ notChecked: ['https://www.example-journal.org/rss'] });
    server.use(http.get('/api/admin/lookups/3', () => HttpResponse.json(lookup('DONE', { result: r }))));
    page();
    expect(await screen.findByRole('button', { name: 'Add https://www.example-journal.org/feed/ as feed route to Bulletin of Examples' })).toBeEnabled();
    expect(screen.queryByRole('button', { name: 'Add https://www.example-journal.org/atom as feed route to Bulletin of Examples' })).toBeNull();
    expect(screen.getByText(/not checked: time limit/i)).toBeInTheDocument();
  });

  it('aPublisherFeedIsNeverOfferedAsARoute', async () => {
    const r = result() as unknown as Required<LookupResult>;
    const pub = 'https://www.example-journal.org/all-journals.rss';
    r.feeds = [{ url: pub, origin: 'page', format: 'RSS 2.0', items: 20, doiShare: 1, abstractShare: 1,
      belongs: { '7': 'YES' }, multiJournal: true, recommended: false }];
    server.use(http.get('/api/admin/lookups/3', () => HttpResponse.json(lookup('DONE', { result: r }))));
    page();
    expect(await screen.findByText(`${pub}: publisher feed`)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /as feed route/ })).toBeNull();
  });

  const publisherResult = () => {
    const r = result() as unknown as Required<LookupResult>;
    r.feeds = [{ url: 'https://www.example-journal.org/all-journals.rss', origin: 'page', format: 'RSS 2.0', items: 20, doiShare: 1,
      abstractShare: 1, belongs: { '7': 'YES' }, multiJournal: true, recommended: false }];
    return r;
  };
  it('lookupOffersAddAsPublisherFeed', async () => {
    server.use(http.get('/api/admin/lookups/3', () => HttpResponse.json(lookup('DONE', { result: publisherResult() }))));
    let body: unknown;
    server.use(http.post('/api/admin/routes', async ({ request }) => {
      body = await request.json();
      return HttpResponse.json({ id: 21 }, { status: 202 });
    }));
    page();
    const user = userEvent.setup();
    const button = await screen.findByRole('button', { name: 'Add as publisher feed' });
    await user.click(button);
    await waitFor(() => expect(body).toEqual({ layer: 'FEED',
      config: { url: 'https://www.example-journal.org/all-journals.rss', scope: 'multi' } }));
    expect(await screen.findByText(/Publisher feed route 21 added/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Add as publisher feed' })).toBeDisabled();
    expect(screen.queryByRole('button', { name: /as feed route/ })).toBeNull();
  });

  it('aPublisherFeedAlreadyHeldShowsWhoHoldsIt', async () => {
    server.use(http.get('/api/admin/lookups/3', () => HttpResponse.json(lookup('DONE', { result: publisherResult() }))));
    server.use(http.post('/api/admin/routes', () => HttpResponse.json({ routeId: 5, sourceId: null, sourceTitle: null }, { status: 409 })));
    page();
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Add as publisher feed' }));
    expect(await screen.findByText(/already a publisher feed \(route 5\)/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Add as publisher feed' })).toBeEnabled();
  });

  it('queuedLookupIsWaitingInTheQueue', async () => {
    server.use(http.get('/api/admin/lookups/3', () => HttpResponse.json(lookup('QUEUED'))));
    page();
    expect(await screen.findByText(/waiting in the queue/i)).toBeInTheDocument();
    expect(screen.queryByText(/looking up/i)).toBeNull();
  });

  it('unknownLookupIsNotFound', async () => {
    server.use(http.get('/api/admin/lookups/3', () => new HttpResponse(null, { status: 404 })));
    page();
    expect(await screen.findByText(/no such lookup/i)).toBeInTheDocument();
  });
});

describe('AdminLookupPage polling', () => {
  beforeEach(() => { vi.useFakeTimers({ shouldAdvanceTime: true }); });
  afterEach(() => { vi.useRealTimers(); });

  it('aLookupStillQueuedAfterThreeMinutesIsWaitingInTheQueue', async () => {
    server.use(http.get('/api/admin/lookups/3', () => HttpResponse.json(lookup('QUEUED'))));
    page();
    expect(await screen.findByText(/waiting in the queue/i)).toBeInTheDocument();
    await act(async () => { await vi.advanceTimersByTimeAsync(GIVE_UP_MS + 2000); });
    expect(await screen.findByText(/still waiting in the queue/i)).toBeInTheDocument();
    expect(screen.queryByText(/still running/i)).toBeNull();
  });

  it('givesUpAfterThreeMinutesAndAnotherLookupPollsAgain', async () => {
    const calls: Record<string, number> = { '3': 0, '4': 0 };
    server.use(http.get('/api/admin/lookups/:id', ({ params }) => {
      calls[String(params.id)]++;
      return HttpResponse.json(lookup('RUNNING', { id: Number(params.id) }));
    }));
    renderApp(<>
      <Link to="/admin/lookups/4">next</Link>
      <Routes><Route path="/admin/lookups/:id" element={<AdminLookupPage />} /></Routes>
    </>, '/admin/lookups/3');
    expect(await screen.findByText(/looking up/i)).toBeInTheDocument();
    await act(async () => { await vi.advanceTimersByTimeAsync(GIVE_UP_MS + 2000); });
    expect(await screen.findByText(/still running, reload later/i)).toBeInTheDocument();
    const after = calls['3'];
    expect(after).toBeGreaterThan(10);
    await act(async () => { await vi.advanceTimersByTimeAsync(5000); });
    expect(calls['3']).toBe(after); // no more polling

    // a new lookup (also "Look up again") has its own clock and polls again
    await userEvent.setup({ advanceTimers: vi.advanceTimersByTime }).click(screen.getByRole('link', { name: 'next' }));
    expect(await screen.findByText(/looking up/i)).toBeInTheDocument();
    expect(screen.queryByText(/still running/i)).toBeNull();
    await act(async () => { await vi.advanceTimersByTimeAsync(3500); });
    expect(calls['4']).toBeGreaterThanOrEqual(3);
  });
});

describe('LookupBox', () => {
  it('startsALookupAndListsRecentOnes', async () => {
    server.use(http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })));
    server.use(http.get('/api/admin/lookups', () => HttpResponse.json([
      { id: 2, url: 'https://old.example.org/', state: 'DONE', created: '2026-12-08T10:00:00Z', bestMatch: 'Old Journal' },
    ])));
    let body: unknown;
    server.use(http.post('/api/admin/lookups', async ({ request }) => { body = await request.json(); return HttpResponse.json({ id: 3 }, { status: 202 }); }));
    server.use(http.get('/api/admin/lookups/3', () => HttpResponse.json(lookup('QUEUED'))));
    renderApp(<Routes>
      <Route path="/admin/journals" element={<AdminJournalsPage />} />
      <Route path="/admin/lookups/:id" element={<AdminLookupPage />} />
    </Routes>, '/admin/journals');
    const user = userEvent.setup();
    // the lookup is the first tab of "Add a journal"
    await user.click(await screen.findByRole('button', { name: 'Add a journal' }));
    expect(await screen.findByRole('link', { name: /old\.example\.org/ })).toHaveAttribute('href', '/admin/lookups/2');
    expect(screen.getByText(/Old Journal/)).toBeInTheDocument();
    await user.type(screen.getByLabelText('Website address'), 'https://www.example-journal.org/');
    await user.click(screen.getByRole('button', { name: 'Look up' }));
    await waitFor(() => expect(body).toEqual({ url: 'https://www.example-journal.org/', force: false }));
    expect(await screen.findByText(/waiting in the queue/i)).toBeInTheDocument();
  });
  it('showsWhyTheAddressIsRefused', async () => {
    server.use(http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })));
    server.use(http.get('/api/admin/lookups', () => HttpResponse.json([])));
    server.use(http.post('/api/admin/lookups', () => HttpResponse.json({ error: 'url does not resolve (nope.example.org)' }, { status: 400 })));
    renderApp(<Routes><Route path="/admin/journals" element={<AdminJournalsPage />} /></Routes>, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Add a journal' }));
    await user.type(await screen.findByLabelText('Website address'), 'https://nope.example.org/');
    await user.click(screen.getByRole('button', { name: 'Look up' }));
    expect(await screen.findByText('url does not resolve (nope.example.org)')).toBeInTheDocument();
  });
});
