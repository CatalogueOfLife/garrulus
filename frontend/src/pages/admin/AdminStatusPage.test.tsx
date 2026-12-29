import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { AdminStatusPage } from './AdminStatusPage';
import { seconds } from './adminTables';
import { refocus } from '../../test/refocus';
import { renderApp } from '../../test/render';
import { server } from '../../test/server';

describe('AdminStatusPage', () => {
  beforeEach(() => {
    server.use(
      http.get('/api/admin/http', () => HttpResponse.json({ hours: 24, periods: 0, hosts: [], steps: [] })),
      http.get('/api/admin/services', () => HttpResponse.json([])),
      http.get('/api/admin/tasks', () => HttpResponse.json({ total: 0, errors: [], items: [] })),
      http.get('/api/admin/search', () => HttpResponse.json({
        alias: 'garrulus-v1', version: 1, live: null, building: null, outbox: { rows: 0, oldestSeconds: 0 },
        failures: [], nodes: [], esError: null,
      })),
    );
  });
  it('opensOnServicesAndSwitchesTabs', async () => {
    server.use(http.get('/api/admin/status', () => HttpResponse.json({
      tasks: { FIND_NAMES: { QUEUED: 17, DONE: 4 } }, works: { INDEXED: { FULL: 3 } }, sources: { FOLLOWED: 5 },
      apiUsage: [{ service: 'openalex', calls: 12 }], harvestRuns: [], xrReleases: [{ key: 1, alias: 'XR' }],
      backfillRuns: [], finderRollouts: [],
    })));
    renderApp(<AdminStatusPage />, '/admin/status');
    expect(await screen.findByRole('tab', { name: 'Services', selected: true })).toBeInTheDocument();
    expect(await screen.findByText('No services registered yet.')).toBeInTheDocument();
    expect(screen.queryByText('openalex')).toBeNull();
    const user = userEvent.setup();
    await user.click(screen.getByRole('tab', { name: 'Harvest' }));
    expect(await screen.findByText('openalex')).toBeInTheDocument();
    expect(screen.queryByText('No services registered yet.')).toBeNull();
    // the task tables moved to the Tasks page
    expect(screen.queryByText('FIND_NAMES')).toBeNull();
    await user.click(screen.getByRole('tab', { name: 'Index' }));
    expect(await screen.findByRole('heading', { name: 'Works by state and text level' })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'XR releases' })).toBeInTheDocument();
    // the search index section sits above the tables of the Index tab
    expect(screen.getByRole('heading', { name: 'Search index' })).toBeInTheDocument();
  });
  it('asksForTheStatusOnceForAllItsTabsAndAgainOnRefresh', async () => {
    const asked: string[] = [];
    server.use(http.get('/api/admin/status', ({ request }) => {
      asked.push(new URL(request.url).search);
      return HttpResponse.json({ asOf: `2026-12-24T1${asked.length}:30:00Z`, tasks: {}, works: {}, sources: {}, apiUsage: [], harvestRuns: [],
        xrReleases: [], backfillRuns: [], finderRollouts: [] });
    }));
    renderApp(<AdminStatusPage />, '/admin/status?tab=harvest');
    const first = (await screen.findByText(/^As of /)).textContent;
    const user = userEvent.setup();
    for (const name of ['Outbound HTTP', 'Index', 'PDFs', 'Harvest']) await user.click(screen.getByRole('tab', { name }));
    await refocus();
    expect(await screen.findByText(first!)).toBeInTheDocument();
    expect(asked).toEqual(['']);
    await user.click(screen.getByRole('button', { name: 'Refresh' }));
    await waitFor(() => expect(screen.getByText(/^As of /).textContent).not.toBe(first));
    expect(asked).toEqual(['', '?fresh=true']);
  });
  it('showsTheRestWhileTheServerCountsAndThenTheCounts', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    try {
      let asked = 0;
      const rest = { sources: {}, apiUsage: [], harvestRuns: [], xrReleases: [{ key: 1, alias: 'XR26' }], backfillRuns: [], finderRollouts: [] };
      server.use(http.get('/api/admin/status', () => {
        asked++;
        return HttpResponse.json(asked < 3 ? { ...rest, asOf: null, counting: true, tasks: null, works: null, taskFlow: null, pdf: null }
          : { ...rest, asOf: '2026-12-27T12:00:00Z', counting: false, tasks: {}, works: { INDEXED: { FULLTEXT: 34567 } }, taskFlow: {} });
      }));
      renderApp(<AdminStatusPage />, '/admin/status?tab=index');
      expect(await screen.findByText('XR26')).toBeInTheDocument();
      expect(screen.getByText(/^The server is counting/)).toBeInTheDocument();
      expect(screen.queryByText(/^As of /)).toBeNull();
      expect(screen.getByRole('button', { name: 'Refresh' })).toBeDisabled();
      await act(async () => { await vi.advanceTimersByTimeAsync(5_000); });
      await act(async () => { await vi.advanceTimersByTimeAsync(5_000); });
      expect(await screen.findByText('34567')).toBeInTheDocument();
      expect(screen.getByText(/^As of /)).toBeInTheDocument();
      expect(screen.queryByText(/^The server is counting/)).toBeNull();
      expect(screen.getByRole('button', { name: 'Refresh' })).toBeEnabled();
      // counted: back to every five minutes
      await act(async () => { await vi.advanceTimersByTimeAsync(60_000); });
      expect(asked).toBe(3);
    } finally {
      vi.useRealTimers();
    }
  });
  it('statusPageShowsFeedLead', async () => {
    const base = { tasks: {}, works: {}, sources: {}, apiUsage: [], harvestRuns: [], xrReleases: [], backfillRuns: [], finderRollouts: [] };
    server.use(http.get('/api/admin/status', () => HttpResponse.json({
      ...base, feedLead: { day: '2026-12-08', works: 12, medianHours: 5.4, p90Hours: 20.6, onlyFeed: 4 },
    })));
    const view = renderApp(<AdminStatusPage />, '/admin/status?tab=harvest');
    expect(await screen.findByText('Feeds: first for 12 works in 28 days, median 5 h ahead (p90 21 h); 4 only in feeds'))
      .toBeInTheDocument();
    view.unmount();
    server.use(http.get('/api/admin/status', () => HttpResponse.json({ ...base, feedLead: null })));
    renderApp(<AdminStatusPage />, '/admin/status?tab=harvest');
    expect(await screen.findByText('Feeds: no lead measured yet')).toBeInTheDocument();
  });
  it('showsPdfStore', async () => {
    const base = { tasks: {}, works: {}, sources: {}, apiUsage: [], harvestRuns: [], xrReleases: [], backfillRuns: [], finderRollouts: [] };
    server.use(http.get('/api/admin/status', () => HttpResponse.json({
      ...base,
      pdf: {
        stores: [{ store: 'CLOSED', files: 2, bytes: 7500 }, { store: 'OPEN', files: 1, bytes: 1048576 }],
        bytesLast30Days: 1500, usageToday: { PDF: 12, PDF_BACKFILL: 40, PDF_LANDING: 3 },
        hosts: [{ host: 'pdf-host.example', tried: 40, ok: 31, down: 5, forbidden: 6, skipped: 9 }],
      },
    })));
    renderApp(<AdminStatusPage />, '/admin/status?tab=pdf');
    expect(await screen.findByRole('heading', { name: 'PDF store' })).toBeInTheDocument();
    expect(screen.getByText('CLOSED')).toBeInTheDocument();
    expect(screen.getByText('1.0 MB')).toBeInTheDocument();
    expect(screen.getByText('PDF downloads today: 12, backfill 40 (landing pages 3); added in 30 days: 1.5 KB'))
      .toBeInTheDocument();
    expect(screen.getByText('pdf-host.example')).toBeInTheDocument();
    expect(screen.getByText('31')).toBeInTheDocument();
    for (const name of ['down', 'forbidden', 'skipped']) expect(screen.getByRole('columnheader', { name })).toBeInTheDocument();
    expect(screen.getByText(/^Down is the part of tried/)).toBeInTheDocument();
    expect(screen.getByText('9')).toBeInTheDocument();
  });
  it('listsUnmappedLicences', async () => {
    // from their own request: the status answer, which takes seconds, is not asked for them
    server.use(http.get('/api/admin/licences', () => HttpResponse.json([
      { origin: 'CROSSREF', value: 'https://www.elsevier.com/tdm/userlicense/1.0/', seen: 120,
        firstSeen: '2026-12-01T00:00:00Z', lastSeen: '2026-12-02T08:00:00Z', example: '10.1016/j.x.2026.1' }])));
    renderApp(<AdminStatusPage />, '/admin/status?tab=licences');
    expect(await screen.findByRole('heading', { name: 'Unmapped licences' })).toBeInTheDocument();
    expect(await screen.findByText('https://www.elsevier.com/tdm/userlicense/1.0/')).toBeInTheDocument();
    expect(screen.getByText('120')).toBeInTheDocument();
    expect(screen.getByText('10.1016/j.x.2026.1')).toBeInTheDocument();
  });
  it('ignoresALicenceAndListsItAgain', async () => {
    const elsevier = { origin: 'CROSSREF', value: 'https://www.elsevier.com/tdm/userlicense/1.0/', seen: 120,
      firstSeen: '2026-12-01T00:00:00Z', lastSeen: '2026-12-02T08:00:00Z', example: '10.1016/j.x.2026.1' };
    const springer = { ...elsevier, value: 'http://www.springer.com/tdm', seen: 9, ignoredAt: '2026-12-07T00:00:00Z' };
    const patches: unknown[] = [];
    server.use(
      http.get('/api/admin/licences', ({ request }) => HttpResponse.json(
        new URL(request.url).searchParams.get('ignored') === 'true' ? [springer] : patches.length ? [] : [elsevier])),
      http.patch('/api/admin/licences', async ({ request }) => {
        patches.push(await request.json());
        return HttpResponse.json({ ...elsevier, ignoredAt: '2026-12-07T00:00:00Z' });
      }),
    );
    renderApp(<AdminStatusPage />, '/admin/status?tab=licences');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Ignore' }));
    await waitFor(() => expect(patches).toEqual([{ origin: 'CROSSREF', value: elsevier.value, ignored: true }]));
    await waitFor(() => expect(screen.queryByText(elsevier.value)).toBeNull());
    await user.click(screen.getByRole('button', { name: 'Show ignored values' }));
    expect(await screen.findByText('http://www.springer.com/tdm')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'List again' }));
    await waitFor(() => expect(patches).toHaveLength(2));
    expect(patches[1]).toEqual({ origin: 'CROSSREF', value: 'http://www.springer.com/tdm', ignored: false });
  });
  it('showsOutboundHttp', async () => {
    server.use(
      http.get('/api/admin/http', () => HttpResponse.json({
        hours: 24, periods: 144, start: '2026-12-08T12:00:00Z', end: '2026-12-09T12:00:00Z',
        hosts: [{ kind: 'HOST', key: 'www.ebi.ac.uk', calls: 4000, hits: 0, waitMs: 120000, maxWaitMs: 3000, timeMs: 800000,
          retries: 3, ok: 3990, clientErrors: 4, serverErrors: 6, ioErrors: 0, failFast: 0 }],
        steps: [{ kind: 'STEP', key: 'route EUROPEPMC', calls: 200, hits: 50, waitMs: 0, maxWaitMs: 0, timeMs: 40000,
          retries: 0, ok: 0, clientErrors: 0, serverErrors: 0, ioErrors: 0, failFast: 0 }],
      })),
    );
    renderApp(<AdminStatusPage />, '/admin/status?tab=http');
    expect(await screen.findByText('www.ebi.ac.uk')).toBeInTheDocument();
    expect(screen.getByText('4,000')).toBeInTheDocument();
    expect(screen.getByText('route EUROPEPMC')).toBeInTheDocument();
    expect(screen.getByText('25%')).toBeInTheDocument();
  });
  it('showsTheStoppedCount', async () => {
    server.use(
      http.get('/api/admin/status', () => HttpResponse.json({
        tasks: {}, works: {}, sources: {}, apiUsage: [], harvestRuns: [], xrReleases: [], backfillRuns: [],
        finderRollouts: [], taskFlow: {},
      })),
      http.get('/api/admin/http', () => HttpResponse.json({
        hours: 24, periods: 3, start: '2026-12-08T12:00:00Z', end: '2026-12-09T12:00:00Z',
        hosts: [{ kind: 'HOST', key: 'api.crossref.org', calls: 10, hits: 0, waitMs: 0, maxWaitMs: 0, timeMs: 100,
          retries: 0, ok: 10, clientErrors: 0, serverErrors: 0, ioErrors: 0, failFast: 4321 }],
        steps: [],
      })),
    );
    renderApp(<AdminStatusPage />, '/admin/status?tab=http');
    expect(await screen.findByRole('columnheader', { name: 'Stopped' })).toBeInTheDocument();
    expect(await screen.findByText('4,321')).toBeInTheDocument();
  });
  it('namesTheTasksThatHaveRunForOverAnHour', async () => {
    const asked: string[] = [];
    const running = (id: number, type: string, minutes: number, payload: unknown) => ({
      id, type, payload, priority: 'LIVE', state: 'RUNNING', attempts: 1, runAfter: '2026-12-29T03:00:00Z',
      created: '2026-12-29T03:00:00Z', started: new Date(Date.now() - minutes * 60_000).toISOString() });
    server.use(http.get('/api/admin/tasks', ({ request }) => {
      asked.push(new URL(request.url).search);
      return HttpResponse.json({ total: 4, errors: [], items: [running(1, 'FIND_NAMES', 1, { workId: 5 }),
        running(2, 'HARVEST_OAI', 61, { sourceId: 9 }), running(3, 'RESOLVE_CONTENT', 390, { workId: 1562694 }),
        { ...running(4, 'LINK_WORK', 0, {}), started: null }] });
    }));
    renderApp(<AdminStatusPage />, '/admin/status');
    const note = await screen.findByRole('region', { name: 'Tasks running for over an hour' });
    expect(within(note).getByRole('heading', { name: '2 tasks have been running for over an hour' })).toBeInTheDocument();
    // the longest first
    expect(within(note).getAllByRole('row').slice(1).map((r) => within(r).getAllByRole('cell')[0].textContent)).toEqual(['3', '2']);
    expect(within(note).getByText('6.5 h')).toBeInTheDocument();
    expect(within(note).getByRole('link', { name: 'paper 1562694' })).toHaveAttribute('href', '/work/1562694');
    expect(within(note).getByRole('link', { name: 'RESOLVE_CONTENT' })).toHaveAttribute('href',
      '/admin/tasks?tab=list&type=RESOLVE_CONTENT&state=RUNNING');
    expect(asked).toEqual(['?state=RUNNING&limit=500']);
  });
  it('saysNothingWhileNoTaskRunsLong', async () => {
    renderApp(<AdminStatusPage />, '/admin/status');
    expect(await screen.findByText('No services registered yet.')).toBeInTheDocument();
    expect(screen.queryByText(/running for over an hour/)).toBeNull();
  });
  it('formatsSeconds', () => {
    expect(seconds(0.68)).toBe('0.7 s');
    expect(seconds(45)).toBe('45 s');
    expect(seconds(210)).toBe('3.5 min');
    expect(seconds(9000)).toBe('2.5 h');
    expect(seconds(null)).toBe('');
  });
});
