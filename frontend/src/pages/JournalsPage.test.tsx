import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { Link } from 'react-router-dom';
import { JournalsPage } from './JournalsPage';
import { renderApp } from '../test/render';
import { server } from '../test/server';

const item = (id: number, title: string, over = {}) => ({
  id, title, level: 'TAXONOMIC', subfields: [], taxgroups: [], codes: [], worksPerYear: 120, ...over,
});

describe('JournalsPage', () => {
  it('listsJournalsWithBadgesAndLinks', async () => {
    server.use(http.get('/api/sources', () => HttpResponse.json({
      total: 2, limit: 50, offset: 0, results: [item(7, 'Zootaxa', { oaModel: 'DIAMOND' }), item(8, 'Nature', { level: 'SPECIES' })],
    })));
    renderApp(<JournalsPage />, '/journals');
    const link = await screen.findByRole('link', { name: 'Zootaxa' });
    expect(link).toHaveAttribute('href', '/source/7');
    expect(screen.getAllByText(/Species/).length).toBeGreaterThan(0);
    expect(screen.getAllByText(/120 papers a year/)).toHaveLength(2);
    expect(screen.getByText(/Diamond/)).toBeInTheDocument();
    expect(screen.queryByText(/DIAMOND/)).toBeNull();
  });

  it('journalsPageFiltersByLevel', async () => {
    const seen: URLSearchParams[] = [];
    server.use(http.get('/api/sources', ({ request }) => {
      seen.push(new URL(request.url).searchParams);
      return HttpResponse.json({ total: 1, limit: 50, offset: 0, results: [item(7, 'Zootaxa')] });
    }));
    renderApp(<JournalsPage />, '/journals');
    await screen.findByRole('link', { name: 'Zootaxa' });
    expect(seen[0].has('level')).toBe(false); // All sends no level: an empty one is a 400
    const level = screen.getByRole('radiogroup', { name: 'Level' });
    expect(within(level).getAllByRole('radio').map((r) => (r as HTMLInputElement).value)).toEqual(['ALL', 'TAXONOMIC', 'SPECIES', 'BROAD']);
    expect(within(level).getByLabelText('All')).toBeChecked();
    await userEvent.click(within(level).getByLabelText('Broad'));
    await waitFor(() => expect(seen.at(-1)?.get('level')).toBe('BROAD'));
    expect(screen.getByTestId('location')).toHaveTextContent('level=BROAD');
    await userEvent.click(within(level).getByLabelText('All'));
    await waitFor(() => expect(seen.at(-1)?.has('level')).toBe(false));
    expect(screen.getByTestId('location')).not.toHaveTextContent('level=');
  });

  it('sendsTitleAndTypeFiltersAndPaging', async () => {
    const seen: string[] = [];
    server.use(http.get('/api/sources', ({ request }) => {
      seen.push(new URL(request.url).search);
      return HttpResponse.json({ total: 120, limit: 50, offset: 0, results: [item(7, 'Zootaxa')] });
    }));
    renderApp(<JournalsPage />, '/journals');
    await screen.findByRole('link', { name: 'Zootaxa' });
    const user = userEvent.setup();
    await user.type(screen.getByLabelText('Title'), 'zoo');
    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent('q=zoo'));
    expect(screen.queryByLabelText('Tier')).toBeNull(); // every listed journal is followed
    await user.click(screen.getByLabelText('Species'));
    await user.click(await screen.findByRole('button', { name: '2' }));
    await waitFor(() => expect(seen.at(-1)).toContain('offset=50'));
    const last = new URLSearchParams(seen.at(-1));
    expect(last.get('q')).toBe('zoo');
    expect(last.has('tier')).toBe(false);
    expect(last.get('level')).toBe('SPECIES');
    expect(last.get('limit')).toBe('50');
  });

  it('readsFiltersFromTheUrl', async () => {
    let search = '';
    server.use(http.get('/api/sources', ({ request }) => {
      search = new URL(request.url).search;
      return HttpResponse.json({ total: 0, limit: 50, offset: 0, results: [] });
    }));
    renderApp(<JournalsPage />, '/journals?q=bio&level=BROAD');
    expect(await screen.findByText('No journals match.')).toBeInTheDocument();
    expect(search).toContain('q=bio');
    expect(search).toContain('level=BROAD');
  });

  it('theTitleFieldFollowsTheAddressButKeepsWhatIsBeingTyped', async () => {
    server.use(http.get('/api/sources', () => HttpResponse.json({ total: 1, limit: 50, offset: 0, results: [item(7, 'Zootaxa')] })));
    renderApp(<><JournalsPage /><Link to="/journals">Journals</Link></>, '/journals?q=zoo');
    const user = userEvent.setup();
    const field = screen.getByLabelText('Title');
    expect(field).toHaveValue('zoo');
    await user.type(field, 't');
    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent('q=zoot'));
    await user.type(field, 'axa');
    expect(field).toHaveValue('zootaxa');
    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent('q=zootaxa'));
    await user.click(screen.getByRole('link', { name: 'Journals' }));
    await waitFor(() => expect(field).toHaveValue(''));
    // and the emptied field does not bring the old filter back
    await new Promise((r) => { setTimeout(r, 400); });
    expect(screen.getByTestId('location')).toHaveTextContent(/^\/journals$/);
  });

  it('showsRegisterButtonAndCeasedBadge', async () => {
    server.use(
      http.get('/api/me', () => HttpResponse.json({ id: 1, timeZone: 'UTC', digestFrequency: 'DAILY', digestWeekday: 1, digestHour: 7, created: '2026-01-01T00:00:00Z' })),
      http.get('/api/sources', () => HttpResponse.json({
        total: 2, limit: 50, offset: 0,
        results: [
          item(7, 'Zootaxa', { publicationStatus: 'ACTIVE' }),
          item(8, 'Old Journal', { publicationStatus: 'CEASED', lastIssueYear: 2015, continuedBy: { id: 7, title: 'Zootaxa' } }),
        ],
      })));
    renderApp(<JournalsPage />, '/journals');
    expect(await screen.findByRole('button', { name: 'Register a journal' })).toBeInTheDocument();
    expect(await screen.findByText(/Ceased publication · last issue 2015/)).toBeInTheDocument();
    expect(screen.getAllByText(/Ceased publication/)).toHaveLength(1);
    expect(screen.getByText(/Continued as/).querySelector('a')).toHaveAttribute('href', '/source/7');
  });

  it('signedOutRegisterLinksToSignIn', async () => {
    server.use(http.get('/api/sources', () => HttpResponse.json({ total: 0, limit: 50, offset: 0, results: [] })));
    renderApp(<JournalsPage />, '/journals');
    expect(await screen.findByRole('link', { name: 'Register a journal' })).toHaveAttribute('href', '/signin?next=%2Fjournals');
  });

  it('offersACollectionSelectOnlyWhenCollectionsExist', async () => {
    const seen: URLSearchParams[] = [];
    server.use(http.get('/api/sources', ({ request }) => {
      seen.push(new URL(request.url).searchParams);
      return HttpResponse.json({ total: 1, limit: 50, offset: 0, results: [item(7, 'Zootaxa')] });
    }));
    const first = renderApp(<JournalsPage />, '/journals');
    await screen.findByRole('link', { name: 'Zootaxa' });
    expect(screen.queryByLabelText('Collection')).toBeNull(); // none to choose from: no select
    expect(screen.queryByText(/^Collections:/)).toBeNull();
    first.unmount();

    const col = (slug: string, kind: string, title: string) => ({ slug, kind, domain: null, title, description: null, homepage: null, journals: 3 });
    server.use(http.get('/api/collections', () => HttpResponse.json([
      col('zobodat', 'CURATED', 'ZOBODAT'), col('springer-com', 'DOMAIN', 'springer.com'),
    ])));
    renderApp(<JournalsPage />, '/journals');
    const select = await screen.findByLabelText('Collection');
    const groups = Array.from(select.querySelectorAll('optgroup'));
    expect(groups.map((g) => g.label)).toEqual(['Collections', 'Websites']);
    expect(within(groups[0] as HTMLElement).getByRole('option', { name: 'ZOBODAT' })).toHaveValue('zobodat');
    expect(within(groups[1] as HTMLElement).getByRole('option', { name: 'springer.com' })).toHaveValue('springer-com');
    // a standing line of the curated collections, without a selection; websites only through the select
    expect(screen.getByText(/^Collections:/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'ZOBODAT' })).toHaveAttribute('href', '/collection/zobodat');
    expect(screen.queryByRole('link', { name: 'springer.com' })).toBeNull();
    expect(seen.every((p) => !p.has('collection'))).toBe(true); // no empty collection= is sent
    await userEvent.selectOptions(select, 'zobodat');
    await waitFor(() => expect(seen.at(-1)?.get('collection')).toBe('zobodat'));
    expect(screen.getByTestId('location')).toHaveTextContent('collection=zobodat');
    await userEvent.selectOptions(select, '');
    await waitFor(() => expect(seen.at(-1)?.has('collection')).toBe(false));
  });
});

