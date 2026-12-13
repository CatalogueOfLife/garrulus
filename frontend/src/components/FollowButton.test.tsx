import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { FollowButton } from './FollowButton';
import { server, meBody } from '../test/server';
import { renderApp } from '../test/render';

const signedIn = http.get('/api/me', () => HttpResponse.json(meBody));
const sub = (over: object = {}) => ({
  id: 5, type: 'TAXON', target: 'T1', label: 'Carabus', mainSubjectOnly: true, newNamesOnly: false,
  includeAbstractOnly: true, includeReferences: false, filters: {}, sinceYear: null, paused: false,
  feedUrl: 'http://x/feeds/s/tok.atom', created: '2026-11-16T00:00:00Z', ...over,
});

describe('FollowButton', () => {
  it('taxgroupFollowIsAlwaysMainSubject', async () => {
    server.use(signedIn, http.get('/api/me/subscriptions', () => HttpResponse.json([])));
    renderApp(<FollowButton type="TAXGROUP" target="Arthropods" label="Arthropods" />);
    await userEvent.click(await screen.findByRole('button', { name: 'Follow' }));
    const box = await screen.findByLabelText('Only main subject');
    expect(box).toBeChecked();
    expect(box).toBeDisabled();
  });

  it('signedOutGoesToSignIn', async () => {
    renderApp(<FollowButton type="TAXON" target="T1" label="Carabus" />, '/taxon/T1?x=1');
    const link = await screen.findByRole('link', { name: 'Follow' });
    expect(link).toHaveAttribute('href', '/signin?next=' + encodeURIComponent('/taxon/T1?x=1'));
  });

  it('createsWithDefaultsAndSinceYear', async () => {
    let body: Record<string, unknown> | null = null;
    document.cookie = 'XSRF-TOKEN=x1; path=/';
    server.use(
      signedIn,
      http.get('/api/me/subscriptions', () => HttpResponse.json([])),
      http.post('/api/me/subscriptions', async ({ request }) => {
        body = (await request.json()) as Record<string, unknown>;
        return HttpResponse.json(sub(), { status: 201 });
      }),
    );
    renderApp(<FollowButton type="TAXON" target="T1" label="Carabus" />);
    await userEvent.click(await screen.findByRole('button', { name: 'Follow' }));
    expect(await screen.findByLabelText('Only main subject')).toBeChecked();
    // the dialog's one primary action is the filled pill; Cancel stays an outline pill
    expect(screen.getByRole('button', { name: 'Save' })).toHaveAttribute('data-variant', 'filled');
    expect(screen.getByRole('button', { name: 'Cancel' })).toHaveAttribute('data-variant', 'default');
    await userEvent.click(screen.getByLabelText('Only new names'));
    await userEvent.click(screen.getByLabelText('Since year'));
    const year = screen.getByLabelText('Year');
    await userEvent.type(year, '1700');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    expect(await screen.findByText(/between 1750 and/)).toBeInTheDocument();
    expect(body).toBeNull();
    await userEvent.clear(year);
    await userEvent.type(year, '2000');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(body).not.toBeNull());
    expect(body).toMatchObject({
      type: 'TAXON', target: 'T1', label: 'Carabus', mainSubjectOnly: true, newNamesOnly: true,
      includeAbstractOnly: true, includeReferences: false, sinceYear: 2000,
    });
  });

  it('showsLimitMessage', async () => {
    server.use(
      signedIn,
      http.get('/api/me/subscriptions', () => HttpResponse.json([])),
      http.post('/api/me/subscriptions', () => HttpResponse.json({ error: 'limit' }, { status: 409 })),
    );
    renderApp(<FollowButton type="SOURCE" target="7" label="Zootaxa" />);
    await userEvent.click(await screen.findByRole('button', { name: 'Follow' }));
    expect(await screen.findByLabelText('Only main subject')).not.toBeChecked();
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    expect(await screen.findByText('You follow 100 things already')).toBeInTheDocument();
  });

  it('editsAlreadyFollowedAndSwitchesOnExists', async () => {
    let patch: Record<string, unknown> | null = null;
    server.use(
      signedIn,
      http.get('/api/me/subscriptions', () => HttpResponse.json([sub({ sinceYear: 2010 })])),
      http.patch('/api/me/subscriptions/5', async ({ request }) => {
        patch = (await request.json()) as Record<string, unknown>;
        return HttpResponse.json(sub());
      }),
    );
    renderApp(<FollowButton type="TAXON" target="T1" label="Carabus" />);
    await userEvent.click(await screen.findByRole('button', { name: 'Following' }));
    expect(await screen.findByLabelText('Year')).toHaveValue('2010');
    await userEvent.click(screen.getByLabelText('Last 90 days'));
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(patch).not.toBeNull());
    expect(patch).toMatchObject({ sinceYear: null, mainSubjectOnly: true });
  });

  it('followingStateIsAFilledPillAndFollowIsOutline', async () => {
    server.use(signedIn, http.get('/api/me/subscriptions', () => HttpResponse.json([sub()])));
    renderApp(<FollowButton type="TAXON" target="T1" label="Carabus" />);
    expect(await screen.findByRole('button', { name: 'Following' })).toHaveAttribute('data-variant', 'filled');
  });

  it('exists409SwitchesToEditing', async () => {
    let subs: object[] = [];
    server.use(
      signedIn,
      http.get('/api/me/subscriptions', () => HttpResponse.json(subs)),
      http.post('/api/me/subscriptions', () => {
        subs = [sub()];
        return HttpResponse.json({ error: 'exists', id: 5 }, { status: 409 });
      }),
    );
    renderApp(<FollowButton type="TAXON" target="T1" label="Carabus" />);
    await userEvent.click(await screen.findByRole('button', { name: 'Follow' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Save' }));
    expect(await screen.findByRole('button', { name: 'Unfollow' })).toBeInTheDocument();
  });

  it('unfollowAsksFirst', async () => {
    let deleted = 0;
    server.use(
      signedIn,
      http.get('/api/me/subscriptions', () => HttpResponse.json(deleted ? [] : [sub()])),
      http.delete('/api/me/subscriptions/5', () => { deleted++; return new HttpResponse(null, { status: 204 }); }),
    );
    renderApp(<FollowButton type="TAXON" target="T1" label="Carabus" />);
    await userEvent.click(await screen.findByRole('button', { name: 'Following' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Unfollow' }));
    expect(screen.getByText(/Stop following Carabus\?/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Keep' }));
    expect(deleted).toBe(0);
    await userEvent.click(screen.getByRole('button', { name: 'Unfollow' }));
    await userEvent.click(screen.getByRole('button', { name: 'Yes, unfollow' }));
    await waitFor(() => expect(deleted).toBe(1));
  });

  it('narrowsByDisciplineName', async () => {
    let patch: Record<string, unknown> | null = null;
    server.use(
      signedIn,
      http.get('/api/me/subscriptions', () => HttpResponse.json([sub({ filters: { subfield: '1109' } })])),
      http.patch('/api/me/subscriptions/5', async ({ request }) => {
        patch = (await request.json()) as Record<string, unknown>;
        return HttpResponse.json(sub());
      }),
    );
    renderApp(<FollowButton type="TAXON" target="T1" label="Carabus" />);
    await userEvent.click(await screen.findByRole('button', { name: 'Following' }));
    const select = (await screen.findByLabelText('Discipline')) as HTMLSelectElement;
    expect(select.value).toBe('1109');
    expect(await screen.findByRole('option', { name: 'Insect Science' })).toHaveAttribute('title', '1109');
    await userEvent.selectOptions(select, 'Plant Science');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(patch).not.toBeNull());
    expect(patch).toMatchObject({ filters: { subfield: '1110' } });
  });

  it('followDialogNarrowsByLevel', async () => {
    let body: Record<string, unknown> | null = null;
    document.cookie = 'XSRF-TOKEN=x1; path=/';
    server.use(
      signedIn,
      http.get('/api/me/subscriptions', () => HttpResponse.json([])),
      http.post('/api/me/subscriptions', async ({ request }) => {
        body = (await request.json()) as Record<string, unknown>;
        return HttpResponse.json(sub(), { status: 201 });
      }),
    );
    renderApp(<FollowButton type="TAXON" target="T1" label="Carabus" />);
    await userEvent.click(await screen.findByRole('button', { name: 'Follow' }));
    const select = (await screen.findByLabelText('Journal level')) as HTMLSelectElement;
    expect(Array.from(select.options).map((o) => o.textContent)).toEqual(['Any', 'Taxonomic', 'Species', 'Broad']);
    await userEvent.selectOptions(select, 'Broad');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(body).not.toBeNull());
    expect(body).toMatchObject({ filters: { level: 'BROAD' } });
  });

  it('savesMentionedIn', async () => {
    let body: Record<string, unknown> | null = null;
    document.cookie = 'XSRF-TOKEN=x1; path=/';
    server.use(
      signedIn,
      http.get('/api/me/subscriptions', () => HttpResponse.json([])),
      http.post('/api/me/subscriptions', async ({ request }) => {
        body = (await request.json()) as Record<string, unknown>;
        return HttpResponse.json(sub(), { status: 201 });
      }),
    );
    renderApp(<FollowButton type="TAXON" target="T1" label="Carabus" />);
    await userEvent.click(await screen.findByRole('button', { name: 'Follow' }));
    expect(await screen.findByText('Full text is available for some papers only.')).toBeInTheDocument();
    await userEvent.click(screen.getByLabelText('Title'));
    await userEvent.click(screen.getByLabelText('Full text'));
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(body).not.toBeNull());
    expect(body).toMatchObject({ mentionedIn: ['TITLE', 'BODY'] });
  });

  it('existingFollowWithoutMentionedIn', async () => {
    let patch: Record<string, unknown> | null = null;
    server.use(
      signedIn,
      http.get('/api/me/subscriptions', () => HttpResponse.json([sub()])),
      http.patch('/api/me/subscriptions/5', async ({ request }) => {
        patch = (await request.json()) as Record<string, unknown>;
        return HttpResponse.json(sub());
      }),
    );
    renderApp(<FollowButton type="TAXON" target="T1" label="Carabus" />);
    await userEvent.click(await screen.findByRole('button', { name: 'Following' }));
    expect(await screen.findByLabelText('Title')).not.toBeChecked();
    expect(screen.getByLabelText('Abstract')).not.toBeChecked();
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(patch).not.toBeNull());
    // none checked clears it
    expect(patch).toMatchObject({ mentionedIn: [] });
  });

  it('newFollowStartsWithThePageFilter', async () => {
    let body: Record<string, unknown> | null = null;
    document.cookie = 'XSRF-TOKEN=x1; path=/';
    server.use(
      signedIn,
      http.get('/api/me/subscriptions', () => HttpResponse.json([])),
      http.post('/api/me/subscriptions', async ({ request }) => {
        body = (await request.json()) as Record<string, unknown>;
        return HttpResponse.json(sub(), { status: 201 });
      }),
    );
    renderApp(<FollowButton type="TAXON" target="T1" label="Carabus" initialMentionedIn={['TITLE']} />);
    await userEvent.click(await screen.findByRole('button', { name: 'Follow' }));
    expect(await screen.findByLabelText('Title')).toBeChecked();
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(body).not.toBeNull());
    expect(body).toMatchObject({ mentionedIn: ['TITLE'] });
  });

  it('newFollowStartsWithOnlyNewNamesFromThePage', async () => {
    let body: Record<string, unknown> | null = null;
    document.cookie = 'XSRF-TOKEN=x1; path=/';
    server.use(
      signedIn,
      http.get('/api/me/subscriptions', () => HttpResponse.json([])),
      http.post('/api/me/subscriptions', async ({ request }) => {
        body = (await request.json()) as Record<string, unknown>;
        return HttpResponse.json(sub(), { status: 201 });
      }),
    );
    renderApp(<FollowButton type="TAXGROUP" target="Insects" label="Insects" initialNewNamesOnly />);
    await userEvent.click(await screen.findByRole('button', { name: 'Follow' }));
    expect(await screen.findByLabelText('Only new names')).toBeChecked();
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(body).not.toBeNull());
    expect(body).toMatchObject({ newNamesOnly: true });
  });

  it('existingFollowKeepsItsOwnMentionedIn', async () => {
    let patch: Record<string, unknown> | null = null;
    server.use(
      signedIn,
      http.get('/api/me/subscriptions', () => HttpResponse.json([sub({ mentionedIn: ['ABSTRACT'] })])),
      http.patch('/api/me/subscriptions/5', async ({ request }) => {
        patch = (await request.json()) as Record<string, unknown>;
        return HttpResponse.json(sub());
      }),
    );
    renderApp(<FollowButton type="TAXON" target="T1" label="Carabus" initialMentionedIn={['TITLE']} />);
    await userEvent.click(await screen.findByRole('button', { name: 'Following' }));
    expect(await screen.findByLabelText('Abstract')).toBeChecked();
    expect(screen.getByLabelText('Title')).not.toBeChecked();
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(patch).not.toBeNull());
    expect(patch).toMatchObject({ mentionedIn: ['ABSTRACT'] });
  });
});
