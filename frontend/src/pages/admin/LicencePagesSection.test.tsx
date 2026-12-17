import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import type { LicencePage, LicencePageRead } from '../../api';
import { LicencePagesSection } from './LicencePagesSection';
import { wordDiff } from './LicencePageDialog';
import { AdminStatusPage } from './AdminStatusPage';
import { renderApp } from '../../test/render';
import { server } from '../../test/server';

const page = (over: Partial<LicencePage>): LicencePage => ({
  pageKey: 'resar.elpub.ru/jour/about/editorialpolicies', code: 'cc-by', state: 'ACTIVE',
  readUrl: 'https://resar.elpub.ru/jour/about/editorialPolicies#openAccessPolicy', policyText: 'Open access under CC BY.',
  policyHash: 'h1', confirmedBy: 'licence-pages.tsv', confirmedAt: '2026-12-08T10:00:00Z', created: '2026-12-08T10:00:00Z',
  lastCheckAt: '2027-01-01T04:00:00Z', lastCheckOutcome: 'SAME', ...over,
});

const read = (over: Partial<LicencePageRead>): LicencePageRead => ({
  id: 5, url: 'https://kamniro.elpub.ru/jour/about/editorialPolicies#openAccessPolicy', state: 'QUEUED',
  created: '2027-01-02T10:00:00Z', ...over,
});

describe('LicencePagesSection', () => {
  it('listsThePagesWithTheirState', async () => {
    server.use(http.get('/api/admin/licence-pages', () => HttpResponse.json([
      page({}),
      page({ pageKey: 'kamniro.elpub.ru/jour/about/editorialpolicies', code: 'boai', state: 'SUSPENDED',
        lastCheckOutcome: 'CHANGED', lastCheckText: 'Open access under BOAI, changed.' }),
    ])));
    renderApp(<LicencePagesSection />);
    expect(await screen.findByRole('heading', { name: 'Licence pages' })).toBeInTheDocument();
    const rows = await screen.findAllByTestId('licence-page-row');
    expect(rows).toHaveLength(2);
    expect(within(rows[0]).getByText('resar.elpub.ru/jour/about/editorialpolicies')).toBeInTheDocument();
    expect(within(rows[0]).getByText('active')).toBeInTheDocument();
    expect(within(rows[0]).queryByRole('button', { name: 'Review' })).not.toBeInTheDocument();
    expect(within(rows[1]).getByText('SUSPENDED')).toBeInTheDocument();
    expect(within(rows[1]).getByText(/changed/)).toBeInTheDocument();
    expect(within(rows[1]).getByRole('button', { name: 'Review' })).toBeInTheDocument();
  });

  it('mapOnAnUnmappedUrlOpensTheDialogWithTheUrl', async () => {
    const url = 'https://kamniro.elpub.ru/jour/about/editorialPolicies#openAccessPolicy';
    server.use(http.get('/api/admin/status', () => HttpResponse.json({
      tasks: {}, works: {}, sources: {}, apiUsage: [], harvestRuns: [], xrReleases: [], backfillRuns: [],
      finderRollouts: [], unmappedLicences: [
        { origin: 'CROSSREF', value: url, seen: 3, firstSeen: '2026-12-01T00:00:00Z', lastSeen: '2026-12-10T00:00:00Z' },
        { origin: 'OAI', value: 'Copyright the authors', seen: 1, firstSeen: '2026-12-01T00:00:00Z', lastSeen: '2026-12-10T00:00:00Z' },
      ],
    })));
    renderApp(<AdminStatusPage />, '/admin/status?tab=licences');
    const user = userEvent.setup();
    const maps = await screen.findAllByRole('button', { name: 'Map' });
    expect(maps).toHaveLength(1); // only the URL
    await user.click(maps[0]);
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByLabelText('Page (as deposited)')).toHaveValue(url);
    expect(within(dialog).getByLabelText('Read from')).toHaveValue(url);
  });

  it('savesOnlyAfterAFinishedRead', async () => {
    let state: LicencePageRead = read({});
    const saved: unknown[] = [];
    server.use(
      http.post('/api/admin/licence-pages/reads', () => HttpResponse.json({ id: 5 }, { status: 202 })),
      http.get('/api/admin/licence-pages/reads/5', () => HttpResponse.json(state)),
      http.put('/api/admin/licence-pages', async ({ request }) => {
        saved.push(await request.json());
        return HttpResponse.json(page({}));
      }),
    );
    renderApp(<LicencePagesSection pollMs={50} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Map a page' }));
    const dialog = await screen.findByRole('dialog');
    await user.type(within(dialog).getByLabelText('Page (as deposited)'), read({}).url);
    await user.click(within(dialog).getByRole('button', { name: 'Read' }));
    expect(await within(dialog).findByText(/Waiting for the indexer/)).toBeInTheDocument();
    expect(within(dialog).getByRole('button', { name: 'Save' })).toBeDisabled();
    state = read({ state: 'DONE', finalUrl: 'https://kamniro.elpub.ru/jour/about/editorialPolicies',
      policyText: 'Политика свободного доступа: BOAI', policyHash: 'h9' });
    expect(await within(dialog).findByText('Политика свободного доступа: BOAI')).toBeInTheDocument();
    expect(within(dialog).getByText('kamniro.elpub.ru/jour/about/editorialpolicies')).toBeInTheDocument();
    await user.selectOptions(within(dialog).getByLabelText('Code'), 'boai');
    const save = within(dialog).getByRole('button', { name: 'Save' });
    await waitFor(() => expect(save).toBeEnabled());
    await user.click(save);
    await waitFor(() => expect(saved).toEqual([
      { page: 'kamniro.elpub.ru/jour/about/editorialpolicies', code: 'boai', readId: 5, note: null },
    ]));
  });

  it('reviewConfirmsThePage', async () => {
    const confirmed: unknown[] = [];
    server.use(
      http.get('/api/admin/licence-pages', () => HttpResponse.json([page({ state: 'SUSPENDED',
        lastCheckOutcome: 'CHANGED', policyText: 'Open access under CC BY.', lastCheckText: 'Open access under CC BY-NC.' })])),
      http.post('/api/admin/licence-pages/confirm', async ({ request }) => {
        confirmed.push(await request.json());
        return HttpResponse.json(page({}));
      }),
    );
    renderApp(<LicencePagesSection />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Review' }));
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('BY.', { selector: 'del' })).toBeInTheDocument();
    expect(within(dialog).getByText('BY-NC.', { selector: 'ins' })).toBeInTheDocument();
    await user.click(within(dialog).getByRole('button', { name: 'Confirm' }));
    await waitFor(() => expect(confirmed).toEqual([{ page: 'resar.elpub.ru/jour/about/editorialpolicies' }]));
  });

  it('wordDiffMarksAChangedWord', () => {
    expect(wordDiff('free to read and reuse', 'free to read only')).toEqual([
      { word: 'free', kind: 'same' }, { word: 'to', kind: 'same' }, { word: 'read', kind: 'same' },
      { word: 'and', kind: 'removed' }, { word: 'reuse', kind: 'removed' }, { word: 'only', kind: 'added' },
    ]);
  });
});
