import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import type { ServiceStatus } from '../../api';
import { ServicesSection } from './ServicesSection';
import { renderApp } from '../../test/render';
import { server } from '../../test/server';

const iso = (msAgo: number) => new Date(Date.now() - msAgo).toISOString();

const row = (over: Partial<ServiceStatus>): ServiceStatus => ({
  id: 'x', name: 'X', url: 'https://x.example', state: 'UP', since: null, lastOkAt: null, lastFailureAt: null,
  lastError: null, nextTry: null, holdSeconds: 600, testRequestedAt: null, testedAt: null, testResult: null,
  inRegister: true, ...over,
});

describe('ServicesSection', () => {
  it('keepsTheServersOrderDownFirstWithTheirNextTry', async () => {
    server.use(http.get('/api/admin/services', () => HttpResponse.json([
      row({ id: 'europepmc', name: 'Europe PMC', state: 'DOWN', since: iso(12 * 60_000 + 5000), lastOkAt: iso(13 * 60_000),
        nextTry: new Date(Date.now() + 5 * 60_000).toISOString(), lastError: 'HTTP 503 after 3 retries: fake' }),
      row({ id: 'crossref', name: 'Crossref', state: 'UP', since: iso(3_600_000), lastOkAt: iso(60_000) }),
    ])));
    renderApp(<ServicesSection />);
    expect(await screen.findByRole('heading', { name: 'Services' })).toBeInTheDocument();
    for (const h of ['Service', 'State', 'Since', 'Last OK', 'Next try', 'Last error']) {
      expect(await screen.findByRole('columnheader', { name: h })).toBeInTheDocument();
    }
    const rows = await screen.findAllByTestId('service-row');
    expect(rows).toHaveLength(2);
    expect(within(rows[0]).getByText('Europe PMC')).toBeInTheDocument();
    expect(within(rows[0]).getByText('Down')).toBeInTheDocument();
    expect(within(rows[0]).getByText(/\(12m\)/)).toBeInTheDocument();
    expect(within(rows[0]).getByText('HTTP 503 after 3 retries: fake')).toBeInTheDocument();
    expect(within(rows[0]).getByTestId('next-try')).not.toBeEmptyDOMElement();
    expect(within(rows[1]).getByText('Crossref')).toBeInTheDocument();
    expect(within(rows[1]).getByText('Up')).toBeInTheDocument();
  });

  it('testNowPostsAndShowsWaitingForTheIndexerUntilTestedAtChanges', async () => {
    let state = row({ id: 'crossref', name: 'Crossref', testedAt: '2026-12-10T10:00:00Z', testResult: 'up, HTTP 200 in 100 ms' });
    const posts: string[] = [];
    server.use(
      http.get('/api/admin/services', () => HttpResponse.json([state])),
      http.post('/api/admin/services/:id/test', ({ params }) => {
        posts.push(String(params.id));
        state = { ...state, testRequestedAt: new Date().toISOString() };
        return HttpResponse.json({ id: 'crossref' }, { status: 202 });
      }),
    );
    renderApp(<ServicesSection fastPollMs={100} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Test now' }));
    await waitFor(() => expect(posts).toEqual(['crossref']));
    expect(await screen.findByText(/^Waiting for the indexer…/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Test now' })).toBeDisabled();
    state = { ...state, testRequestedAt: null, testedAt: new Date().toISOString(), testResult: 'up, HTTP 200 in 312 ms' };
    await waitFor(() => expect(screen.queryByText(/^Waiting for the indexer…/)).not.toBeInTheDocument());
    expect(screen.getByRole('button', { name: 'Test now' })).toBeEnabled();
    expect(screen.getByText(/up, HTTP 200 in 312 ms/)).toBeInTheDocument();
  });

  it('theWaitingTextShowsWhenTheTestWasRequested', async () => {
    const requested = new Date();
    requested.setHours(6, 12, 0, 0);
    server.use(http.get('/api/admin/services', () => HttpResponse.json([
      row({ id: 'crossref', name: 'Crossref', testRequestedAt: requested.toISOString() }),
    ])));
    renderApp(<ServicesSection />);
    expect(await screen.findByText('Waiting for the indexer… (requested 06:12)')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Test now' })).toBeDisabled();
  });

  it('aStaleErrorOnARowThatIsNotDownShowsWhenItHappened', async () => {
    const failed = new Date();
    failed.setHours(7, 41, 0, 0);
    server.use(http.get('/api/admin/services', () => HttpResponse.json([
      row({ id: 'europepmc', name: 'Europe PMC', state: 'DOWN', since: iso(60_000), lastFailureAt: iso(60_000),
        nextTry: new Date(Date.now() + 5 * 60_000).toISOString(), lastError: 'HTTP 503 now' }),
      row({ id: 'crossref', name: 'Crossref', state: 'UP', since: iso(60_000), lastFailureAt: failed.toISOString(),
        lastError: 'HTTP 502 after 2 retries: old' }),
    ])));
    renderApp(<ServicesSection />);
    const rows = await screen.findAllByTestId('service-row');
    const down = rows.find((r) => within(r).queryByText('Europe PMC'))!;
    expect(within(down).getByText('HTTP 503 now')).toBeInTheDocument();
    expect(within(down).queryByTestId('last-failure-at')).not.toBeInTheDocument();
    const up = rows.find((r) => within(r).queryByText('Crossref'))!;
    expect(within(up).getByTestId('last-failure-at')).toHaveTextContent('last failure 07:41:');
    expect(within(up).getByText(/HTTP 502 after 2 retries: old/)).toBeInTheDocument();
  });

  it('aServiceNoLongerConfiguredIsGreyedAndHasNoButton', async () => {
    server.use(http.get('/api/admin/services', () => HttpResponse.json([
      row({ id: 'old', name: 'Old service', inRegister: false }),
      row({ id: 'crossref', name: 'Crossref' }),
    ])));
    renderApp(<ServicesSection />);
    const rows = await screen.findAllByTestId('service-row');
    const old = rows.find((r) => within(r).queryByText('Old service'))!;
    expect(within(old).queryByRole('button', { name: 'Test now' })).not.toBeInTheDocument();
    expect(old).toHaveAttribute('data-greyed', 'true');
    const live = rows.find((r) => within(r).queryByText('Crossref'))!;
    expect(within(live).getByRole('button', { name: 'Test now' })).toBeInTheDocument();
  });

  it('showsTheLastTestResultUnderTheRow', async () => {
    server.use(http.get('/api/admin/services', () => HttpResponse.json([
      row({ id: 'grobid', name: 'GROBID (local)', testedAt: '2026-12-10T07:40:00Z', testResult: 'up, HTTP 200 in 312 ms' }),
    ])));
    renderApp(<ServicesSection />);
    const result = await screen.findByTestId('test-result');
    expect(result).toHaveTextContent(/last test .*: up, HTTP 200 in 312 ms/);
  });

  it('unknownServicesReadNotUsedYet', async () => {
    server.use(http.get('/api/admin/services', () => HttpResponse.json([
      row({ id: 'datacite', name: 'DataCite', state: 'UNKNOWN' }),
    ])));
    renderApp(<ServicesSection />);
    expect(await screen.findByText('not used yet')).toBeInTheDocument();
    expect(screen.queryByText('Up')).not.toBeInTheDocument();
    expect(screen.queryByText('Down')).not.toBeInTheDocument();
  });

  it('aRefusedTestReturnsTheButtonAndShowsAnAlert', async () => {
    server.use(
      http.get('/api/admin/services', () => HttpResponse.json([row({ id: 'crossref', name: 'Crossref' })])),
      http.post('/api/admin/services/:id/test', () => new HttpResponse(null, { status: 404 })),
    );
    renderApp(<ServicesSection />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Test now' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Request failed (404)');
    expect(screen.queryByText(/^Waiting for the indexer…/)).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Test now' })).toBeEnabled();
  });

  it('pollsSlowAgainOnceTheTestIsDone', async () => {
    let state = row({ id: 'crossref', name: 'Crossref' });
    let gets = 0;
    server.use(
      http.get('/api/admin/services', () => { gets += 1; return HttpResponse.json([state]); }),
      http.post('/api/admin/services/:id/test', () => {
        state = { ...state, testRequestedAt: new Date().toISOString() };
        return HttpResponse.json({ id: 'crossref' }, { status: 202 });
      }),
    );
    renderApp(<ServicesSection fastPollMs={40} slowPollMs={100_000} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Test now' }));
    await screen.findByText(/^Waiting for the indexer…/);
    const during = gets;
    await waitFor(() => expect(gets).toBeGreaterThan(during + 1)); // fast polling while pending
    state = { ...state, testRequestedAt: null, testedAt: new Date().toISOString(), testResult: 'up, HTTP 200 in 1 ms' };
    await waitFor(() => expect(screen.queryByText(/^Waiting for the indexer…/)).not.toBeInTheDocument());
    await new Promise((r) => setTimeout(r, 50)); // let a last fast tick settle
    const settled = gets;
    await new Promise((r) => setTimeout(r, 300));
    expect(gets).toBe(settled); // back to the slow interval: no more requests
  });
});
