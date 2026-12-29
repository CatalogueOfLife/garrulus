import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { Link } from 'react-router-dom';
import { AdminJournalsPage } from './AdminJournalsPage';
import { renderApp } from '../../test/render';
import { server } from '../../test/server';

const item = (id: number, title: string, over = {}) => ({
  id, title, tier: 'CANDIDATE', active: false, issns: [], origin: 'DOAJ', country: 'BR', candidateScore: 0.5,
  publicationStatus: 'ACTIVE', dormant: false, revival: false, signalOrigins: ['DOAJ'], routes: { OAI: 1 }, registrations: 0,
  sample: { sampledAt: '2026-11-01T00:00:00Z', articles: 10, withAbstract: 9, namesPerArticle: 4.2, actShare: 0.1, taxgroups: { Insects: 7 } },
  ...over,
});

describe('AdminJournalsPage', () => {
  const quietDetail = (id: number) => ({ source: { id, title: 'Zoo', tier: 'FOLLOWED', active: true, issns: [], origin: 'DOAJ',
    publicationStatus: 'ACTIVE', dormant: false, revival: false, signalOrigins: [], routes: {}, registrations: 0 }, signals: [], samples: [],
    routes: [], registrations: [], disciplines: [], disciplineSetBy: 'DERIVED' });
  // defaults, so a test that does not care about them prints no unhandled-request warning (a test's own handlers win)
  beforeEach(() => {
    server.use(
      http.get('/api/admin/lookups', () => HttpResponse.json([])),
      http.get('/api/admin/sources/:id', ({ params }) => HttpResponse.json(quietDetail(Number(params.id)))),
      http.get('/api/admin/sources/duplicates', () => HttpResponse.json([])),
    );
  });
  it('listsCandidatesByScore', async () => {
    const seen: URLSearchParams[] = [];
    server.use(http.get('/api/admin/sources', ({ request }) => {
      seen.push(new URL(request.url).searchParams);
      return HttpResponse.json({ total: 2, items: [item(1, 'Revista A', { candidateScore: 0.9, proposal: 'FOLLOW' }), item(2, 'Revista B', { dormant: true })] });
    }));
    renderApp(<AdminJournalsPage />, '/admin/journals');
    expect(await screen.findByRole('link', { name: 'Revista A' })).toHaveAttribute('href', '/admin/journals/1');
    expect(seen[0].get('tier')).toBe('CANDIDATE');
    expect(seen[0].get('sort')).toBe('score');
    expect(screen.getByText('follow proposal')).toBeInTheDocument();
    expect(screen.getByText('dormant', { selector: 'span' })).toBeInTheDocument();
    expect(screen.getAllByText(/4\.20 names\/article/)).toHaveLength(2);
    expect(screen.getAllByText('OAI:1')).toHaveLength(2);
  });
  it('filtersByTierProposal', async () => {
    const seen: URLSearchParams[] = [];
    server.use(http.get('/api/admin/sources', ({ request }) => {
      seen.push(new URL(request.url).searchParams);
      return HttpResponse.json({ total: 0, items: [] });
    }));
    renderApp(<AdminJournalsPage />, '/admin/journals');
    await waitFor(() => expect(seen).toHaveLength(1));
    const user = userEvent.setup();
    await user.selectOptions(screen.getByLabelText('Proposal'), 'Exclude');
    await waitFor(() => expect(seen.at(-1)?.get('proposal')).toBe('EXCLUDE'));
    await user.selectOptions(screen.getByLabelText('Proposal'), 'Any proposal');
    await waitFor(() => expect(seen.at(-1)?.get('proposal')).toBe('true'));
    await user.selectOptions(screen.getByLabelText('Proposal'), 'Follow');
    await waitFor(() => expect(seen.at(-1)?.get('proposal')).toBe('FOLLOW'));
    expect(seen.at(-1)?.get('tier')).toBe('CANDIDATE');
  });
  it('filtersByUnfollowProposal', async () => {
    const seen: URLSearchParams[] = [];
    server.use(http.get('/api/admin/sources', ({ request }) => {
      seen.push(new URL(request.url).searchParams);
      return HttpResponse.json({ total: 1, items: [item(1, 'Zoo', { tier: 'FOLLOWED', proposal: 'UNFOLLOW', level: 'NONE' })] });
    }));
    renderApp(<AdminJournalsPage />, '/admin/journals');
    await waitFor(() => expect(seen).toHaveLength(1));
    await userEvent.setup().selectOptions(screen.getByLabelText('Proposal'), 'Stop following');
    await waitFor(() => expect(seen.at(-1)?.get('proposal')).toBe('UNFOLLOW'));
    // a followed journal's proposal lists the followed tier
    expect(seen.at(-1)?.get('tier')).toBe('FOLLOWED');
    expect(await screen.findByText('stop following proposal')).toBeInTheDocument();
  });
  it('filtersByCeaseProposalInAnyTier', async () => {
    const seen: URLSearchParams[] = [];
    server.use(http.get('/api/admin/sources', ({ request }) => {
      seen.push(new URL(request.url).searchParams);
      return HttpResponse.json({ total: 1, items: [item(1, 'Old series', { tier: 'FOLLOWED', proposal: 'CEASE' })] });
    }));
    renderApp(<AdminJournalsPage />, '/admin/journals');
    await waitFor(() => expect(seen).toHaveLength(1));
    expect(seen[0].get('tier')).toBe('CANDIDATE');
    await userEvent.setup().selectOptions(screen.getByLabelText('Proposal'), 'Cease');
    await waitFor(() => expect(seen.at(-1)?.get('proposal')).toBe('CEASE'));
    // the proposal is made for an ACTIVE journal of any tier: no tier filter is sent
    expect(seen.at(-1)?.get('tier')).toBeNull();
    expect(await screen.findByText('cease proposal')).toBeInTheDocument();
  });
  it('filtersByLevel', async () => {
    const seen: URLSearchParams[] = [];
    server.use(http.get('/api/admin/sources', ({ request }) => {
      seen.push(new URL(request.url).searchParams);
      return HttpResponse.json({ total: 0, items: [] });
    }));
    renderApp(<AdminJournalsPage />, '/admin/journals?tier=FOLLOWED');
    await waitFor(() => expect(seen).toHaveLength(1));
    expect(seen[0].has('level')).toBe(false);
    const user = userEvent.setup();
    await user.selectOptions(screen.getByLabelText('Level'), 'Species');
    await waitFor(() => expect(seen.at(-1)?.get('level')).toBe('SPECIES'));
    await user.selectOptions(screen.getByLabelText('Level'), 'Not measured');
    await waitFor(() => expect(seen.at(-1)?.get('level')).toBe('UNMEASURED'));
    expect(seen.at(-1)?.get('tier')).toBe('FOLLOWED');
  });
  it('filtersByMinimumScore', async () => {
    const seen: URLSearchParams[] = [];
    const posted: unknown[] = [];
    server.use(
      http.get('/api/admin/sources', ({ request }) => {
        seen.push(new URL(request.url).searchParams);
        return HttpResponse.json({ total: 120, items: [item(1, 'Revista A')] });
      }),
      http.post('/api/admin/sources/bulk-tier', async ({ request }) => {
        posted.push(await request.json());
        return HttpResponse.json({ changed: 120, unchanged: 0, failed: [] });
      }),
    );
    renderApp(<AdminJournalsPage />, '/admin/journals?offset=50');
    await waitFor(() => expect(seen).toHaveLength(1));
    expect(seen[0].has('minScore')).toBe(false);
    const user = userEvent.setup();
    const field = screen.getByLabelText('Minimum score');
    // a comma is a decimal point, letters are not taken; back to the first page, the other filters stay
    await user.type(field, 'x0,15{Enter}');
    await waitFor(() => expect(seen.at(-1)?.get('minScore')).toBe('0.15'));
    expect(field).toHaveValue('0.15');
    expect(seen.at(-1)?.get('offset')).toBe('0');
    expect(seen.at(-1)?.get('tier')).toBe('CANDIDATE');
    // the actions on "all journals of this filter" carry it
    await user.click(await screen.findByRole('button', { name: 'Exclude' }));
    await user.click(screen.getByRole('button', { name: 'Set all 120 to Excluded' }));
    await waitFor(() => expect(posted[0]).toEqual({
      filter: { tier: 'CANDIDATE', publicationStatus: 'ACTIVE', minScore: '0.15' }, tier: 'EXCLUDED', expected: 120 }));
    // more than 1 is 1, and what is no number is no filter: the field always shows what is filtered
    await user.clear(field);
    await user.type(field, '15{Enter}');
    await waitFor(() => expect(seen.at(-1)?.get('minScore')).toBe('1'));
    expect(field).toHaveValue('1');
    await user.clear(field);
    await user.type(field, '.{Enter}');
    await waitFor(() => expect(seen.at(-1)?.has('minScore')).toBe(false));
    expect(field).toHaveValue('');
    await user.type(field, '0');
    await user.tab(); // 0: every journal that has a score
    await waitFor(() => expect(seen.at(-1)?.get('minScore')).toBe('0'));
  });
  it('ignoresAMinimumScoreInTheAddressThatIsNoNumber', async () => {
    const seen: URLSearchParams[] = [];
    server.use(http.get('/api/admin/sources', ({ request }) => {
      seen.push(new URL(request.url).searchParams);
      return HttpResponse.json({ total: 0, items: [] });
    }));
    renderApp(<AdminJournalsPage />, '/admin/journals?minScore=high');
    await waitFor(() => expect(seen).toHaveLength(1));
    expect(seen[0].has('minScore')).toBe(false);
    expect(screen.getByLabelText('Minimum score')).toHaveValue('');
  });
  it('showsTheSampleTitles', async () => {
    server.use(http.get('/api/admin/sources', () => HttpResponse.json({ total: 1, items: [item(1, 'Revista A', {
      proposal: 'FOLLOW',
      sample: { sampledAt: '2026-11-01T00:00:00Z', articles: 10, withAbstract: 9, namesPerArticle: 4.2, speciesPerArticle: 1.5, actShare: 0.1, taxgroups: {},
        titles: [{ title: 'A new species of Aus', names: 3, act: true }, { title: 'Editorial', names: 0, act: false }] },
    })] })));
    renderApp(<AdminJournalsPage />, '/admin/journals');
    expect(await screen.findByText('follow proposal')).toBeInTheDocument();
    // the sample's figures: species-level names (SPECIES) and names of any rank (BROAD)
    expect(screen.getByText(/1\.5 species\/article · 4\.20 names\/article · acts 10%/)).toBeInTheDocument();
    expect(screen.queryByText('A new species of Aus')).toBeNull();
    await userEvent.setup().click(screen.getByRole('button', { name: '2 titles' }));
    const item1 = screen.getByText('A new species of Aus').closest('li')!;
    expect(item1).toHaveTextContent('3 names · act');
    expect(screen.getByText('Editorial').closest('li')).toHaveTextContent('0 names');
  });
  it('followsTickedRows', async () => {
    const patched: { id: string; body: unknown }[] = [];
    server.use(
      http.get('/api/admin/sources', () => HttpResponse.json({ total: 3, items: [item(1, 'Revista A'), item(2, 'Revista B'), item(3, 'Revista C')] })),
      http.patch('/api/admin/sources/:id', async ({ params, request }) => {
        patched.push({ id: String(params.id), body: await request.json() });
        return params.id === '3' ? HttpResponse.json({ error: 'nope' }, { status: 400 }) : HttpResponse.json(item(Number(params.id), 'x'));
      }),
    );
    renderApp(<AdminJournalsPage />, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByLabelText('Select Revista A'));
    await user.click(screen.getByLabelText('Select Revista B'));
    expect(screen.getByText('2 selected')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Follow' }));
    expect(patched).toHaveLength(0); // asks first
    await user.click(screen.getByRole('button', { name: 'Set to Followed' }));
    expect(await screen.findByText('2 journals set to Followed.')).toBeInTheDocument();
    expect(patched).toEqual([{ id: '1', body: { tier: 'FOLLOWED' } }, { id: '2', body: { tier: 'FOLLOWED' } }]);
    expect(screen.queryByText('2 selected')).toBeNull();
    // all on the page, one fails
    await user.click(screen.getByLabelText('Select all on this page'));
    expect(screen.getByText('3 selected')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Exclude' }));
    await user.click(screen.getByRole('button', { name: 'Set to Excluded' }));
    expect(await screen.findByText(/2 set to Excluded; 1 failed: Revista C/)).toBeInTheDocument();
    // a selection does not survive a change of filter
    await user.click(screen.getByLabelText('Select Revista A'));
    expect(screen.getByText('1 selected')).toBeInTheDocument();
    await user.selectOptions(screen.getByLabelText('Origin'), 'PLAZI');
    await waitFor(() => expect(screen.queryByText('1 selected')).toBeNull());
  });
  it('setsTheTierOfEveryJournalOfTheFilter', async () => {
    const posted: unknown[] = [];
    let stale = false;
    server.use(
      http.get('/api/admin/sources', () => HttpResponse.json({ total: 1200, items: [item(1, 'Revista A', { proposal: 'FOLLOW' })] })),
      http.post('/api/admin/sources/bulk-tier', async ({ request }) => {
        posted.push(await request.json());
        return !stale
          ? HttpResponse.json({ changed: 1199, unchanged: 0, failed: [{ id: 7, title: 'Revista G', error: 'no source 7' }] })
          : HttpResponse.json({ total: 1201 }, { status: 409 });
      }),
    );
    renderApp(<AdminJournalsPage />, '/admin/journals?proposal=FOLLOW');
    const user = userEvent.setup();
    expect(await screen.findByText('All 1200 journals of this filter:')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Make candidate' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Exclude' })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Follow' }));
    expect(posted).toHaveLength(0); // asks first, naming the number
    await user.click(screen.getByRole('button', { name: 'Set all 1200 to Followed' }));
    expect(await screen.findByText(/1199 journals set to Followed; 1 failed: Revista G: no source 7/)).toBeInTheDocument();
    // "all matching" is exactly the filter shown, the Active default included
    expect(posted[0]).toEqual({ filter: { tier: 'CANDIDATE', proposal: 'FOLLOW', publicationStatus: 'ACTIVE' }, tier: 'FOLLOWED', expected: 1200 });
    // the filter changed meanwhile: nothing is changed and the admin is told
    stale = true;
    await user.click(screen.getByRole('button', { name: 'Follow' }));
    await user.click(screen.getByRole('button', { name: 'Set all 1200 to Followed' }));
    expect(await screen.findByText(/Nothing changed: the filter now holds 1201 journals/)).toBeInTheDocument();
    // ticking rows hides it: the bulk action is then the ticked rows'
    await user.click(screen.getByLabelText('Select Revista A'));
    expect(screen.queryByText(/of this filter:/)).toBeNull();
  });
  describe('status default', () => {
    const watch = () => {
      const seen: URLSearchParams[] = [];
      server.use(http.get('/api/admin/sources', ({ request }) => {
        seen.push(new URL(request.url).searchParams);
        return HttpResponse.json({ total: 0, items: [] });
      }));
      return seen;
    };
    it('hidesCeasedJournalsByDefault', async () => {
      const seen = watch();
      renderApp(<AdminJournalsPage />, '/admin/journals');
      await waitFor(() => expect(seen).toHaveLength(1));
      expect(seen[0].get('publicationStatus')).toBe('ACTIVE');
      expect(screen.getByLabelText('Status')).toHaveValue('ACTIVE');
      expect(within(screen.getByLabelText('Status')).getByRole('option', { name: 'Active' })).toBeInTheDocument();
    });
    it('anyShowsEveryStatus', async () => {
      const seen = watch();
      renderApp(<AdminJournalsPage />, '/admin/journals');
      await waitFor(() => expect(seen).toHaveLength(1));
      await userEvent.setup().selectOptions(screen.getByLabelText('Status'), 'Any');
      await waitFor(() => expect(seen).toHaveLength(2));
      expect(seen[1].has('publicationStatus')).toBe(false);
      expect(screen.getByTestId('location')).toHaveTextContent('status=any');
      expect(screen.getByLabelText('Status')).toHaveValue('any');
    });
    it('statusAnyInTheAddressSendsNoStatus', async () => {
      const seen = watch();
      renderApp(<AdminJournalsPage />, '/admin/journals?status=any');
      await waitFor(() => expect(seen).toHaveLength(1));
      expect(seen[0].has('publicationStatus')).toBe(false);
    });
    it('anExplicitStatusIsKept', async () => {
      const seen = watch();
      renderApp(<AdminJournalsPage />, '/admin/journals?status=CEASED');
      await waitFor(() => expect(seen).toHaveLength(1));
      expect(seen[0].get('publicationStatus')).toBe('CEASED');
    });
    it.each([
      ['a search', '?q=zoo'], ['the revival filter', '?revival=1'], ['a collection', '?collection=zobodat'],
    ])('doesNotApplyWith%s', async (_n, query) => {
      const seen = watch();
      renderApp(<AdminJournalsPage />, `/admin/journals${query}`);
      await waitFor(() => expect(seen).toHaveLength(1));
      expect(seen[0].has('publicationStatus')).toBe(false);
      expect(screen.getByLabelText('Status')).toHaveValue('any');
    });
  });
  describe('collections', () => {
    const curated = [
      { slug: 'zobodat', kind: 'CURATED', title: 'ZOBODAT', journals: 3, titleSetByAdmin: false },
      { slug: 'zoo-mags', kind: 'CURATED', title: 'Zoo magazines', journals: 1, titleSetByAdmin: false },
    ];
    beforeEach(() => {
      server.use(http.get('/api/admin/collections', ({ request }) => {
        const kind = new URL(request.url).searchParams.get('kind');
        return HttpResponse.json(kind === 'CURATED' ? curated : [...curated, { slug: 'springer-com', kind: 'DOMAIN', title: 'springer.com', journals: 9, titleSetByAdmin: false }]);
      }));
    });
    it('filtersByCollection', async () => {
      const seen: URLSearchParams[] = [];
      server.use(http.get('/api/admin/sources', ({ request }) => {
        seen.push(new URL(request.url).searchParams);
        return HttpResponse.json({ total: 0, items: [] });
      }));
      renderApp(<AdminJournalsPage />, '/admin/journals');
      await waitFor(() => expect(seen).toHaveLength(1));
      const select = screen.getByLabelText('Collection');
      await screen.findByRole('option', { name: 'springer.com' });
      await userEvent.setup().selectOptions(select, 'ZOBODAT');
      await waitFor(() => expect(seen.at(-1)?.get('collection')).toBe('zobodat'));
      expect(seen.at(-1)?.has('publicationStatus')).toBe(false);
    });
    it('addsTheTickedJournalsToACollection', async () => {
      const posted: unknown[] = [];
      server.use(
        http.get('/api/admin/sources', () => HttpResponse.json({ total: 3, items: [item(1, 'Revista A'), item(2, 'Revista B'), item(3, 'Revista C')] })),
        http.post('/api/admin/sources/bulk-collection', async ({ request }) => {
          posted.push(await request.json());
          return HttpResponse.json({ changed: 1, unchanged: 1, failed: [] });
        }),
      );
      renderApp(<AdminJournalsPage />, '/admin/journals');
      const user = userEvent.setup();
      await user.click(await screen.findByLabelText('Select Revista A'));
      await user.click(screen.getByLabelText('Select Revista B'));
      await within(await screen.findByLabelText('Add to or remove from')).findByRole('option', { name: 'Zoo magazines' });
      await user.selectOptions(screen.getByLabelText('Add to or remove from'), 'Zoo magazines');
      await user.click(screen.getByRole('button', { name: 'Add to collection…' }));
      expect(posted).toHaveLength(0); // asks first
      await user.click(screen.getByRole('button', { name: 'Add 2 to Zoo magazines' }));
      expect(await screen.findByText(/1 journal changed; 1 already were/)).toBeInTheDocument();
      expect(posted[0]).toEqual({ collection: 'zoo-mags', action: 'ADD', ids: [1, 2] });
    });
    it('removesEveryJournalOfTheFilterFromACollection', async () => {
      const posted: unknown[] = [];
      server.use(
        http.get('/api/admin/sources', () => HttpResponse.json({ total: 40, items: [item(1, 'Revista A')] })),
        http.post('/api/admin/sources/bulk-collection', async ({ request }) => {
          posted.push(await request.json());
          return HttpResponse.json({ changed: 40, unchanged: 0, failed: [] });
        }),
      );
      renderApp(<AdminJournalsPage />, '/admin/journals?q=rev');
      const user = userEvent.setup();
      await screen.findByText('All 40 journals of this filter:');
      await within(await screen.findByLabelText('Add to or remove from')).findByRole('option', { name: 'ZOBODAT' });
      await user.selectOptions(screen.getByLabelText('Add to or remove from'), 'ZOBODAT');
      await user.click(screen.getByRole('button', { name: 'Remove from collection…' }));
      expect(screen.getByText(/It will not be re-added automatically/)).toBeInTheDocument();
      await user.click(screen.getByRole('button', { name: 'Remove all 40 from ZOBODAT' }));
      expect(await screen.findByText(/40 journals changed/)).toBeInTheDocument();
      expect(posted[0]).toEqual({ collection: 'zobodat', action: 'REMOVE', filter: { q: 'rev' }, expected: 40 });
    });
  });
  it('showsTheLevelWithItsFigures', async () => {
    server.use(http.get('/api/admin/sources', () => HttpResponse.json({ total: 2, items: [
      item(1, 'Zoo', { tier: 'FOLLOWED', sample: null, level: 'SPECIES', levelSetBy: 'MEASURED', levelBasis: 'INDEX', levelWorks: 120,
        speciesPerWork: 1.43, namesPerWork: 2.05, actShare: 0.02 }),
      item(2, 'Fixed', { tier: 'FOLLOWED', sample: null, level: 'BROAD', levelSetBy: 'ADMIN', levelBasis: 'SAMPLE', levelWorks: 12,
        speciesPerWork: 0.03, namesPerWork: 0.12, actShare: 0 }),
      item(3, 'Fresh', { tier: 'FOLLOWED', sample: null })] })));
    renderApp(<AdminJournalsPage />, '/admin/journals?tier=FOLLOWED');
    expect(await screen.findByText('Species · 1.4 species/work · 2.05 names/work · acts 2% · index, 120 works')).toBeInTheDocument();
    const pinned = screen.getByText(/Broad · 0\.0 species\/work · 0\.12 names\/work/).closest('tr')!;
    expect(pinned).toHaveTextContent('sample, 12 articles');
    expect(within(pinned).getByText('Pinned')).toBeInTheDocument();
    expect(within(screen.getByRole('link', { name: 'Fresh' }).closest('tr')!).getByText('Not measured')).toBeInTheDocument();
  });
  it('showsTheSampleCalibration', async () => {
    server.use(
      http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })),
      http.get('/api/admin/sources/sample-stats', () => HttpResponse.json({
        tiers: [{ tier: 'FOLLOWED', journals: 1037, sampled: 236, p10: 0.2, p25: 0.65, p50: 1.45, p75: 3.05, p90: 4.67, withActs: 40,
          levels: { TAXONOMIC: 100, SPECIES: 300, BROAD: 400, NONE: 37, UNMEASURED: 200 } },
        { tier: 'CANDIDATE', journals: 7560, sampled: 2400, p10: 0.05, p25: 0.2, p50: 0.65, p75: 1.4, p90: 2.3, withActs: 30,
          levels: { TAXONOMIC: 1, SPECIES: 2, BROAD: 3, NONE: 4, UNMEASURED: 7550 } }],
        proposals: { FOLLOW: 336, EXCLUDE: 900, UNFOLLOW: 12 },
      })),
    );
    renderApp(<AdminJournalsPage />, '/admin/journals');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Sample calibration' }));
    const core = (await screen.findByRole('cell', { name: 'Followed' })).closest('tr')!;
    expect(within(core).getByText('1.45')).toBeInTheDocument();
    expect(within(core).getByText('236')).toBeInTheDocument();
    expect(within(core).getByText('300')).toBeInTheDocument(); // species
    expect(within(core).getByText('200')).toBeInTheDocument(); // not measured
    expect(screen.getByText(/Proposals now/)).toHaveTextContent('follow 336 candidates, exclude 900 candidates, stop following 12 followed journals');
  });
  it('filtersByOrigin', async () => {
    const seen: string[] = [];
    server.use(http.get('/api/admin/sources', ({ request }) => {
      seen.push(new URL(request.url).search);
      return HttpResponse.json({ total: 0, items: [] });
    }));
    renderApp(<AdminJournalsPage />, '/admin/journals');
    await waitFor(() => expect(seen).toHaveLength(1));
    const user = userEvent.setup();
    await user.selectOptions(screen.getByLabelText('Origin'), 'PLAZI');
    await waitFor(() => expect(seen.at(-1)).toContain('origin=PLAZI'));
    // the origins of journals made by the feed discovery and the ZOBODAT job
    await user.selectOptions(screen.getByLabelText('Origin'), 'ZOBODAT');
    await waitFor(() => expect(seen.at(-1)).toContain('origin=ZOBODAT'));
    await user.selectOptions(screen.getByLabelText('Origin'), 'FEED');
    await waitFor(() => expect(seen.at(-1)).toContain('origin=FEED'));
  });
  it('anyTierAndRevivalFilters', async () => {
    const seen: URLSearchParams[] = [];
    server.use(http.get('/api/admin/sources', ({ request }) => {
      seen.push(new URL(request.url).searchParams);
      return HttpResponse.json({ total: 0, items: [] });
    }));
    renderApp(<AdminJournalsPage />, '/admin/journals');
    await waitFor(() => expect(seen).toHaveLength(1));
    const user = userEvent.setup();
    await user.selectOptions(screen.getByLabelText('Tier'), 'Any');
    await waitFor(() => expect(seen.at(-1)?.has('tier')).toBe(false));
    expect(seen.at(-1)?.get('sort')).toBeNull();
    await user.click(screen.getByLabelText('Revival proposals only'));
    await waitFor(() => expect(seen.at(-1)?.get('revival')).toBe('true'));
    expect(seen.at(-1)?.has('tier')).toBe(false);
  });
  it('sortsByTheChosenOrderAndShowsWorks', async () => {
    const seen: URLSearchParams[] = [];
    server.use(http.get('/api/admin/sources', ({ request }) => {
      seen.push(new URL(request.url).searchParams);
      return HttpResponse.json({ total: 1, items: [item(1, 'Revista A', { works: 1234 })] });
    }));
    renderApp(<AdminJournalsPage />, '/admin/journals');
    expect(await screen.findByText('1234')).toBeInTheDocument();
    // candidates come by score until another order is chosen
    expect((screen.getByLabelText('Sort by') as HTMLSelectElement).value).toBe('score');
    const user = userEvent.setup();
    for (const [label, value] of [['Works held', 'works'], ['Act share', 'acts'], ['Title', 'title']]) {
      await user.selectOptions(screen.getByLabelText('Sort by'), label);
      await waitFor(() => expect(seen.at(-1)?.get('sort')).toBe(value));
    }
    // another tier keeps the chosen order
    await user.selectOptions(screen.getByLabelText('Tier'), 'Followed');
    await waitFor(() => expect(seen.at(-1)?.get('tier')).toBe('FOLLOWED'));
    expect(seen.at(-1)?.get('sort')).toBe('title');
  });
  it('filtersByMissingRouteAndHomepage', async () => {
    const seen: URLSearchParams[] = [];
    server.use(http.get('/api/admin/sources', ({ request }) => {
      seen.push(new URL(request.url).searchParams);
      return HttpResponse.json({ total: 0, items: [] });
    }));
    renderApp(<AdminJournalsPage />, '/admin/journals?tier=FOLLOWED');
    await waitFor(() => expect(seen).toHaveLength(1));
    const user = userEvent.setup();
    await user.selectOptions(screen.getByLabelText('Without a working route'), 'FEED');
    await waitFor(() => expect(seen.at(-1)?.get('missingRoute')).toBe('FEED'));
    await user.selectOptions(screen.getByLabelText('Has a homepage'), 'No');
    await waitFor(() => expect(seen.at(-1)?.get('homepage')).toBe('false'));
    expect(seen.at(-1)?.get('missingRoute')).toBe('FEED');
    expect(seen.at(-1)?.get('tier')).toBe('FOLLOWED');
    await user.selectOptions(screen.getByLabelText('Has a homepage'), 'Yes');
    await waitFor(() => expect(seen.at(-1)?.get('homepage')).toBe('true'));
  });
  it('showsNotAdminOn403', async () => {
    server.use(http.get('/api/admin/sources', () => new HttpResponse(null, { status: 403 })));
    renderApp(<AdminJournalsPage />, '/admin/journals');
    expect(await screen.findByText('You are not an admin.')).toBeInTheDocument();
  });
  it('searchLooksInEveryTier', async () => {
    const seen: URLSearchParams[] = [];
    server.use(http.get('/api/admin/sources', ({ request }) => {
      seen.push(new URL(request.url).searchParams);
      return HttpResponse.json({ total: 0, items: [] });
    }));
    renderApp(<AdminJournalsPage />, '/admin/journals');
    await waitFor(() => expect(seen).toHaveLength(1));
    const user = userEvent.setup();
    await user.type(screen.getByLabelText('Search'), '0253-116X{Enter}');
    await waitFor(() => expect(seen.at(-1)?.get('q')).toBe('0253-116X'));
    expect(seen.at(-1)?.has('tier')).toBe(false);
    expect((screen.getByLabelText('Tier') as HTMLSelectElement).value).toBe('ANY');
  });
  it('leavingAFieldUnchangedKeepsThePageAndTheFieldsFollowTheAddress', async () => {
    const seen: URLSearchParams[] = [];
    server.use(http.get('/api/admin/sources', ({ request }) => {
      seen.push(new URL(request.url).searchParams);
      return HttpResponse.json({ total: 200, items: [] });
    }));
    renderApp(<><AdminJournalsPage /><Link to="/admin/journals">All journals</Link></>, '/admin/journals?q=zoo&country=BR&offset=50');
    const user = userEvent.setup();
    await user.click(await screen.findByLabelText('Search'));
    await user.click(screen.getByLabelText('Country'));
    await user.tab();
    expect(screen.getByTestId('location')).toHaveTextContent('/admin/journals?q=zoo&country=BR&offset=50');
    expect(seen).toHaveLength(1);
    await user.click(screen.getByRole('link', { name: 'All journals' }));
    await waitFor(() => expect(screen.getByLabelText('Search')).toHaveValue(''));
    expect(screen.getByLabelText('Country')).toHaveValue('');
  });
  it('addsAJournalByIssnAndTitle', async () => {
    server.use(http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })));
    let body: unknown;
    server.use(http.post('/api/admin/sources', async ({ request }) => { body = await request.json(); return HttpResponse.json({ id: 11 }, { status: 202 }); }));
    renderApp(<AdminJournalsPage />, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Add a journal' }));
    await user.click(screen.getByText('ISSN and title'));
    const add = screen.getByRole('button', { name: 'Add' });
    expect(add).toBeDisabled();
    await user.type(screen.getByLabelText('ISSN'), '0253-116X');
    await user.type(screen.getByLabelText('Title', { selector: 'input' }), 'Linzer biologische Beiträge');
    await user.click(add);
    await waitFor(() => expect(body).toEqual({ issn: '0253-116X', title: 'Linzer biologische Beiträge', tier: 'FOLLOWED' }));
    expect(await screen.findByText(/Queued\. The journal is listed once the indexer has added it/)).toBeInTheDocument();
    await waitFor(() => expect(screen.getByLabelText('Search')).toHaveValue('0253-116X'));
  });
  it('addingAKnownIssnLinksTheJournal', async () => {
    server.use(http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })));
    server.use(http.post('/api/admin/sources', () => HttpResponse.json({ sourceId: 42, title: 'Linzer biologische Beiträge' }, { status: 409 })));
    renderApp(<AdminJournalsPage />, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Add a journal' }));
    await user.click(screen.getByText('ISSN and title'));
    await user.type(screen.getByLabelText('ISSN'), '0253-116X');
    await user.type(screen.getByLabelText('Title', { selector: 'input' }), 'LBB');
    await user.click(screen.getByRole('button', { name: 'Add' }));
    expect(await screen.findByRole('link', { name: 'Linzer biologische Beiträge' })).toHaveAttribute('href', '/admin/journals/42');
  });
  it('addsAJournalByOpenAlexId', async () => {
    server.use(http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })));
    let body: unknown;
    server.use(http.post('/api/admin/sources', async ({ request }) => { body = await request.json(); return HttpResponse.json({ id: 12 }, { status: 202 }); }));
    renderApp(<AdminJournalsPage />, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Add a journal' }));
    await user.click(screen.getByText('ISSN and title'));
    const form = within(screen.getByRole('region', { name: 'Add a journal' }));
    await user.click(form.getByText('OpenAlex id'));
    await user.type(form.getByRole('textbox', { name: 'OpenAlex id' }), 'S4393913985');
    await user.selectOptions(form.getByLabelText('Tier'), 'Candidate');
    await user.click(form.getByRole('button', { name: 'Add' }));
    await waitFor(() => expect(body).toEqual({ openalexId: 'S4393913985', tier: 'CANDIDATE' }));
  });
  it('addsJournalWithoutIssn', async () => {
    server.use(http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })));
    let body: unknown;
    server.use(http.post('/api/admin/sources', async ({ request }) => { body = await request.json(); return HttpResponse.json({ id: 13 }, { status: 202 }); }));
    renderApp(<AdminJournalsPage />, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Add a journal' }));
    await user.click(screen.getByText('ISSN and title'));
    const form = within(screen.getByRole('region', { name: 'Add a journal' }));
    await user.click(form.getByText('No ISSN'));
    expect(form.queryByLabelText('ISSN')).not.toBeInTheDocument();
    const add = form.getByRole('button', { name: 'Add' });
    expect(add).toBeDisabled();
    await user.type(form.getByLabelText('Title', { selector: 'input' }), 'Zoo Taxa');
    expect(add).toBeDisabled();
    await user.type(form.getByLabelText('Homepage'), 'https://www.mapress.com/zt/');
    expect(add).toBeEnabled();
    // without a route layer the route is left out
    await user.click(add);
    await waitFor(() => expect(body).toEqual({ title: 'Zoo Taxa', homepage: 'https://www.mapress.com/zt/', tier: 'FOLLOWED', route: null }));
    expect(await screen.findByText(/Queued\. The journal is listed once the indexer has added it/)).toBeInTheDocument();
    await waitFor(() => expect(screen.getByLabelText('Search')).toHaveValue('Zoo Taxa'));

    // with a route
    await user.type(form.getByLabelText('Title', { selector: 'input' }), 'Zoores');
    await user.type(form.getByLabelText('Homepage'), 'https://www.zoores.ac.cn/');
    await user.selectOptions(form.getByLabelText('Route layer'), 'OAI');
    const cfg = form.getByLabelText('Route config (JSON)');
    await user.clear(cfg);
    await user.click(cfg);
    await user.paste('{"base":"https://www.zoores.ac.cn/oai"}');
    await user.click(form.getByRole('button', { name: 'Add' }));
    await waitFor(() => expect(body).toEqual({
      title: 'Zoores', homepage: 'https://www.zoores.ac.cn/', tier: 'FOLLOWED',
      route: { layer: 'OAI', config: { base: 'https://www.zoores.ac.cn/oai' } },
    }));
  });
  it('addingJournalWithoutIssnChecksTheConfigJson', async () => {
    server.use(http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })));
    let posts = 0;
    server.use(http.post('/api/admin/sources', () => { posts++; return HttpResponse.json({ id: 1 }, { status: 202 }); }));
    renderApp(<AdminJournalsPage />, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Add a journal' }));
    await user.click(screen.getByText('ISSN and title'));
    const form = within(screen.getByRole('region', { name: 'Add a journal' }));
    await user.click(form.getByText('No ISSN'));
    await user.type(form.getByLabelText('Title', { selector: 'input' }), 'Zoo Taxa');
    await user.type(form.getByLabelText('Homepage'), 'https://www.mapress.com/zt/');
    await user.selectOptions(form.getByLabelText('Route layer'), 'OAI');
    await user.click(form.getByLabelText('Route config (JSON)'));
    await user.paste('not json');
    await user.click(form.getByRole('button', { name: 'Add' }));
    expect(await screen.findByText('The route config is not valid JSON.')).toBeInTheDocument();
    expect(posts).toBe(0);
  });
  it('addingJournalWithoutIssnTwiceLinksTheJournal', async () => {
    server.use(http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })));
    server.use(http.post('/api/admin/sources', () => HttpResponse.json({ sourceId: 7, title: 'Zoo Taxa' }, { status: 409 })));
    renderApp(<AdminJournalsPage />, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Add a journal' }));
    await user.click(screen.getByText('ISSN and title'));
    const form = within(screen.getByRole('region', { name: 'Add a journal' }));
    await user.click(form.getByText('No ISSN'));
    await user.type(form.getByLabelText('Title', { selector: 'input' }), 'Zoo Taxa');
    await user.type(form.getByLabelText('Homepage'), 'https://www.mapress.com/zt/');
    await user.click(form.getByRole('button', { name: 'Add' }));
    expect(await screen.findByRole('link', { name: 'Zoo Taxa' })).toHaveAttribute('href', '/admin/journals/7');
    expect(screen.getByText(/already in the registry/)).toBeInTheDocument();
  });

  const dup = (id: number, title: string, works: number, over = {}) => ({ id, title, tier: 'CANDIDATE', publicationStatus: 'ACTIVE', issns: [] as string[], openalexId: null as string | null, homepage: null, works, ...over });
  it('listsPossibleDuplicates', async () => {
    server.use(
      http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })),
      http.get('/api/admin/sources/duplicates', () => HttpResponse.json([{ titleKey: 'zootaxa', sources: [
        dup(3, 'Zootaxa', 5, { issns: ['1175-5326'] }), dup(8, 'Zootaxa.', 90, { tier: 'FOLLOWED', openalexId: 'S77' }),
      ] }])),
    );
    let body: unknown; let url = '';
    server.use(http.post('/api/admin/sources/:id/merge', async ({ request, params }) => { url = String(params.id); body = await request.json(); return HttpResponse.json({ id: 3 }, { status: 202 }); }));
    renderApp(<AdminJournalsPage />, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Possible duplicates' }));
    const group = (await screen.findByRole('region', { name: 'zootaxa' }));
    expect(within(group).getByRole('link', { name: 'Zootaxa' })).toHaveAttribute('href', '/admin/journals/3');
    expect(within(group).getByRole('link', { name: 'Zootaxa.' })).toHaveAttribute('href', '/admin/journals/8');
    expect(within(group).getByText('90')).toBeInTheDocument();
    // the one with an OpenAlex id stays by default, the other is merged into it
    await user.click(within(group).getByRole('button', { name: 'Merge Zootaxa (3) into Zootaxa. (8)' }));
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByRole('group', { name: 'Kept' })).toHaveTextContent('Zootaxa.');
    expect(within(dialog).getByRole('group', { name: 'Removed' })).toHaveTextContent('1175-5326');
    await user.click(within(dialog).getByRole('button', { name: 'Merge journals' }));
    await waitFor(() => expect(body).toEqual({ into: 8 }));
    expect(url).toBe('3');
  });
  it('keepsTheOlderIdWhenNothingElseDecides', async () => {
    server.use(
      http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })),
      http.get('/api/admin/sources/duplicates', () => HttpResponse.json([{ titleKey: 'x', sources: [dup(9, 'Rev', 4), dup(2, 'Rev', 4)] }])),
    );
    renderApp(<AdminJournalsPage />, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Possible duplicates' }));
    await user.click(await screen.findByRole('button', { name: 'Merge Rev (9) into Rev (2)' }));
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByRole('group', { name: 'Kept' })).toHaveTextContent('2');
    expect(within(dialog).getByRole('group', { name: 'Removed' })).toHaveTextContent('9');
  });
  it('saysWhenThereAreNoDuplicates', async () => {
    server.use(
      http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })),
      http.get('/api/admin/sources/duplicates', () => HttpResponse.json([])),
    );
    renderApp(<AdminJournalsPage />, '/admin/journals');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Possible duplicates' }));
    expect(await screen.findByText(/No possible duplicates/)).toBeInTheDocument();
  });
  it('addFormWarnsAboutSameTitle', async () => {
    const asked: string[] = [];
    server.use(
      http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })),
      http.get('/api/admin/sources/duplicates', ({ request }) => {
        asked.push(new URL(request.url).searchParams.get('title') ?? '');
        return HttpResponse.json([{ titleKey: 'zootaxa', sources: [dup(3, 'Zootaxa', 5), dup(8, 'Zootaxa.', 90)] }]);
      }),
    );
    let posted = false;
    server.use(http.post('/api/admin/sources', () => { posted = true; return HttpResponse.json({ id: 1 }, { status: 202 }); }));
    renderApp(<AdminJournalsPage />, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Add a journal' }));
    await user.click(screen.getByText('ISSN and title'));
    const form = within(screen.getByRole('region', { name: 'Add a journal' }));
    await user.click(form.getByText('No ISSN'));
    await user.type(form.getByLabelText('Title', { selector: 'input' }), 'Zootaxa');
    await user.click(form.getByLabelText('Homepage'));
    expect(await form.findByText(/Garrulus already has/)).toBeInTheDocument();
    expect(asked).toEqual(['Zootaxa']);
    expect(form.getByRole('link', { name: 'Zootaxa' })).toHaveAttribute('href', '/admin/journals/3');
    expect(form.getByRole('link', { name: 'Zootaxa.' })).toHaveAttribute('href', '/admin/journals/8');
    // never blocks: the journal can still be added
    await user.type(form.getByLabelText('Homepage'), 'https://www.mapress.com/zt/');
    await user.click(form.getByRole('button', { name: 'Add' }));
    await waitFor(() => expect(posted).toBe(true));
  });
  it('addFormShowsNoWarningForAnUnknownTitleOrAnUnusableOne', async () => {
    const asked: string[] = [];
    server.use(
      http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })),
      http.get('/api/admin/sources/duplicates', ({ request }) => {
        const t = new URL(request.url).searchParams.get('title') ?? '';
        asked.push(t);
        return t === '123' ? HttpResponse.json({ status: 400 }, { status: 400 }) : HttpResponse.json([]);
      }),
    );
    renderApp(<AdminJournalsPage />, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Add a journal' }));
    await user.click(screen.getByText('ISSN and title'));
    const form = within(screen.getByRole('region', { name: 'Add a journal' }));
    await user.click(form.getByText('No ISSN'));
    const title = form.getByLabelText('Title', { selector: 'input' });
    await user.type(title, 'Brand new');
    await user.click(form.getByLabelText('Homepage'));
    await user.clear(title);
    await user.type(title, '123');
    await user.click(form.getByLabelText('Homepage'));
    await waitFor(() => expect(asked).toEqual(['Brand new', '123']));
    expect(screen.queryByText(/Garrulus already has/)).toBeNull();
  });
  it('notDuplicatesDismissesGroup', async () => {
    document.cookie = 'XSRF-TOKEN=tok123';
    let dismissed = false; let body: unknown; let xsrf: string | null = null;
    server.use(
      http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })),
      http.get('/api/admin/sources/duplicates', () => HttpResponse.json(dismissed ? [] : [
        { titleKey: 'zoo', sources: [dup(1, 'Zoo', 4, { openalexId: 'S1' }), dup(2, 'Zoo.', 3, { openalexId: 'S2' })] },
        { titleKey: 'bot', sources: [dup(5, 'Bot', 4), dup(6, 'Bot.', 3)] }])),
      http.post('/api/admin/sources/duplicates/dismiss', async ({ request }) => {
        body = await request.json(); xsrf = request.headers.get('X-XSRF-TOKEN'); dismissed = true;
        return new HttpResponse(null, { status: 204 });
      }),
    );
    renderApp(<AdminJournalsPage />, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Possible duplicates' }));
    const group = await screen.findByRole('region', { name: 'zoo' });
    await user.click(within(group).getByRole('button', { name: 'Not duplicates' }));
    await waitFor(() => expect(body).toEqual({ ids: [1, 2] }));
    expect(xsrf).toBe('tok123');
    await waitFor(() => expect(screen.queryByRole('region', { name: 'zoo' })).toBeNull());
  });
  it('showDismissedAndUndo', async () => {
    let undone = false; let body: unknown; let asked = '';
    server.use(
      http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })),
      http.get('/api/admin/sources/duplicates', ({ request }) => {
        asked = new URL(request.url).search;
        const d = new URL(request.url).searchParams.get('dismissed') === 'true';
        return HttpResponse.json(d === undone ? [] : [{ titleKey: 'zoo', sources: [dup(1, 'Zoo', 4), dup(2, 'Zoo.', 3)] }]);
      }),
      http.post('/api/admin/sources/duplicates/undismiss', async ({ request }) => {
        body = await request.json(); undone = true; return new HttpResponse(null, { status: 204 });
      }),
    );
    renderApp(<AdminJournalsPage />, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Possible duplicates' }));
    expect(await screen.findByText(/No possible duplicates/)).toBeInTheDocument();
    await user.click(screen.getByRole('switch', { name: 'Show dismissed' }));
    const group = await screen.findByRole('region', { name: 'zoo' });
    expect(asked).toBe('?dismissed=true');
    expect(within(group).queryByRole('button', { name: 'Not duplicates' })).toBeNull();
    expect(within(group).queryByRole('button', { name: /Merge/ })).toBeNull(); // a dismissed group offers Undo only
    await user.click(within(group).getByRole('button', { name: 'Undo' }));
    await waitFor(() => expect(body).toEqual({ ids: [1, 2] }));
    await waitFor(() => expect(screen.queryByRole('region', { name: 'zoo' })).toBeNull());
    expect(await screen.findByText(/No dismissed groups/)).toBeInTheDocument();
  });
  it('issnFormWarnsOnSameTitle', async () => {
    const asked: string[] = [];
    server.use(
      http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })),
      http.get('/api/admin/sources/duplicates', ({ request }) => {
        asked.push(new URL(request.url).searchParams.get('title') ?? '');
        return HttpResponse.json([{ titleKey: 'zootaxa', sources: [dup(3, 'Zootaxa', 5), dup(8, 'Zootaxa.', 90)] }]);
      }),
    );
    renderApp(<AdminJournalsPage />, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Add a journal' }));
    await user.click(screen.getByText('ISSN and title'));
    const form = within(screen.getByRole('region', { name: 'Add a journal' }));
    await user.type(form.getByLabelText('Title', { selector: 'input' }), 'Zootaxa');
    await user.click(form.getByLabelText('ISSN'));
    expect(await form.findByText(/Garrulus already has/)).toBeInTheDocument();
    expect(asked).toEqual(['Zootaxa']);
    expect(form.getByRole('link', { name: 'Zootaxa.' })).toHaveAttribute('href', '/admin/journals/8');
    await user.type(form.getByLabelText('Title', { selector: 'input' }), ' news');
    expect(form.queryByText(/Garrulus already has/)).toBeNull();
  });
  it('aLookupInFlightWhenTheAddSucceedsShowsNoStaleWarning', async () => {
    let release: () => void = () => {};
    const gate = new Promise<void>((resolve) => { release = resolve; });
    let lookedUp = false;
    server.use(
      http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })),
      http.get('/api/admin/sources/duplicates', async () => {
        lookedUp = true;
        await gate;
        return HttpResponse.json([{ titleKey: 'zootaxa', sources: [dup(3, 'Zootaxa', 5), dup(8, 'Zootaxa.', 90)] }]);
      }),
      http.post('/api/admin/sources', () => HttpResponse.json({ id: 4, similar: [] }, { status: 202 })),
    );
    renderApp(<AdminJournalsPage />, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Add a journal' }));
    await user.click(screen.getByText('ISSN and title'));
    const form = within(screen.getByRole('region', { name: 'Add a journal' }));
    await user.type(form.getByLabelText('ISSN'), '1175-5326');
    await user.type(form.getByLabelText('Title', { selector: 'input' }), 'Zootaxa');
    await user.click(form.getByLabelText('ISSN')); // leaves the title: the lookup starts and waits
    await waitFor(() => expect(lookedUp).toBe(true));
    await user.click(form.getByRole('button', { name: 'Add' }));
    expect(await form.findByText(/Queued\. The journal is listed/)).toBeInTheDocument();
    release();
    await new Promise((r) => setTimeout(r, 100)); // the late answer is ignored
    expect(form.queryByText(/Garrulus already has/)).toBeNull();
  });
  it('addShowsSimilarJournals', async () => {
    let body: unknown;
    server.use(
      http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })),
      http.post('/api/admin/sources', async ({ request }) => {
        body = await request.json();
        return HttpResponse.json({ id: 4, similar: [{ id: 3, title: 'Zootaxa', tier: 'FOLLOWED' }, { id: 8, title: 'Zootaxa.', tier: 'CANDIDATE' }] }, { status: 202 });
      }),
    );
    renderApp(<AdminJournalsPage />, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Add a journal' }));
    await user.click(screen.getByText('ISSN and title'));
    const form = within(screen.getByRole('region', { name: 'Add a journal' }));
    await user.type(form.getByLabelText('ISSN'), '1175-5326');
    await user.type(form.getByLabelText('Title', { selector: 'input' }), 'Zootaxa');
    await user.click(form.getByRole('button', { name: 'Add' }));
    await waitFor(() => expect(body).toEqual({ issn: '1175-5326', title: 'Zootaxa', tier: 'FOLLOWED' }));
    expect(await form.findByText(/Queued\. Journals with the same title/)).toBeInTheDocument();
    expect(form.getByRole('link', { name: 'Zootaxa' })).toHaveAttribute('href', '/admin/journals/3');
    expect(form.getByRole('link', { name: 'Zootaxa.' })).toHaveAttribute('href', '/admin/journals/8');
  });
  it('addShowsNoSimilarNoteWhenThereAreNone', async () => {
    server.use(
      http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })),
      http.post('/api/admin/sources', () => HttpResponse.json({ id: 4, similar: [] }, { status: 202 })),
    );
    renderApp(<AdminJournalsPage />, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Add a journal' }));
    await user.click(screen.getByText('ISSN and title'));
    const form = within(screen.getByRole('region', { name: 'Add a journal' }));
    await user.type(form.getByLabelText('ISSN'), '1175-5326');
    await user.type(form.getByLabelText('Title', { selector: 'input' }), 'Zootaxa');
    await user.click(form.getByRole('button', { name: 'Add' }));
    expect(await form.findByText(/Queued\./)).toBeInTheDocument();
    expect(form.queryByText(/same title/)).toBeNull();
  });
  it('everyMergeButtonOfAGroupHasItsOwnName', async () => {
    server.use(
      http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })),
      http.get('/api/admin/sources/duplicates', () => HttpResponse.json([{ titleKey: 'x', sources: [
        dup(1, 'Zoo A', 4, { openalexId: 'S1' }), dup(2, 'Zoo B', 3), dup(3, 'Zoo C', 2),
      ] }])),
    );
    renderApp(<AdminJournalsPage />, '/admin/journals');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Possible duplicates' }));
    expect(await screen.findByRole('button', { name: 'Merge Zoo B (2) into Zoo A (1)' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Merge Zoo C (3) into Zoo A (1)' })).toBeInTheDocument();
  });
  it('theWorksCountIsCountingThenUnknownWhenItCannotBeRead', async () => {
    let release: () => void = () => {};
    const gate = new Promise<void>((r) => { release = r; });
    server.use(
      http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })),
      http.get('/api/admin/sources/duplicates', async ({ request }) => {
        if (new URL(request.url).searchParams.get('title')) { await gate; return HttpResponse.json({ status: 400 }, { status: 400 }); }
        return HttpResponse.json([{ titleKey: 'x', sources: [{ ...dup(1, 'Zoo A', 4), works: undefined }, { ...dup(2, 'Zoo B', 3), works: undefined }] }]);
      }),
    );
    renderApp(<AdminJournalsPage />, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Possible duplicates' }));
    await user.click(await screen.findByRole('button', { name: 'Merge Zoo B (2) into Zoo A (1)' }));
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByRole('group', { name: 'Removed' })).toHaveTextContent('Works: counting…');
    release();
    await waitFor(() => expect(within(dialog).getByRole('group', { name: 'Removed' })).toHaveTextContent('Works: unknown'));
    expect(within(dialog).getByRole('group', { name: 'Kept' })).toHaveTextContent('Works: unknown');
  });
  it('theDialogShowsTheRoutesOfEachJournalFromItsDetail', async () => {
    const detail = (id: number, routes: Record<string, number>) => ({ source: { id, title: 'Zoo', tier: 'FOLLOWED', active: true, issns: [], origin: 'DOAJ',
      publicationStatus: 'ACTIVE', dormant: false, revival: false, signalOrigins: [], routes, registrations: 0 }, signals: [], samples: [], routes: [],
      registrations: [], disciplines: [], disciplineSetBy: 'DERIVED' });
    server.use(
      http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })),
      http.get('/api/admin/sources/duplicates', () => HttpResponse.json([{ titleKey: 'x', sources: [dup(1, 'Zoo A', 4, { openalexId: 'S1' }), dup(2, 'Zoo B', 3)] }])),
      http.get('/api/admin/sources/1', () => HttpResponse.json(detail(1, { ACTIVE: 1 }))),
      http.get('/api/admin/sources/2', () => HttpResponse.json(detail(2, { ACTIVE: 2, BROKEN: 1 }))),
    );
    renderApp(<AdminJournalsPage />, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Possible duplicates' }));
    await user.click(await screen.findByRole('button', { name: 'Merge Zoo B (2) into Zoo A (1)' }));
    const dialog = await screen.findByRole('dialog');
    await waitFor(() => expect(within(dialog).getByRole('group', { name: 'Removed' })).toHaveTextContent('Routes: 3'));
    expect(within(dialog).getByRole('group', { name: 'Kept' })).toHaveTextContent('Routes: 1');
  });
  it('theAddFormClearsItsSimilarJournalsWarningWhenTheTitleChanges', async () => {
    server.use(
      http.get('/api/admin/sources', () => HttpResponse.json({ total: 0, items: [] })),
      http.get('/api/admin/sources/duplicates', () => HttpResponse.json([{ titleKey: 'zootaxa', sources: [dup(3, 'Zootaxa', 5), dup(8, 'Zootaxa.', 90)] }])),
    );
    renderApp(<AdminJournalsPage />, '/admin/journals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Add a journal' }));
    await user.click(screen.getByText('ISSN and title'));
    const form = within(screen.getByRole('region', { name: 'Add a journal' }));
    await user.click(form.getByText('No ISSN'));
    await user.type(form.getByLabelText('Title', { selector: 'input' }), 'Zootaxa');
    await user.click(form.getByLabelText('Homepage'));
    expect(await form.findByText(/Garrulus already has/)).toBeInTheDocument();
    await user.type(form.getByLabelText('Title', { selector: 'input' }), ' news');
    expect(form.queryByText(/Garrulus already has/)).toBeNull();
  });
});
