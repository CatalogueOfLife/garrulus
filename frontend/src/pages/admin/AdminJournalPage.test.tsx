import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { Route, Routes } from 'react-router-dom';
import { AdminJournalPage } from './AdminJournalPage';
import { renderApp } from '../../test/render';
import { server } from '../../test/server';

const detail = (over = {}) => ({
  source: { id: 5, title: 'Revista <b>X</b>', tier: 'CANDIDATE', active: false, issns: ['1234-5678'], origin: 'DOAJ', country: 'BR',
    publisher: 'Pub', candidateScore: 0.5, publicationStatus: 'ACTIVE', dormant: false, revival: false, signalOrigins: [], routes: {}, registrations: 0 },
  signals: [{ origin: 'DOAJ', firstSeen: '2026-01-01T00:00:00Z', lastSeen: '2026-02-01T00:00:00Z', detail: { url: 'javascript:alert(1)' } }],
  samples: [], routes: [], registrations: [], disciplines: ['1103'], disciplineSetBy: 'DERIVED', ...over,
});
const page = () => renderApp(<Routes><Route path="/admin/journals/:id" element={<AdminJournalPage />} /></Routes>, '/admin/journals/5');
const useDetail = (d = detail()) => server.use(http.get('/api/admin/sources/5', () => HttpResponse.json(d)));

describe('AdminJournalPage', () => {
  it('acceptSendsTierPatchWithXsrf', async () => {
    document.cookie = 'XSRF-TOKEN=tok123';
    useDetail();
    let body: unknown; let xsrf: string | null = null;
    server.use(http.patch('/api/admin/sources/5', async ({ request }) => {
      body = await request.json(); xsrf = request.headers.get('X-XSRF-TOKEN');
      return HttpResponse.json(detail().source);
    }));
    page();
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Follow' }));
    await waitFor(() => expect(body).toEqual({ tier: 'FOLLOWED', active: true }));
    expect(xsrf).toBe('tok123');
  });
  it('linksTheFollowedJournalsPublicPage', async () => {
    useDetail(detail({ source: { ...detail().source, tier: 'FOLLOWED', active: true } }));
    page();
    expect(await screen.findByRole('link', { name: /Public page/ })).toHaveAttribute('href', '/source/5');
  });
  it('namesNoPublicPageForACandidate', async () => {
    useDetail();
    page();
    expect(await screen.findByText(/No public page/)).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: /Public page/ })).toBeNull();
  });
  it('rendersHarvestedTextAsText', async () => {
    useDetail();
    page();
    expect(await screen.findByRole('heading', { level: 1 })).toHaveTextContent('Revista <b>X</b>');
    expect(document.querySelector('h1 b')).toBeNull();
    expect(screen.getByText(/1234-5678 · .*Brazil \(BR\)/)).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'open' })).toBeNull();
    expect(screen.getByText(/javascript:alert\(1\)/)).toBeInTheDocument();
  });
  it('excludeAsksFirst', async () => {
    useDetail();
    let calls = 0; let body: unknown;
    server.use(http.patch('/api/admin/sources/5', async ({ request }) => { calls++; body = await request.json(); return HttpResponse.json(detail().source); }));
    page();
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Exclude' }));
    expect(calls).toBe(0);
    await user.click(screen.getByRole('button', { name: 'Yes, exclude' }));
    await waitFor(() => expect(body).toEqual({ tier: 'EXCLUDED' }));
  });
  it('hidesTheTierActionThatIsCurrent', async () => {
    const tierButtons = () => ['Follow', 'Make candidate', 'Exclude'].filter((n) => screen.queryByRole('button', { name: n }));
    const at = async (tier: string, active: boolean) => {
      useDetail(detail({ source: { ...detail().source, tier, active } }));
      const { unmount } = page();
      await screen.findByRole('heading', { level: 1 });
      const shown = tierButtons();
      unmount();
      return shown;
    };
    expect(await at('FOLLOWED', true)).toEqual(['Make candidate', 'Exclude']);
    expect(await at('FOLLOWED', false)).toEqual(['Follow', 'Make candidate', 'Exclude']);
    expect(await at('CANDIDATE', false)).toEqual(['Follow', 'Exclude']);
    expect(await at('EXCLUDED', false)).toEqual(['Follow', 'Make candidate']);
  });
  it('namesTheUnfollowProposalStopFollowing', async () => {
    useDetail(detail({ source: { ...detail().source, tier: 'FOLLOWED', active: true, proposal: 'UNFOLLOW' } }));
    page();
    expect(await screen.findByText(/Proposal: stop following\./)).toBeInTheDocument();
  });
  it('makeCandidateAsksFirst', async () => {
    useDetail(detail({ source: { ...detail().source, tier: 'FOLLOWED', active: true } }));
    let calls = 0; let body: unknown;
    server.use(http.patch('/api/admin/sources/5', async ({ request }) => { calls++; body = await request.json(); return HttpResponse.json(detail().source); }));
    page();
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Make candidate' }));
    expect(calls).toBe(0);
    expect(screen.getByText(/A candidate is sampled but not harvested/)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Yes, make candidate' }));
    await waitFor(() => expect(body).toEqual({ tier: 'CANDIDATE' }));
    expect(calls).toBe(1);
  });
  it('ceaseFormRequiresReason', async () => {
    useDetail();
    let body: unknown;
    server.use(http.patch('/api/admin/sources/5', async ({ request }) => { body = await request.json(); return HttpResponse.json(detail().source); }));
    page();
    const user = userEvent.setup();
    const cease = await screen.findByRole('button', { name: 'Cease' });
    expect(cease).toBeDisabled();
    await user.selectOptions(screen.getByLabelText(/Reason/), 'Merged into another journal');
    await user.type(screen.getByLabelText('Last issue year'), '2019');
    await user.click(screen.getByRole('button', { name: 'Cease' }));
    await user.click(screen.getByRole('button', { name: 'Yes, cease' }));
    await waitFor(() => expect(body).toEqual({ publicationStatus: 'CEASED', ceasedReason: 'MERGED', lastIssueYear: 2019 }));
  });
  it('nothingOfOneJournalCarriesOverToTheNext', async () => {
    const six = detail({ source: { ...detail().source, id: 6, title: 'Journal 6', issns: [] }, continuedBy: { id: 5, title: 'Back to 5' } });
    useDetail();
    server.use(
      http.get('/api/admin/sources/6', () => HttpResponse.json(six)),
      http.post('/api/admin/sources/5/sample', () => new HttpResponse(null, { status: 202 })),
      http.patch('/api/admin/sources/5', () => HttpResponse.json({ sourceId: 6, title: 'Journal 6' }, { status: 409 })),
    );
    page();
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Sample now' }));
    expect(await screen.findByText('A new sample is queued.')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Follow' }));
    await user.click(await screen.findByRole('link', { name: 'Journal 6' }));
    expect(await screen.findByRole('heading', { level: 1, name: 'Journal 6' })).toBeInTheDocument();
    expect(screen.queryByText('A new sample is queued.')).toBeNull();
    expect(screen.queryByText(/This ISSN is already held by/)).toBeNull();
    // a half-filled cease form of journal 6 must not cease journal 5, whose page opens at once from the cache
    await user.selectOptions(screen.getByLabelText(/Reason/), 'STOPPED');
    await user.type(screen.getByLabelText('Last issue year'), '2019');
    await user.click(screen.getByRole('button', { name: 'Cease' }));
    expect(screen.getByText('Mark Journal 6 as ceased?')).toBeInTheDocument();
    await user.click(screen.getByRole('link', { name: 'Back to 5' }));
    expect(await screen.findByRole('heading', { level: 1, name: 'Revista <b>X</b>' })).toBeInTheDocument();
    expect(screen.getByLabelText(/Reason/)).toHaveValue('');
    expect(screen.getByLabelText('Last issue year')).toHaveValue('');
    expect(screen.queryByRole('button', { name: 'Yes, cease' })).toBeNull();
  });
  it('ceaseFormOffersTheFourReasonsAndTheServersYears', async () => {
    useDetail();
    page();
    const user = userEvent.setup();
    const reason = await screen.findByLabelText(/Reason/);
    expect([...(reason as HTMLSelectElement).options].map((o) => o.value)).toEqual(['', 'STOPPED', 'TITLE_CHANGE', 'MERGED', 'UNKNOWN']);
    await user.selectOptions(reason, 'STOPPED');
    const year = screen.getByLabelText('Last issue year');
    await user.type(year, '1799');
    expect(screen.getByRole('button', { name: 'Cease' })).toBeDisabled();
    await user.clear(year);
    await user.type(year, String(new Date().getUTCFullYear() + 1));
    expect(screen.getByRole('button', { name: 'Cease' })).toBeDisabled();
    await user.clear(year);
    await user.type(year, '1800');
    expect(screen.getByRole('button', { name: 'Cease' })).toBeEnabled();
  });
  it('activatingAnUnverifiedRouteAsksFirst', async () => {
    useDetail(detail({ routes: [{ id: 7, layer: 'OAI', status: 'PENDING', origin: 'REGISTERED', config: { base: 'https://x.example/oai' } }] }));
    let calls = 0; let body: unknown;
    server.use(http.patch('/api/admin/sources/5/routes/7', async ({ request }) => { calls++; body = await request.json(); return HttpResponse.json({ id: 7 }); }));
    page();
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Activate' }));
    expect(calls).toBe(0);
    await user.click(screen.getByRole('button', { name: 'Yes, activate' }));
    await waitFor(() => expect(body).toEqual({ status: 'ACTIVE' }));
  });
  it('disciplineOverrideSaves', async () => {
    useDetail();
    let body: unknown;
    server.use(http.patch('/api/admin/sources/5', async ({ request }) => { body = await request.json(); return HttpResponse.json(detail().source); }));
    page();
    const user = userEvent.setup();
    await user.click(await screen.findByLabelText('Insect Science'));
    await user.click(screen.getByRole('button', { name: 'Save override' }));
    await waitFor(() => expect(body).toEqual({ disciplines: ['1103', '1109'] }));
    await user.click(screen.getByRole('button', { name: 'Release to derived' }));
    await waitFor(() => expect(body).toEqual({ releaseDisciplines: true }));
  });
  it('showsTheLevelWithItsFigures', async () => {
    useDetail(detail({ source: { ...detail().source, tier: 'FOLLOWED', level: 'SPECIES', levelSetBy: 'ADMIN', levelBasis: 'INDEX', levelWorks: 120,
      speciesPerWork: 1.43, namesPerWork: 1.9, actShare: 0.02, levelMeasuredAt: '2026-12-13T03:00:00Z' } }));
    page();
    expect(await screen.findByText(/Species · 1\.4 species\/work · 1\.90 names\/work · acts 2% · index, 120 works/)).toHaveTextContent('measured 2026-12-13');
    expect(screen.getAllByText('Pinned').length).toBeGreaterThan(0);
    expect(screen.getByRole('button', { name: 'Release pin' })).toBeEnabled();
  });
  it('pinsLevel', async () => {
    useDetail();
    let body: unknown;
    server.use(http.patch('/api/admin/sources/5', async ({ request }) => { body = await request.json(); return HttpResponse.json(detail().source); }));
    page();
    const user = userEvent.setup();
    // nothing is pinned: no pin to release
    expect(await screen.findByRole('button', { name: 'Release pin' })).toBeDisabled();
    await user.selectOptions(screen.getByLabelText('Pin level'), 'Taxonomic');
    await user.click(screen.getByRole('button', { name: 'Pin' }));
    await waitFor(() => expect(body).toEqual({ level: 'TAXONOMIC' }));
  });
  it('releasesAPinnedLevel', async () => {
    useDetail(detail({ source: { ...detail().source, level: 'BROAD', levelSetBy: 'ADMIN' } }));
    let body: unknown;
    server.use(http.patch('/api/admin/sources/5', async ({ request }) => { body = await request.json(); return HttpResponse.json(detail().source); }));
    page();
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Release pin' }));
    await waitFor(() => expect(body).toEqual({ releaseLevel: true }));
  });
  it('addRoutePostsConfig', async () => {
    useDetail();
    let body: unknown;
    server.use(http.post('/api/admin/sources/5/routes', async ({ request }) => { body = await request.json(); return HttpResponse.json({ id: 9 }, { status: 202 }); }));
    page();
    const user = userEvent.setup();
    const cfg = await screen.findByLabelText('Config (JSON)');
    await user.clear(cfg);
    await user.click(cfg);
    await user.paste('{"baseUrl":"https://x.example/oai"}');
    await user.selectOptions(screen.getByLabelText('Layer'), 'MAGTECH');
    await user.click(screen.getByRole('button', { name: 'Add route' }));
    await waitFor(() => expect(body).toEqual({ layer: 'MAGTECH', config: { baseUrl: 'https://x.example/oai' } }));
  });
  it('offersFeedLayer', async () => {
    useDetail(detail({ routes: [{ id: 7, layer: 'FEED', status: 'BROKEN', origin: 'ADMIN', lastError: 'Content-Signal search=no',
      optOut: 'search=no', config: { url: 'https://j.example.org/feed' } }] }));
    let body: unknown;
    server.use(http.post('/api/admin/sources/5/routes', async ({ request }) => { body = await request.json(); return HttpResponse.json({ id: 9 }, { status: 202 }); }));
    page();
    const user = userEvent.setup();
    const layer = await screen.findByLabelText('Layer');
    expect(within(layer).getByRole('option', { name: 'FEED' })).toBeInTheDocument();
    await user.selectOptions(layer, 'FEED');
    expect(screen.getByText('e.g. {"url":"https://…/feed"}')).toBeInTheDocument();
    const cfg = screen.getByLabelText('Config (JSON)');
    await user.clear(cfg);
    await user.click(cfg);
    await user.paste('{"url":"https://j.example.org/feed"}');
    await user.click(screen.getByRole('button', { name: 'Add route' }));
    await waitFor(() => expect(body).toEqual({ layer: 'FEED', config: { url: 'https://j.example.org/feed' } }));
    // the recorded opt-out is shown on the route
    expect(screen.getByText('opted out: search=no')).toBeInTheDocument();
  });
  it('offersHtmlLayer', async () => {
    useDetail();
    let body: unknown;
    server.use(http.post('/api/admin/sources/5/routes', async ({ request }) => { body = await request.json(); return HttpResponse.json({ id: 9 }, { status: 202 }); }));
    page();
    const user = userEvent.setup();
    const layer = await screen.findByLabelText('Layer');
    expect(within(layer).getByRole('option', { name: 'HTML' })).toBeInTheDocument();
    await user.selectOptions(layer, 'HTML');
    expect(screen.getByText('e.g. {"adapter":"…"}')).toBeInTheDocument();
    const cfg = screen.getByLabelText('Config (JSON)');
    await user.clear(cfg);
    await user.click(cfg);
    await user.paste('{"adapter":"zootaxa-web"}');
    await user.click(screen.getByRole('button', { name: 'Add route' }));
    await waitFor(() => expect(body).toEqual({ layer: 'HTML', config: { adapter: 'zootaxa-web' } }));
  });
  it('offersTheNewLayers', async () => {
    useDetail();
    page();
    const user = userEvent.setup();
    const layer = await screen.findByLabelText('Layer');
    for (const name of ['ZENODO', 'DATACITE', 'JSTAGE']) expect(within(layer).getByRole('option', { name })).toBeInTheDocument();
    await user.selectOptions(layer, 'ZENODO');
    expect(screen.getByText('e.g. {"community":"…"}')).toBeInTheDocument();
    await user.selectOptions(layer, 'DATACITE');
    expect(screen.getByText('e.g. {"prefix":"10.…"}')).toBeInTheDocument();
    await user.selectOptions(layer, 'JSTAGE');
    expect(screen.getByText('e.g. {"cdjournal":"…"}')).toBeInTheDocument();
  });
  it('refusesInvalidRouteJsonWithoutCalling', async () => {
    useDetail();
    page();
    const user = userEvent.setup();
    const cfg = await screen.findByLabelText('Config (JSON)');
    await user.clear(cfg);
    await user.click(cfg);
    await user.paste('nope');
    await user.click(screen.getByRole('button', { name: 'Add route' }));
    expect(await screen.findByText('The config is not valid JSON.')).toBeInTheDocument();
  });
  it('renameSendsTheTitle', async () => {
    useDetail();
    let body: unknown;
    server.use(http.patch('/api/admin/sources/5', async ({ request }) => { body = await request.json(); return HttpResponse.json(detail().source); }));
    page();
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Rename' }));
    const input = screen.getByLabelText('Title');
    expect(screen.getByRole('button', { name: 'Save title' })).toBeDisabled(); // unchanged
    await user.clear(input);
    await user.type(input, '  Linzer biologische Beiträge ');
    await user.click(screen.getByRole('button', { name: 'Save title' }));
    await waitFor(() => expect(body).toEqual({ title: 'Linzer biologische Beiträge' }));
  });
  it('verifyAgainQueuesTheCheck', async () => {
    useDetail(detail({ routes: [{ id: 7, layer: 'OAI', status: 'BROKEN', origin: 'ADMIN', lastError: 'Identify failed', config: { base: 'https://epub.jku.at/oai', set: 'obvulilbb' } }] }));
    let called = false;
    server.use(http.post('/api/admin/sources/5/routes/7/verify', () => { called = true; return HttpResponse.json({ id: 3 }, { status: 202 }); }));
    page();
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Verify again' }));
    expect(await screen.findByText('The check of route 7 is queued.')).toBeInTheDocument();
    expect(called).toBe(true);
  });
  it('deletesARoute', async () => {
    useDetail(detail({ routes: [{ id: 7, layer: 'OAI', status: 'BROKEN', origin: 'ADMIN', lastError: 'Identify failed', config: { base: 'https://epub.jku.at/oai', set: 'obvulilbb' } }] }));
    let deleted = false;
    server.use(http.delete('/api/admin/sources/5/routes/7', () => { deleted = true; return new HttpResponse(null, { status: 204 }); }));
    page();
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Delete' }));
    await user.click(screen.getByRole('button', { name: 'Yes, delete' }));
    await waitFor(() => expect(deleted).toBe(true));
  });
  it('editsHomepageAndAddsIssn', async () => {
    useDetail(detail({ source: { ...detail().source, homepage: 'https://a.example/j', issnL: '1234-5678' } }));
    const bodies: unknown[] = [];
    server.use(http.patch('/api/admin/sources/5', async ({ request }) => { bodies.push(await request.json()); return HttpResponse.json(detail().source); }));
    page();
    const user = userEvent.setup();
    expect(await screen.findByText('https://a.example/j')).toBeInTheDocument();
    // edit
    expect(screen.getByRole('link', { name: 'https://a.example/j' })).toHaveAttribute('href', 'https://a.example/j');
    expect(screen.queryByText(/Homepage:/)).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'open' })).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Edit homepage' }));
    const input = screen.getByLabelText('Homepage');
    expect(screen.getByRole('button', { name: 'Save homepage' })).toBeDisabled(); // unchanged
    await user.clear(input);
    await user.type(input, ' https://b.example/j ');
    await user.click(screen.getByRole('button', { name: 'Save homepage' }));
    await waitFor(() => expect(bodies).toContainEqual({ homepage: 'https://b.example/j' }));
    // empty it
    await user.click(await screen.findByRole('button', { name: 'Edit homepage' }));
    await user.clear(screen.getByLabelText('Homepage'));
    await user.click(screen.getByRole('button', { name: 'Save homepage' }));
    await waitFor(() => expect(bodies).toContainEqual({ homepage: null }));
    // add an ISSN
    await user.type(screen.getByLabelText('Add an ISSN'), ' 1175-5326 ');
    await user.click(screen.getByRole('button', { name: 'Add ISSN' }));
    await waitFor(() => expect(bodies).toContainEqual({ addIssns: ['1175-5326'] }));
    // remove one, after asking
    await user.click(screen.getByRole('button', { name: 'Remove 1234-5678' }));
    expect(bodies).not.toContainEqual({ removeIssns: ['1234-5678'] });
    await user.click(screen.getByRole('button', { name: 'Yes, remove' }));
    await waitFor(() => expect(bodies).toContainEqual({ removeIssns: ['1234-5678'] }));
  });
  it('anIssnHeldElsewhereNamesTheOtherJournal', async () => {
    useDetail();
    server.use(http.patch('/api/admin/sources/5', () => HttpResponse.json({ sourceId: 42, title: 'Linzer biologische Beiträge' }, { status: 409 })));
    page();
    const user = userEvent.setup();
    await user.type(await screen.findByLabelText('Add an ISSN'), '0253-116X');
    await user.click(screen.getByRole('button', { name: 'Add ISSN' }));
    expect(await screen.findByRole('link', { name: 'Linzer biologische Beiträge' })).toHaveAttribute('href', '/admin/journals/42');
  });
  it('warnsWhenAFollowedJournalHasNothingToHarvestFrom', async () => {
    const bare = (tier: string, routes: unknown[] = [], over = {}) => detail({
      source: { ...detail().source, tier, issns: [], issnL: null, openalexId: null, ...over }, routes });
    const route = (status: string) => ({ id: 1, layer: 'OAI', config: { base: 'https://j.example.org/oai' }, status, origin: 'ADMIN', created: '2026-01-01T00:00:00Z' });
    const alert = /Nothing will be harvested: this journal has no ISSN, no OpenAlex id and no route/;
    useDetail(bare('FOLLOWED'));
    const first = page();
    expect(await screen.findByText(alert)).toBeInTheDocument();
    first.unmount();
    // a usable route, an ISSN, an OpenAlex id or a candidate tier: no warning
    for (const d of [bare('FOLLOWED', [route('PENDING')]), bare('FOLLOWED', [route('ACTIVE')]), bare('FOLLOWED', [], { issns: ['1234-5678'] }),
      bare('FOLLOWED', [], { openalexId: 'S1' }), bare('CANDIDATE')]) {
      useDetail(d);
      const r = page();
      await screen.findByRole('heading', { name: 'Routes' });
      expect(screen.queryByText(alert)).not.toBeInTheDocument();
      r.unmount();
    }
    // a BROKEN route does not count
    useDetail(bare('FOLLOWED', [route('BROKEN')]));
    page();
    expect(await screen.findByText(alert)).toBeInTheDocument();
  });
  it('showsDiscoveryOutcomeAndAddsCandidate', async () => {
    const feed = 'https://j.example.org/feed';
    useDetail(detail({
      source: { ...detail().source, tier: 'FOLLOWED', active: true },
      routes: [{ id: 7, layer: 'FEED', status: 'PAUSED', origin: 'ADMIN', config: { url: 'https://j.example.org/old' } }],
      feedDiscovery: {
        runAt: '2026-12-20T03:00:00Z', outcome: 'UNCONFIRMED',
        candidates: [
          { url: feed, origin: 'page', format: 'RSS 2.0', items: 4, doiShare: 0, abstractShare: 0.5, belongs: { 5: 'NO_EVIDENCE' }, multiJournal: false, recommended: true },
          { url: 'https://j.example.org/old', origin: 'page', format: 'Atom', items: 3, doiShare: 0, abstractShare: 0, belongs: { 5: 'NO_EVIDENCE' }, multiJournal: false, recommended: false },
          { url: 'https://j.example.org/missing', origin: 'guess', items: 0, doiShare: 0, abstractShare: 0, belongs: {}, multiJournal: false, problem: 'HTTP 404 from the feed', recommended: false },
        ],
      },
    }));
    let route: unknown; let discovered = false;
    server.use(
      http.post('/api/admin/sources/5/routes', async ({ request }) => { route = await request.json(); return HttpResponse.json({ id: 9 }, { status: 202 }); }),
      http.post('/api/admin/sources/5/discover-feeds', () => { discovered = true; return HttpResponse.json({ id: 11 }, { status: 202 }); }),
    );
    page();
    const user = userEvent.setup();
    const section = (await screen.findByRole('heading', { name: 'Feed discovery' })).closest('section') as HTMLElement;
    expect(within(section).getByText(/2026-12-20: feeds found, none with evidence that it belongs/)).toBeInTheDocument();
    expect(within(section).getByText(/RSS 2\.0 · 4 items/)).toBeInTheDocument();
    expect(within(section).getByText('HTTP 404 from the feed')).toBeInTheDocument();
    const adds = within(section).getAllByRole('button', { name: 'Add as feed route' });
    expect(adds).toHaveLength(2); // the feed that could not be read gets none
    expect(adds[1]).toBeDisabled(); // the journal has that URL as a route already
    await user.click(adds[0]);
    await waitFor(() => expect(route).toEqual({ layer: 'FEED', config: { url: feed } }));
    await user.click(within(section).getByRole('button', { name: 'Discover now' }));
    await waitFor(() => expect(discovered).toBe(true));
    expect(await within(section).findByText(/Feed discovery is queued/)).toBeInTheDocument();
  });
  it('aPublisherFeedCandidateCannotBeAdded', async () => {
    const pub = 'https://j.example.org/all.rss';
    useDetail(detail({
      source: { ...detail().source, tier: 'FOLLOWED', active: true },
      feedDiscovery: {
        runAt: '2026-12-20T03:00:00Z', outcome: 'UNCONFIRMED',
        candidates: [
          { url: pub, origin: 'page', format: 'RSS 2.0', items: 20, doiShare: 1, abstractShare: 1, belongs: { 5: 'YES' }, multiJournal: true, recommended: false },
        ],
      },
    }));
    page();
    const section = (await screen.findByRole('heading', { name: 'Feed discovery' })).closest('section') as HTMLElement;
    expect(within(section).getByText(/publisher feed/)).toBeInTheDocument();
    expect(within(section).queryByRole('button', { name: 'Add as feed route' })).toBeNull();
  });
  it('showsWhenDiscoveryNeverRan', async () => {
    useDetail();
    page();
    const section = (await screen.findByRole('heading', { name: 'Feed discovery' })).closest('section') as HTMLElement;
    expect(within(section).getByText(/Not run yet/)).toBeInTheDocument();
  });
});

describe('AdminJournalPage aliases', () => {
  it('journalPageListsAliases', async () => {
    useDetail(detail({ aliases: ['S11', 'S12'] }));
    page();
    const line = (await screen.findByText(/OpenAlex aliases/)).closest('p') as HTMLElement;
    expect(within(line).getByRole('link', { name: 'S11' })).toHaveAttribute('href', 'https://openalex.org/S11');
    expect(within(line).getByRole('link', { name: 'S12' })).toHaveAttribute('href', 'https://openalex.org/S12');
  });
  it('showsNoAliasLineWithoutAliases', async () => {
    useDetail(detail({ aliases: [] }));
    page();
    await screen.findByRole('heading', { level: 1 });
    expect(screen.queryByText(/OpenAlex aliases/)).toBeNull();
  });
});

describe('AdminJournalPage merge', () => {
  // the intermediate ids of a typed number (4, 40, 404) are unknown journals; a test's own handlers win
  beforeEach(() => { server.use(http.get('/api/admin/sources/:id', () => HttpResponse.json({ error: 'not found' }, { status: 404 }))); });
  const other = { id: 9, title: 'Revista X (older record)', tier: 'FOLLOWED', active: true, issns: ['8765-4321'], origin: 'MANUAL', openalexId: 'S99',
    publicationStatus: 'ACTIVE', dormant: false, revival: false, signalOrigins: [], routes: {}, registrations: 0 };
  const dup = (id: number, title: string, works: number, over = {}) => ({ id, title, tier: 'CANDIDATE', publicationStatus: 'ACTIVE', issns: [], openalexId: null, homepage: null, works, ...over });
  const useSearch = () => server.use(
    http.get('/api/admin/sources', () => HttpResponse.json({ total: 1, items: [other] })),
    http.get('/api/admin/sources/duplicates', ({ request }) => {
      const t = new URL(request.url).searchParams.get('title') ?? '';
      return HttpResponse.json(t.startsWith('Revista <b>X') ? [{ titleKey: 'revistax', sources: [dup(5, 'Revista <b>X</b>', 12, { issns: ['1234-5678'] }), dup(9, 'Revista X (older record)', 340, { tier: 'FOLLOWED', openalexId: 'S99', issns: ['8765-4321'] })] }] : []);
    }),
  );

  it('mergesIntoAnotherJournal', async () => {
    document.cookie = 'XSRF-TOKEN=tok123';
    useDetail();
    useSearch();
    let body: unknown; let xsrf: string | null = null;
    server.use(http.post('/api/admin/sources/5/merge', async ({ request }) => {
      body = await request.json(); xsrf = request.headers.get('X-XSRF-TOKEN');
      return HttpResponse.json({ id: 77 }, { status: 202 });
    }));
    page();
    const user = userEvent.setup();
    const section = (await screen.findByRole('heading', { name: 'Merge or successor' })).closest('section') as HTMLElement;
    const mergeButton = within(section).getByRole('button', { name: 'Merge…' });
    expect(mergeButton).toBeDisabled();
    await user.type(within(section).getByLabelText(/Journal to merge into/), 'Revista X');
    await user.click(await within(section).findByRole('radio', { name: /Revista X \(older record\)/ }));
    await user.click(mergeButton);
    const dialog = await screen.findByRole('dialog');
    // both journals side by side, with the facts that decide: tier, status, ISSNs, OpenAlex id and works
    const removed = within(dialog).getByRole('group', { name: 'Removed' });
    const kept = within(dialog).getByRole('group', { name: 'Kept' });
    expect(removed).toHaveTextContent('Revista <b>X</b>');
    expect(removed).toHaveTextContent('1234-5678');
    expect(kept).toHaveTextContent('Revista X (older record)');
    expect(kept).toHaveTextContent('8765-4321');
    expect(kept).toHaveTextContent('S99');
    expect(kept).toHaveTextContent("Followed");
    await waitFor(() => expect(removed).toHaveTextContent('12'));
    expect(kept).toHaveTextContent('340');
    expect(within(dialog).getByText(/cannot be undone/)).toBeInTheDocument();
    expect(body).toBeUndefined();
    await user.click(within(dialog).getByRole('button', { name: 'Merge journals' }));
    await waitFor(() => expect(body).toEqual({ into: 9 }));
    expect(xsrf).toBe('tok123');
    expect(await within(dialog).findByText(/Merge queued/)).toBeInTheDocument();
  });

  it('theDialogCanSwapWhichJournalStays', async () => {
    useDetail();
    useSearch();
    let url = '';
    let body: unknown;
    server.use(http.post('/api/admin/sources/:id/merge', async ({ request, params }) => { url = String(params.id); body = await request.json(); return HttpResponse.json({ id: 1 }, { status: 202 }); }));
    page();
    const user = userEvent.setup();
    await user.type(await screen.findByLabelText(/Journal to merge into/), 'Revista X');
    await user.click(await screen.findByRole('radio', { name: /older record/ }));
    await user.click(screen.getByRole('button', { name: 'Merge…' }));
    const dialog = await screen.findByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: /Keep .*Revista <b>X<\/b>.* instead/ }));
    await user.click(within(dialog).getByRole('button', { name: 'Merge journals' }));
    await waitFor(() => expect(body).toEqual({ into: 5 }));
    expect(url).toBe('9');
  });

  it('saysWhyAMergeIsRefused', async () => {
    useDetail();
    useSearch();
    server.use(http.post('/api/admin/sources/5/merge', () => HttpResponse.json({ error: 'a journal cannot merge into itself' }, { status: 400 })));
    page();
    const user = userEvent.setup();
    await user.type(await screen.findByLabelText(/Journal to merge into/), 'Revista X');
    await user.click(await screen.findByRole('radio', { name: /older record/ }));
    await user.click(screen.getByRole('button', { name: 'Merge…' }));
    const dialog = await screen.findByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: 'Merge journals' }));
    expect(await within(dialog).findByText(/cannot be merged into itself/)).toBeInTheDocument();
    expect(within(dialog).getByRole('button', { name: 'Merge journals' })).toBeEnabled();
  });

  it('namesAndLinksTheJournalAQueuedMergeGoesInto', async () => {
    useDetail();
    useSearch();
    server.use(http.post('/api/admin/sources/5/merge', () => HttpResponse.json(
      { error: 'a merge of this journal is already queued', into: 31, taskId: 8 }, { status: 409 })));
    page();
    const user = userEvent.setup();
    await user.type(await screen.findByLabelText(/Journal to merge into/), 'Revista X');
    await user.click(await screen.findByRole('radio', { name: /older record/ }));
    await user.click(screen.getByRole('button', { name: 'Merge…' }));
    const dialog = await screen.findByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: 'Merge journals' }));
    expect(await within(dialog).findByText(/already queued/)).toBeInTheDocument();
    expect(within(dialog).getByRole('link', { name: 'journal 31' })).toHaveAttribute('href', '/admin/journals/31');
  });

  it('aMergedJournalSaysWhereItWent', async () => {
    server.use(http.get('/api/admin/sources/5', () => HttpResponse.json({ mergedInto: 9 }, { status: 404 })));
    page();
    expect(await screen.findByText(/was merged into/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'journal 9' })).toHaveAttribute('href', '/admin/journals/9');
  });

  /** Opens the dialog of source 5 (a CANDIDATE by default) merged into the found journal `target`, whose detail is served too. */
  const openDialog = async (target = other, removed = detail()) => {
    useDetail(removed);
    server.use(
      http.get('/api/admin/sources', () => HttpResponse.json({ total: 1, items: [target] })),
      http.get('/api/admin/sources/duplicates', () => HttpResponse.json([])),
    );
    page();
    const user = userEvent.setup();
    await user.type(await screen.findByLabelText(/Journal to merge into/), 'Revista X');
    await user.click(await screen.findByRole('radio', { name: new RegExp(target.title.replace(/[()]/g, '\\$&')) }));
    await user.click(screen.getByRole('button', { name: 'Merge…' }));
    return { user, dialog: await screen.findByRole('dialog') };
  };
  const removedWith = (over: Record<string, unknown>) => { const d = detail(); return { ...d, source: { ...d.source, ...over } }; };
  const keptLike = (over: Record<string, unknown>) => ({ ...other, issns: ['1234-5678'], openalexId: 'S99', tier: 'FOLLOWED', ...over });

  it('mergeDialogExplainsAlias', async () => {
    const { dialog } = await openDialog(keptLike({}), removedWith({ openalexId: 'S5' }));
    expect(await within(dialog).findByText(
      "The removed journal's OpenAlex source becomes an alias: its works are harvested under the kept journal.")).toBeInTheDocument();
  });

  it('saysNothingOfAnAliasWhenOnlyOneJournalHasAnOpenAlexId', async () => {
    const { dialog } = await openDialog(keptLike({}), removedWith({ openalexId: null }));
    expect(await within(dialog).findByRole('group', { name: 'Kept' })).toHaveTextContent('S99');
    expect(within(dialog).queryByText(/becomes an alias/)).toBeNull();
  });

  it('warnsWhenTheRemovedJournalHasIdentifiersTheKeptLacks', async () => {
    const { dialog } = await openDialog(keptLike({ openalexId: null, issns: [] }), removedWith({ openalexId: 'S5' }));
    expect(await within(dialog).findByText(/has identifiers the kept one lacks/)).toBeInTheDocument();
    // the swap stays available, and the merge is not blocked
    expect(within(dialog).getByRole('button', { name: /Keep .* instead/ })).toBeEnabled();
    expect(within(dialog).getByRole('button', { name: 'Merge journals' })).toBeEnabled();
  });

  it('warnsAboutIssnsOnlyWhenTheKeptJournalHasNone', async () => {
    const { dialog } = await openDialog(keptLike({ openalexId: 'S99', issns: [] }), removedWith({ issns: ['1234-5678'] }));
    expect(await within(dialog).findByText(/has identifiers the kept one lacks/)).toBeInTheDocument();
  });

  it('doesNotWarnForAPrintAndOnlinePairOfIssns', async () => {
    const { dialog } = await openDialog(keptLike({ issns: ['8765-4321'] }), removedWith({ issns: ['1234-5678'] }));
    expect(await within(dialog).findByRole('group', { name: 'Kept' })).toHaveTextContent('8765-4321');
    expect(within(dialog).queryByText(/identifiers the kept one lacks/)).toBeNull();
  });

  it('warnsWhenTheRemovedJournalIsFollowedAndTheKeptOneIsNot', async () => {
    const { dialog } = await openDialog(keptLike({ tier: 'CANDIDATE' }), removedWith({ tier: 'FOLLOWED' }));
    expect(await within(dialog).findByText(/The kept journal is candidate: it will not be harvested or shown publicly\. Promote it first\./)).toBeInTheDocument();
    expect(within(dialog).queryByText(/identifiers the kept one lacks/)).toBeNull();
  });

  it('warnsWhenTheKeptJournalIsInactiveOrCeased', async () => {
    const inactive = await openDialog(keptLike({ active: false }), removedWith({ tier: 'FOLLOWED' }));
    expect(await within(inactive.dialog).findByText(/The kept journal is inactive.*Activate it or change its status first\./)).toBeInTheDocument();
    expect(within(inactive.dialog).queryByText(/Promote it first/)).toBeNull();
  });

  it('warnsWhenTheKeptJournalIsCeased', async () => {
    const { dialog } = await openDialog(keptLike({ publicationStatus: 'CEASED' }), removedWith({ tier: 'FOLLOWED' }));
    expect(await within(dialog).findByText(/The kept journal is CEASED.*Activate it or change its status first\./)).toBeInTheDocument();
  });

  it('showsNoWarningInTheNormalCase', async () => {
    const { dialog } = await openDialog(keptLike({}), removedWith({ tier: 'FOLLOWED' }));
    expect(await within(dialog).findByRole('group', { name: 'Kept' })).toHaveTextContent('S99');
    expect(within(dialog).queryByText(/identifiers the kept one lacks/)).toBeNull();
    expect(within(dialog).queryByText(/The kept journal is/)).toBeNull();
  });

  it('showsTheRoutesOfBothJournals', async () => {
    const { dialog } = await openDialog(keptLike({ routes: { ACTIVE: 2, PENDING: 1 } }), removedWith({ routes: { ACTIVE: 1 } }));
    expect(within(dialog).getByRole('group', { name: 'Removed' })).toHaveTextContent('Routes: 1');
    expect(within(dialog).getByRole('group', { name: 'Kept' })).toHaveTextContent('Routes: 3');
  });

  it('putsTheMergeTargetsInALabelledGroup', async () => {
    useDetail();
    server.use(http.get('/api/admin/sources', () => HttpResponse.json({ total: 1, items: [other] })));
    page();
    await userEvent.setup().type(await screen.findByLabelText(/Journal to merge into/), 'Revista X');
    const group = await screen.findByRole('group', { name: 'The other journal' });
    expect(within(group).getByRole('radio', { name: /older record/ })).toBeInTheDocument();
  });

  describe('continued by', () => {
    const old = (over = {}) => detail({ source: { ...detail().source, tier: 'FOLLOWED', active: true, issns: ['1234-5678', '2982-5164'], ...over } });
    const succ = (over = {}) => ({ ...other, tier: 'FOLLOWED', issns: ['2982-5164', '2982-6799'], ...over });
    const open = async (d = old(), s = succ()) => {
      useDetail(d);
      server.use(http.get('/api/admin/sources', () => HttpResponse.json({ total: 1, items: [s] })));
      const bodies: Record<string, unknown[]> = {};
      server.use(http.patch('/api/admin/sources/:id', async ({ request, params }) => {
        (bodies[String(params.id)] ??= []).push(await request.json());
        return HttpResponse.json(d.source);
      }));
      page();
      const user = userEvent.setup();
      await user.type(await screen.findByLabelText(/Journal to merge into/), 'Revista X');
      await user.click(await screen.findByRole('radio', { name: /older record/ }));
      return { user, bodies };
    };

    it('ceasesThisJournalNamesTheSuccessorAndRemovesTheSharedIssns', async () => {
      const { user, bodies } = await open();
      await user.click(screen.getByRole('button', { name: 'Continued by…' }));
      const dialog = await screen.findByRole('dialog');
      expect(within(dialog).getByRole('group', { name: 'Ceased' })).toHaveTextContent('Revista <b>X</b>');
      expect(within(dialog).getByRole('group', { name: 'Successor' })).toHaveTextContent('older record');
      // only the ISSN both hold is offered, ticked
      expect(within(dialog).getByRole('checkbox', { name: '2982-5164' })).toBeChecked();
      expect(within(dialog).queryByRole('checkbox', { name: '1234-5678' })).toBeNull();
      expect(within(dialog).getByRole('radio', { name: 'Continued under a new title' })).toBeChecked();
      await user.type(within(dialog).getByLabelText('Last issue year'), '2022');
      await user.click(within(dialog).getByRole('button', { name: 'Mark as continued' }));
      await waitFor(() => expect(bodies['5']).toEqual([{ publicationStatus: 'CEASED', ceasedReason: 'TITLE_CHANGE', lastIssueYear: 2022,
        continuedBy: 9, removeIssns: ['2982-5164'] }]));
      expect(bodies['9']).toBeUndefined(); // the successor is followed already
      await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
    });

    it('keepsASharedIssnWhenUnticked', async () => {
      const { user, bodies } = await open();
      await user.click(screen.getByRole('button', { name: 'Continued by…' }));
      const dialog = await screen.findByRole('dialog');
      await user.click(within(dialog).getByRole('checkbox', { name: '2982-5164' }));
      await user.click(within(dialog).getByRole('radio', { name: 'Merged into another journal' }));
      await user.click(within(dialog).getByRole('button', { name: 'Mark as continued' }));
      await waitFor(() => expect(bodies['5']).toEqual([{ publicationStatus: 'CEASED', ceasedReason: 'MERGED', continuedBy: 9 }]));
    });

    it('offersToGiveAnUnfollowedSuccessorTheTier', async () => {
      const { user, bodies } = await open(old(), succ({ tier: 'CANDIDATE' }));
      await user.click(screen.getByRole('button', { name: 'Continued by…' }));
      const dialog = await screen.findByRole('dialog');
      expect(within(dialog).getByRole('checkbox', { name: /Make the successor followed/ })).toBeChecked();
      await user.click(within(dialog).getByRole('button', { name: 'Mark as continued' }));
      await waitFor(() => expect(bodies['9']).toEqual([{ tier: 'FOLLOWED' }]));
      expect(bodies['5']).toHaveLength(1);
    });

    it('warnsWhenTheSuccessorIsInactiveAndPromotesNothing', async () => {
      const { user, bodies } = await open(old(), succ({ tier: 'CANDIDATE', active: false }));
      await user.click(screen.getByRole('button', { name: 'Continued by…' }));
      const dialog = await screen.findByRole('dialog');
      expect(within(dialog).queryByRole('checkbox', { name: /Make the successor/ })).toBeNull();
      expect(within(dialog).getByText(/The successor is inactive/)).toBeInTheDocument();
      await user.click(within(dialog).getByRole('button', { name: 'Mark as continued' }));
      await waitFor(() => expect(bodies['5']).toHaveLength(1));
      expect(bodies['9']).toBeUndefined();
    });

    it('refusesABadYearWithoutCalling', async () => {
      const { user, bodies } = await open();
      await user.click(screen.getByRole('button', { name: 'Continued by…' }));
      const dialog = await screen.findByRole('dialog');
      await user.type(within(dialog).getByLabelText('Last issue year'), '1799');
      expect(within(dialog).getByRole('button', { name: 'Mark as continued' })).toBeDisabled();
      expect(bodies['5']).toBeUndefined();
    });

    it('aCeasedJournalChangesItsSuccessorKeepingReasonAndYear', async () => {
      const ceased = old({ publicationStatus: 'CEASED' });
      const { user, bodies } = await open({ ...ceased, ceasedReason: 'MERGED', lastIssueYear: 2019, continuedBy: { id: 8, title: 'Old successor' } } as never);
      await user.click(screen.getByRole('button', { name: 'Change successor…' }));
      const dialog = await screen.findByRole('dialog');
      expect(within(dialog).getByRole('radio', { name: 'Merged into another journal' })).toBeChecked();
      expect(within(dialog).getByLabelText('Last issue year')).toHaveValue('2019');
      await user.click(within(dialog).getByRole('button', { name: 'Mark as continued' }));
      await waitFor(() => expect(bodies['5']).toEqual([{ publicationStatus: 'CEASED', ceasedReason: 'MERGED', lastIssueYear: 2019,
        continuedBy: 9, removeIssns: ['2982-5164'] }]));
    });
  });

  it('saysWhenAnIdSearchFindsNothing', async () => {
    useDetail();
    server.use(
      http.get('/api/admin/sources/404', () => HttpResponse.json({ error: 'not found' }, { status: 404 })),
      http.get('/api/admin/sources/405', () => HttpResponse.json({ mergedInto: 9 }, { status: 404 })),
    );
    page();
    const user = userEvent.setup();
    const input = await screen.findByLabelText(/Journal to merge into/);
    await user.type(input, '404');
    expect(await screen.findByText(/No journal with id 404/)).toBeInTheDocument();
    await user.clear(input);
    await user.type(input, '405');
    expect(await screen.findByText(/Journal 405 was merged into/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'journal 9' })).toHaveAttribute('href', '/admin/journals/9');
  });

  describe('refusals', () => {
    const refuse = async (status: number, body: unknown) => {
      useDetail();
      useSearch();
      server.use(http.post('/api/admin/sources/5/merge', () => HttpResponse.json(body as object, { status })));
      page();
      const user = userEvent.setup();
      await user.type(await screen.findByLabelText(/Journal to merge into/), 'Revista X');
      await user.click(await screen.findByRole('radio', { name: /older record/ }));
      await user.click(screen.getByRole('button', { name: 'Merge…' }));
      const dialog = await screen.findByRole('dialog');
      await user.click(within(dialog).getByRole('button', { name: 'Merge journals' }));
      return dialog;
    };
    it('400', async () => {
      expect(await within(await refuse(400, { status: 400 })).findByText(/cannot be merged into itself/)).toBeInTheDocument();
    });
    it('plain404', async () => {
      expect(await within(await refuse(404, { error: 'x' })).findByText(/does not exist any more/)).toBeInTheDocument();
    });
    it('404MergedInto', async () => {
      const dialog = await refuse(404, { mergedInto: 31 });
      expect(await within(dialog).findByText(/was merged into/)).toBeInTheDocument();
      expect(within(dialog).getByRole('link', { name: 'journal 31' })).toHaveAttribute('href', '/admin/journals/31');
    });
    it('409TargetQueuedToBeMergedAway', async () => {
      const dialog = await refuse(409, { error: 'the target is queued to be merged', into: 44, taskId: 3 });
      expect(await within(dialog).findByText(/is itself queued to be merged into/)).toBeInTheDocument();
      expect(within(dialog).getByRole('link', { name: 'journal 44' })).toHaveAttribute('href', '/admin/journals/44');
    });
  });
  describe('collections', () => {
    const member = (slug: string, title: string, kind: 'CURATED' | 'DOMAIN', origin: string) => ({ slug, title, kind, origin });
    const curated = [
      { slug: 'zobodat', kind: 'CURATED', title: 'ZOBODAT', journals: 3, titleSetByAdmin: false },
      { slug: 'zoo-mags', kind: 'CURATED', title: 'Zoo magazines', journals: 1, titleSetByAdmin: false },
    ];
    beforeEach(() => { server.use(http.get('/api/admin/collections', () => HttpResponse.json(curated))); });
    it('listsTheCollectionsWithoutRemovalForADomainOne', async () => {
      useDetail(detail({ collections: [member('zobodat', 'ZOBODAT', 'CURATED', 'RULE'), member('springer-com', 'springer.com', 'DOMAIN', 'DOMAIN')] }));
      page();
      const section = await screen.findByRole('region', { name: 'Collections' });
      expect(within(section).getByText('ZOBODAT')).toBeInTheDocument();
      expect(within(section).getByText(/added by a rule/)).toBeInTheDocument();
      expect(within(section).getByText('springer.com')).toBeInTheDocument();
      expect(within(section).getByRole('button', { name: 'Remove from ZOBODAT' })).toBeInTheDocument();
      expect(within(section).queryByRole('button', { name: 'Remove from springer.com' })).toBeNull();
      expect(within(section).getByText(/follows the journal.s website/)).toBeInTheDocument();
    });
    it('saysWhenItIsInNone', async () => {
      useDetail(detail({ collections: [] }));
      page();
      expect(await within(await screen.findByRole('region', { name: 'Collections' })).findByText('In no collection.')).toBeInTheDocument();
    });
    it('addsItToACollectionItIsNotInYet', async () => {
      let first = true;
      server.use(http.get('/api/admin/sources/5', () => HttpResponse.json(detail({ collections: first ? [member('zobodat', 'ZOBODAT', 'CURATED', 'ADMIN')] : [] }))));
      const added: string[] = [];
      server.use(http.post('/api/admin/collections/:slug/members/:id', ({ params }) => {
        added.push(`${params.slug}/${params.id}`);
        return new HttpResponse(null, { status: 204 });
      }));
      page();
      const section = await screen.findByRole('region', { name: 'Collections' });
      const select = await within(section).findByLabelText('Add to a collection');
      // the one it is in is not offered
      expect(within(select).queryByRole('option', { name: 'ZOBODAT' })).toBeNull();
      first = false;
      const user = userEvent.setup();
      await user.selectOptions(select, 'Zoo magazines');
      await user.click(within(section).getByRole('button', { name: 'Add to collection' }));
      await waitFor(() => expect(added).toEqual(['zoo-mags/5']));
    });
    it('removesItAfterAskingAndSaysAnExclusionStays', async () => {
      useDetail(detail({ collections: [member('zobodat', 'ZOBODAT', 'CURATED', 'ZOBODAT')] }));
      const removed: string[] = [];
      server.use(http.delete('/api/admin/collections/:slug/members/:id', ({ params }) => {
        removed.push(`${params.slug}/${params.id}`);
        return new HttpResponse(null, { status: 204 });
      }));
      page();
      const user = userEvent.setup();
      const section = await screen.findByRole('region', { name: 'Collections' });
      await user.click(within(section).getByRole('button', { name: 'Remove from ZOBODAT' }));
      expect(removed).toHaveLength(0);
      expect(within(section).getByText(/It will not be re-added automatically/)).toBeInTheDocument();
      await user.click(within(section).getByRole('button', { name: 'Yes, remove' }));
      await waitFor(() => expect(removed).toEqual(['zobodat/5']));
    });
  });
  describe('zobodat series', () => {
    const series = (over = {}) => ({
      seriesId: 990101, title: 'Carinthia II', url: 'https://www.zobodat.at/publikation_series.php?id=990101', sourceId: 5,
      volumes: 4, years: [2021, 2020, 2018], newestYear: 2021, oldestYear: 2018, outcome: 'ISSN', ceaseProposed: false,
      readAt: '2026-12-20T03:00:00Z', error: null, ...over,
    });
    it('showsNothingForAJournalWithoutASeries', async () => {
      useDetail(detail({ zobodatSeries: [] }));
      page();
      await screen.findByRole('heading', { level: 1 });
      expect(screen.queryByRole('region', { name: 'ZOBODAT' })).toBeNull();
    });
    it('showsTheSeriesWithItsLinkAndVolumeYears', async () => {
      useDetail(detail({ zobodatSeries: [series()] }));
      page();
      const section = await screen.findByRole('region', { name: 'ZOBODAT' });
      expect(within(section).getByRole('link', { name: /Series 990101/ }))
        .toHaveAttribute('href', 'https://www.zobodat.at/publikation_series.php?id=990101');
      expect(within(section).getByText(/Carinthia II/)).toBeInTheDocument();
      expect(within(section).getByText(/4 volumes/)).toBeInTheDocument();
      expect(within(section).getByText(/2021, 2020, 2018/)).toBeInTheDocument();
      expect(within(section).getByText(/found by ISSN/)).toBeInTheDocument();
    });
    it('movesTheSeriesToAnotherJournalAfterAsking', async () => {
      useDetail(detail({ zobodatSeries: [series()] }));
      let body: unknown;
      server.use(http.put('/api/admin/sources/5/zobodat-series', async ({ request }) => {
        body = await request.json();
        return HttpResponse.json(series({ sourceId: 77 }));
      }));
      page();
      const user = userEvent.setup();
      const section = await screen.findByRole('region', { name: 'ZOBODAT' });
      expect(within(section).getByRole('button', { name: 'Move series…' })).toBeDisabled();
      await user.type(within(section).getByLabelText('Move to journal (id)'), '77');
      await user.click(within(section).getByRole('button', { name: 'Move series…' }));
      expect(body).toBeUndefined();
      await user.click(within(section).getByRole('button', { name: 'Yes, move' }));
      await waitFor(() => expect(body).toEqual({ seriesId: 990101, action: 'MOVE', targetId: 77 }));
    });
    it('detachesTheSeriesAfterAsking', async () => {
      useDetail(detail({ zobodatSeries: [series()] }));
      let body: unknown;
      server.use(http.put('/api/admin/sources/5/zobodat-series', async ({ request }) => {
        body = await request.json();
        return HttpResponse.json(series({ sourceId: null }));
      }));
      page();
      const user = userEvent.setup();
      const section = await screen.findByRole('region', { name: 'ZOBODAT' });
      await user.click(within(section).getByRole('button', { name: 'Detach series…' }));
      expect(body).toBeUndefined();
      expect(within(section).getByText(/The journal and its works stay/)).toBeInTheDocument();
      expect(within(section).getByText(/will not map or read the series again/)).toBeInTheDocument();
      await user.click(within(section).getByRole('button', { name: 'Yes, detach' }));
      await waitFor(() => expect(body).toEqual({ seriesId: 990101, action: 'DETACH' }));
    });
    it('releasesAPinnedSeries', async () => {
      useDetail(detail({ zobodatSeries: [series({ adminSet: true })] }));
      let body: unknown;
      server.use(http.put('/api/admin/sources/5/zobodat-series', async ({ request }) => {
        body = await request.json();
        return HttpResponse.json(series({ adminSet: false }));
      }));
      page();
      const section = await screen.findByRole('region', { name: 'ZOBODAT' });
      expect(within(section).getByText(/fixed here by an admin/)).toBeInTheDocument();
      await userEvent.setup().click(within(section).getByRole('button', { name: 'Release series' }));
      await waitFor(() => expect(body).toEqual({ seriesId: 990101, action: 'RESET' }));
    });
    it('offersNoReleaseForASeriesNoAdminFixed', async () => {
      useDetail(detail({ zobodatSeries: [series()] }));
      page();
      const section = await screen.findByRole('region', { name: 'ZOBODAT' });
      expect(within(section).queryByRole('button', { name: 'Release series' })).toBeNull();
    });
    it('saysWhyAMoveWasRefused', async () => {
      useDetail(detail({ zobodatSeries: [series()] }));
      server.use(http.put('/api/admin/sources/5/zobodat-series', () => HttpResponse.json({ message: 'no journal 9 to move the series to' }, { status: 400 })));
      page();
      const user = userEvent.setup();
      const section = await screen.findByRole('region', { name: 'ZOBODAT' });
      await user.type(within(section).getByLabelText('Move to journal (id)'), '9');
      await user.click(within(section).getByRole('button', { name: 'Move series…' }));
      await user.click(within(section).getByRole('button', { name: 'Yes, move' }));
      expect(await within(section).findByRole('alert')).toBeInTheDocument();
    });
  });
});
