import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import type { AdminCollection, AdminCollectionDetail } from '../../api';
import { AdminCollectionsPage } from './AdminCollectionsPage';
import { renderApp } from '../../test/render';
import { server } from '../../test/server';

const coll = (over: Partial<AdminCollection>): AdminCollection => ({
  slug: 'zobodat', kind: 'CURATED', title: 'ZOBODAT', description: 'Series ZOBODAT hosts', homepage: 'https://www.zobodat.at',
  titleSetByAdmin: false, journals: 2, ...over,
});
const detail = (over: Partial<AdminCollectionDetail>): AdminCollectionDetail => ({
  ...coll({}), journalIds: [11, 12], rules: ['zobodat.at'], exclusions: [14], ...over,
});
const journal = (id: number, title: string) => ({
  id, title, tier: 'FOLLOWED', active: true, issns: [], origin: 'DOAJ', publicationStatus: 'ACTIVE', dormant: false,
  revival: false, signalOrigins: [], routes: {}, registrations: 0,
});

const springer = coll({ slug: 'springer-com', kind: 'DOMAIN', domain: 'springer.com', title: 'springer.com', description: null, homepage: null, journals: 5 });

function useList(list: AdminCollection[] = [coll({}), springer]) {
  server.use(http.get('/api/admin/collections', () => HttpResponse.json(list)));
}
function useDetails(d: Record<string, AdminCollectionDetail>) {
  server.use(http.get('/api/admin/collections/:slug', ({ params }) => {
    const x = d[String(params.slug)];
    return x ? HttpResponse.json(x) : new HttpResponse(null, { status: 404 });
  }));
}

describe('AdminCollectionsPage', () => {
  it('listsTheCollectionsWithKindAndPublicJournals', async () => {
    useList();
    renderApp(<AdminCollectionsPage />, '/admin/collections');
    const rows = await screen.findAllByTestId('collection-row');
    expect(rows).toHaveLength(2);
    expect(within(rows[0]).getByText('ZOBODAT')).toBeInTheDocument();
    expect(within(rows[0]).getByText('zobodat', { exact: true })).toBeInTheDocument();
    expect(within(rows[0]).getByText('Curated')).toBeInTheDocument();
    expect(within(rows[1]).getByText('Website')).toBeInTheDocument();
    expect(within(rows[1]).getByText('5')).toBeInTheDocument();
  });

  it('createsACuratedCollection', async () => {
    useList([]);
    let body: unknown; let created = false;
    server.use(
      http.post('/api/admin/collections', async ({ request }) => {
        body = await request.json();
        created = true;
        return HttpResponse.json(detail({ slug: 'zoo-mags', title: 'Zoo magazines' }), { status: 201 });
      }),
    );
    renderApp(<AdminCollectionsPage />, '/admin/collections');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'New collection' }));
    await user.type(screen.getByLabelText('Slug'), 'zoo-mags');
    await user.type(screen.getByLabelText('Title'), 'Zoo magazines');
    await user.type(screen.getByLabelText('Description'), 'Magazines on animals');
    await user.type(screen.getByLabelText('Homepage'), 'https://zoo.example.org');
    await user.click(screen.getByRole('button', { name: 'Create' }));
    await waitFor(() => expect(created).toBe(true));
    expect(body).toEqual({ slug: 'zoo-mags', title: 'Zoo magazines', description: 'Magazines on animals', homepage: 'https://zoo.example.org' });
  });

  it('saysTheSlugIsTakenOn409', async () => {
    useList([]);
    server.use(http.post('/api/admin/collections', () => HttpResponse.json({ error: 'taken' }, { status: 409 })));
    renderApp(<AdminCollectionsPage />, '/admin/collections');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'New collection' }));
    await user.type(screen.getByLabelText('Slug'), 'zobodat');
    await user.type(screen.getByLabelText('Title'), 'X');
    await user.click(screen.getByRole('button', { name: 'Create' }));
    expect(await screen.findByText(/slug is taken/)).toBeInTheDocument();
  });

  it('editsTheTitleDescriptionAndHomepageButNotTheSlug', async () => {
    useList();
    let body: unknown; let url = '';
    server.use(http.patch('/api/admin/collections/:slug', async ({ request, params }) => {
      body = await request.json(); url = String(params.slug);
      return HttpResponse.json(detail({}));
    }));
    renderApp(<AdminCollectionsPage />, '/admin/collections');
    const user = userEvent.setup();
    const row = (await screen.findAllByTestId('collection-row'))[0];
    await user.click(within(row).getByRole('button', { name: 'Edit' }));
    expect(screen.queryByLabelText('Slug')).toBeNull();
    const title = screen.getByLabelText('Title');
    await user.clear(title);
    await user.type(title, 'ZOBODAT series');
    await user.clear(screen.getByLabelText('Homepage'));
    await user.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(body).toBeDefined());
    expect(url).toBe('zobodat');
    expect(body).toEqual({ title: 'ZOBODAT series', description: 'Series ZOBODAT hosts', homepage: null });
  });

  it('editsADomainCollectionsTitleAndDescriptionOnly', async () => {
    useList();
    let body: unknown;
    server.use(http.patch('/api/admin/collections/springer-com', async ({ request }) => {
      body = await request.json();
      return HttpResponse.json(detail({ slug: 'springer-com', kind: 'DOMAIN' }));
    }));
    renderApp(<AdminCollectionsPage />, '/admin/collections');
    const user = userEvent.setup();
    const row = (await screen.findAllByTestId('collection-row'))[1];
    await user.click(within(row).getByRole('button', { name: 'Edit' }));
    expect(screen.queryByLabelText('Homepage')).toBeNull();
    await user.type(screen.getByLabelText('Description'), 'Springer journals');
    await user.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(body).toBeDefined());
    expect(body).toEqual({ title: 'springer.com', description: 'Springer journals' });
  });

  it('deletesACuratedCollectionAfterAsking', async () => {
    useList([coll({ slug: 'pubs', title: 'Publishers' }), springer]);
    const deleted: string[] = [];
    server.use(http.delete('/api/admin/collections/:slug', ({ params }) => {
      deleted.push(String(params.slug));
      return new HttpResponse(null, { status: 204 });
    }));
    renderApp(<AdminCollectionsPage />, '/admin/collections');
    const user = userEvent.setup();
    const rows = await screen.findAllByTestId('collection-row');
    await user.click(within(rows[0]).getByRole('button', { name: 'Delete' }));
    expect(deleted).toHaveLength(0); // asks first
    expect(within(rows[0]).getByText(/members, rules and follows go with it/)).toBeInTheDocument();
    await user.click(within(rows[0]).getByRole('button', { name: 'Yes, delete' }));
    await waitFor(() => expect(deleted).toEqual(['pubs']));
  });

  it('neverOffersToDeleteTheZobodatOrAWebsiteCollection', async () => {
    useList();
    const deleted: string[] = [];
    server.use(http.delete('/api/admin/collections/:slug', ({ params }) => {
      deleted.push(String(params.slug));
      return new HttpResponse(null, { status: 409 });
    }));
    renderApp(<AdminCollectionsPage />, '/admin/collections');
    const rows = await screen.findAllByTestId('collection-row');
    const zobodat = within(rows[0]).getByRole('button', { name: /^Delete: The ZOBODAT collection cannot be deleted/ });
    expect(zobodat).toBeDisabled();
    const website = within(rows[1]).getByRole('button', { name: /^Delete: A website collection cannot be deleted/ });
    expect(website).toBeDisabled();
    expect(website).toHaveAttribute('title', expect.stringMatching(/nightly rebuild creates it again/));
    expect(deleted).toHaveLength(0);
  });

  it('queuesTheRebuild', async () => {
    useList();
    let posted = false;
    server.use(http.post('/api/admin/collections/rebuild', () => { posted = true; return HttpResponse.json({ id: 9 }, { status: 202 }); }));
    renderApp(<AdminCollectionsPage />, '/admin/collections');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Rebuild domain collections' }));
    await waitFor(() => expect(posted).toBe(true));
    expect(await screen.findByText(/rebuild is queued/)).toBeInTheDocument();
  });

  it('editsTheRulesOfACuratedCollection', async () => {
    useList();
    useDetails({ zobodat: detail({}) });
    server.use(http.get('/api/admin/sources', () => HttpResponse.json({ total: 2, items: [journal(11, 'Linzer Berichte'), journal(12, 'Wiener Annalen')] })));
    let body: unknown;
    server.use(http.put('/api/admin/collections/zobodat/rules', async ({ request }) => {
      body = await request.json();
      return HttpResponse.json({ rules: ['zobodat.at', 'biodiversitylibrary.org'] });
    }));
    renderApp(<AdminCollectionsPage />, '/admin/collections');
    const user = userEvent.setup();
    const row = (await screen.findAllByTestId('collection-row'))[0];
    await user.click(within(row).getByRole('button', { name: 'Members' }));
    const rules = await screen.findByLabelText('Website domains, one per line');
    expect(rules).toHaveValue('zobodat.at');
    await user.type(rules, '{Enter}biodiversitylibrary.org');
    await user.click(screen.getByRole('button', { name: 'Save rules' }));
    await waitFor(() => expect(body).toBeDefined());
    expect(body).toEqual(['zobodat.at', 'biodiversitylibrary.org']);
    expect(await screen.findByText(/rebuild is queued/)).toBeInTheDocument();
  });

  it('listsMembersAddsAndRemovesWithAWarningAboutExclusion', async () => {
    useList();
    useDetails({ zobodat: detail({}) });
    const asked: string[] = [];
    server.use(
      http.get('/api/admin/sources', ({ request }) => {
        const p = new URL(request.url).searchParams;
        asked.push(p.toString());
        if (p.get('collection') === 'zobodat') {
          return HttpResponse.json({ total: 2, items: [journal(11, 'Linzer Berichte'), journal(12, 'Wiener Annalen')] });
        }
        return HttpResponse.json({ total: 1, items: [journal(13, 'Salzburger Hefte')] });
      }),
    );
    const added: string[] = []; const removed: string[] = [];
    server.use(
      http.post('/api/admin/collections/zobodat/members/:id', ({ params }) => { added.push(String(params.id)); return new HttpResponse(null, { status: 204 }); }),
      http.delete('/api/admin/collections/zobodat/members/:id', ({ params }) => { removed.push(String(params.id)); return new HttpResponse(null, { status: 204 }); }),
    );
    renderApp(<AdminCollectionsPage />, '/admin/collections');
    const user = userEvent.setup();
    await user.click(within((await screen.findAllByTestId('collection-row'))[0]).getByRole('button', { name: 'Members' }));
    const members = await screen.findByRole('region', { name: 'Members of ZOBODAT' });
    expect(await within(members).findByRole('link', { name: 'Linzer Berichte' })).toHaveAttribute('href', '/admin/journals/11');
    expect(within(members).getByText(/Excluded:/)).toBeInTheDocument();
    expect(within(members).getByRole('link', { name: 'journal 14' })).toHaveAttribute('href', '/admin/journals/14');
    // add by a search
    await user.type(within(members).getByLabelText('Add a journal (id or title)'), 'Salz');
    await user.click(await within(members).findByRole('button', { name: 'Add Salzburger Hefte' }));
    await waitFor(() => expect(added).toEqual(['13']));
    // remove asks first and says what an exclusion means
    await user.click(within(members).getByRole('button', { name: 'Remove Wiener Annalen' }));
    expect(removed).toHaveLength(0);
    expect(within(members).getByText(/It will not be re-added automatically/)).toBeInTheDocument();
    await user.click(within(members).getByRole('button', { name: 'Yes, remove' }));
    await waitFor(() => expect(removed).toEqual(['12']));
  });

  it('showsNoMemberEditingForADomainCollection', async () => {
    useList();
    useDetails({ 'springer-com': detail({ slug: 'springer-com', kind: 'DOMAIN', domain: 'springer.com', title: 'springer.com', journalIds: [21], rules: [], exclusions: [] }) });
    server.use(http.get('/api/admin/sources', () => HttpResponse.json({ total: 1, items: [journal(21, 'Nature Plants')] })));
    renderApp(<AdminCollectionsPage />, '/admin/collections');
    const user = userEvent.setup();
    await user.click(within((await screen.findAllByTestId('collection-row'))[1]).getByRole('button', { name: 'Members' }));
    const members = await screen.findByRole('region', { name: 'Members of springer.com' });
    expect(await within(members).findByRole('link', { name: 'Nature Plants' })).toBeInTheDocument();
    expect(within(members).queryByLabelText('Add a journal (id or title)')).toBeNull();
    expect(within(members).queryByRole('button', { name: /^Remove/ })).toBeNull();
    expect(within(members).queryByLabelText('Website domains, one per line')).toBeNull();
    expect(within(members).getByText(/follow the websites of the journals/)).toBeInTheDocument();
  });
});
