import { screen } from '@testing-library/react';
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
    expect(screen.getByText('17')).toBeInTheDocument();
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
});
