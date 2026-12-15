import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import type { AdminSearch } from '../../api';
import { SearchIndexSection } from './SearchIndexSection';
import { renderApp } from '../../test/render';
import { server } from '../../test/server';

const GB = 1024 ** 3;

const status = (over: Partial<AdminSearch> = {}): AdminSearch => ({
  alias: 'garrulus-v1', version: 1,
  live: {
    name: 'garrulus-v1-20261214-101500', docs: 1_234_567, primaryBytes: 3 * GB, totalBytes: 6 * GB,
    created: '2026-12-14T10:15:00Z', cursor: { xid: 812, seq: 4410 }, swappedAt: '2026-12-14T12:00:00Z',
    syncedAt: new Date().toISOString(), lastError: null,
  },
  building: null,
  outbox: { rows: 12, oldestSeconds: 90 },
  failures: [{ workId: 77, index: 'garrulus-v1-20261201-000000', error: 'mapper_parsing_exception', at: '2026-12-14T13:00:00Z' }],
  nodes: [
    { node: 'es-data-1', totalBytes: 1000 * GB, usedBytes: 600 * GB, availBytes: 400 * GB },
    { node: 'es-data-2', totalBytes: 1000 * GB, usedBytes: 500 * GB, availBytes: 500 * GB },
  ],
  esError: null, ...over,
});

describe('SearchIndexSection', () => {
  it('showsTheLiveIndexTheLagTheFailuresAndTheNodeDisks', async () => {
    server.use(http.get('/api/admin/search', () => HttpResponse.json(status())));
    renderApp(<SearchIndexSection />);
    expect(await screen.findByRole('heading', { name: 'Search index' })).toBeInTheDocument();
    expect(await screen.findByText('garrulus-v1-20261214-101500', { selector: 'td' })).toBeInTheDocument();
    expect(screen.getByText('1,234,567')).toBeInTheDocument();
    expect(screen.getByText(/3\.0 GB/)).toBeInTheDocument();
    expect(screen.getByText(/6\.0 GB/)).toBeInTheDocument();
    expect(screen.getByText(/12 rows waiting, the oldest 90 s old/)).toBeInTheDocument();
    expect(screen.getByText('mapper_parsing_exception')).toBeInTheDocument();
    expect(screen.getByText('77')).toBeInTheDocument();
    const rows = screen.getAllByTestId('node-row');
    expect(rows).toHaveLength(2);
    expect(within(rows[0]).getByText('es-data-1')).toBeInTheDocument();
    expect(within(rows[0]).getByText('400.0 GB')).toBeInTheDocument();
    expect(within(rows[0]).getByText('60%')).toBeInTheDocument();
    expect(screen.queryByRole('alert')).toBeNull();
  });

  it('listsAWorkThatTwoIndicesRefusedOnceForEach', async () => {
    const errors = vi.spyOn(console, 'error').mockImplementation(() => {});
    try {
      server.use(http.get('/api/admin/search', () => HttpResponse.json(status({
        failures: [
          { workId: 77, index: 'garrulus-v1-20261201-000000', error: 'refused by the live index', at: '2026-12-14T13:00:00Z' },
          { workId: 77, index: 'garrulus-v1-20261215-080000', error: 'refused by the build', at: '2026-12-14T13:01:00Z' },
        ],
      }))));
      renderApp(<SearchIndexSection />);
      expect(await screen.findByText('refused by the live index')).toBeInTheDocument();
      expect(screen.getByText('refused by the build')).toBeInTheDocument();
      expect(screen.getAllByText('77')).toHaveLength(2);
      // one key per work and index: React finds no two rows with the same key
      expect(errors.mock.calls.map((c) => String(c[0])).filter((m) => m.includes('same key'))).toEqual([]);
    } finally {
      errors.mockRestore();
    }
  });

  it('saysSoWhenElasticsearchCouldNotBeReadAndStillShowsThePostgresParts', async () => {
    server.use(http.get('/api/admin/search', () => HttpResponse.json(status({
      esError: 'Elasticsearch cannot be reached or did not answer', nodes: null,
      live: { ...status().live!, docs: null, primaryBytes: null, totalBytes: null, lastError: 'sync failed' },
    }))));
    renderApp(<SearchIndexSection />);
    expect(await screen.findByRole('alert')).toHaveTextContent('Elasticsearch cannot be reached or did not answer');
    expect(screen.getByText('garrulus-v1-20261214-101500', { selector: 'td' })).toBeInTheDocument();
    expect(screen.getByText('sync failed')).toBeInTheDocument();
    expect(screen.getByText(/12 rows waiting/)).toBeInTheDocument();
    expect(screen.queryByTestId('node-row')).toBeNull();
  });

  it('showsTheProgressOfABuild', async () => {
    server.use(http.get('/api/admin/search', () => HttpResponse.json(status({
      building: { name: 'garrulus-v1-20261215-080000', builtUntilId: 250, maxListedId: 1000, docs: 240, created: '2026-12-15T08:00:00Z' },
    }))));
    renderApp(<SearchIndexSection />);
    expect(await screen.findByText('garrulus-v1-20261215-080000')).toBeInTheDocument();
    expect(screen.getByText(/25%/)).toBeInTheDocument();
  });

  it('rebuildPostsOnlyAfterTheConfirmation', async () => {
    const posts: number[] = [];
    server.use(
      http.get('/api/admin/search', () => HttpResponse.json(status())),
      http.post('/api/admin/search/rebuild', () => { posts.push(1); return HttpResponse.json({ id: 41 }, { status: 202 }); }),
    );
    renderApp(<SearchIndexSection />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Rebuild search index' }));
    // the consequence in plain words, and nothing sent yet
    expect(screen.getByText(/the live one drops to one copy/)).toBeInTheDocument();
    expect(screen.getByText(/search stays up/)).toBeInTheDocument();
    expect(posts).toHaveLength(0);
    await user.click(screen.getByRole('button', { name: 'Keep' }));
    expect(posts).toHaveLength(0);
    await user.click(screen.getByRole('button', { name: 'Rebuild search index' }));
    await user.click(screen.getByRole('button', { name: 'Rebuild' }));
    await waitFor(() => expect(posts).toHaveLength(1));
    expect(await screen.findByText(/Rebuild queued \(task 41\)/)).toBeInTheDocument();
  });
});
