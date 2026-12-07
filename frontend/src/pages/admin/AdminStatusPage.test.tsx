import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { AdminStatusPage } from './AdminStatusPage';
import { renderApp } from '../../test/render';
import { server } from '../../test/server';

describe('AdminStatusPage', () => {
  it('rendersTaskCounts', async () => {
    server.use(http.get('/api/admin/status', () => HttpResponse.json({
      tasks: { FIND_NAMES: { QUEUED: 17, DONE: 4 } }, works: { INDEXED: { FULL: 3 } }, sources: { CORE: 5 },
      apiUsage: [{ service: 'openalex', calls: 12 }], harvestRuns: [], xrReleases: [{ key: 1, alias: 'XR' }],
      backfillRuns: [], finderRollouts: [],
    })));
    renderApp(<AdminStatusPage />, '/admin/status');
    expect(await screen.findByText('FIND_NAMES')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '17' })).toHaveAttribute('href', '/admin/tasks?type=FIND_NAMES&state=QUEUED');
    expect(screen.getByText('openalex')).toBeInTheDocument();
  });
  it('listsUnmappedLicences', async () => {
    server.use(http.get('/api/admin/status', () => HttpResponse.json({
      tasks: {}, works: {}, sources: {}, apiUsage: [], harvestRuns: [], xrReleases: [], backfillRuns: [], finderRollouts: [],
      unmappedLicences: [{ origin: 'CROSSREF', value: 'https://www.elsevier.com/tdm/userlicense/1.0/', seen: 120,
        firstSeen: '2026-12-01T00:00:00Z', lastSeen: '2026-12-02T08:00:00Z', example: '10.1016/j.x.2026.1' }],
    })));
    renderApp(<AdminStatusPage />, '/admin/status');
    expect(await screen.findByRole('heading', { name: 'Unmapped licences' })).toBeInTheDocument();
    expect(screen.getByText('https://www.elsevier.com/tdm/userlicense/1.0/')).toBeInTheDocument();
    expect(screen.getByText('120')).toBeInTheDocument();
    expect(screen.getByText('10.1016/j.x.2026.1')).toBeInTheDocument();
  });
  it('ignoresALicenceAndListsItAgain', async () => {
    const elsevier = { origin: 'CROSSREF', value: 'https://www.elsevier.com/tdm/userlicense/1.0/', seen: 120,
      firstSeen: '2026-12-01T00:00:00Z', lastSeen: '2026-12-02T08:00:00Z', example: '10.1016/j.x.2026.1' };
    const springer = { ...elsevier, value: 'http://www.springer.com/tdm', seen: 9, ignoredAt: '2026-12-07T00:00:00Z' };
    const patches: unknown[] = [];
    server.use(
      http.get('/api/admin/status', () => HttpResponse.json({
        tasks: {}, works: {}, sources: {}, apiUsage: [], harvestRuns: [], xrReleases: [], backfillRuns: [], finderRollouts: [],
        unmappedLicences: [elsevier],
      })),
      http.get('/api/admin/licences', ({ request }) => {
        expect(new URL(request.url).searchParams.get('ignored')).toBe('true');
        return HttpResponse.json([springer]);
      }),
      http.patch('/api/admin/licences', async ({ request }) => {
        patches.push(await request.json());
        return HttpResponse.json({ ...elsevier, ignoredAt: '2026-12-07T00:00:00Z' });
      }),
    );
    renderApp(<AdminStatusPage />, '/admin/status');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Ignore' }));
    await waitFor(() => expect(patches).toEqual([{ origin: 'CROSSREF', value: elsevier.value, ignored: true }]));
    await user.click(screen.getByRole('button', { name: 'Show ignored values' }));
    expect(await screen.findByText('http://www.springer.com/tdm')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'List again' }));
    await waitFor(() => expect(patches).toHaveLength(2));
    expect(patches[1]).toEqual({ origin: 'CROSSREF', value: 'http://www.springer.com/tdm', ignored: false });
  });
});
